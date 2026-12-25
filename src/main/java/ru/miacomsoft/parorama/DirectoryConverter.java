package ru.miacomsoft.parorama;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Пакетная (рекурсивная) конвертация каталога — перенесено из MiSphereConverter.
 *
 * Изменения новой версии:
 *   • контролируемый ExecutorService (пул фиксированного размера);
 *   • convertIfNeeded — один проход (одно декодирование);
 *   • отмена через shutdownNow();
 *   • логи с таймстампом.
 */
public class DirectoryConverter {

    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final FileConverter fileConverter;
    private final Consumer<String> log;
    private final Consumer<Integer> progressCallback;
    private final boolean checkBeforeConvert;
    private final String outputPrefix;
    private final int parallelism;

    private final AtomicBoolean isCancelled = new AtomicBoolean(false);
    private volatile ExecutorService executor;

    public DirectoryConverter(FileConverter fileConverter, Consumer<String> log,
                              Consumer<Integer> progressCallback, boolean checkBeforeConvert,
                              String outputPrefix) {
        this(fileConverter, log, progressCallback, checkBeforeConvert, outputPrefix, 0);
    }

    public DirectoryConverter(FileConverter fileConverter, Consumer<String> log,
                              Consumer<Integer> progressCallback, boolean checkBeforeConvert,
                              String outputPrefix, int parallelism) {
        this.fileConverter = fileConverter;
        this.log = log;
        this.progressCallback = progressCallback;
        this.checkBeforeConvert = checkBeforeConvert;
        this.outputPrefix = outputPrefix != null ? outputPrefix : "";
        this.parallelism = parallelism > 0
                ? parallelism
                : Math.max(1, Runtime.getRuntime().availableProcessors());
    }

    public int getParallelism() { return parallelism; }

    public void cancel() {
        isCancelled.set(true);
        ExecutorService ex = executor;
        if (ex != null) {
            try { ex.shutdownNow(); } catch (Exception ignored) {}
        }
    }

    public void convert(Path sourceDir, Path targetDir) throws IOException {
        if (!Files.isDirectory(sourceDir)) {
            throw new IOException("Исходный каталог не найден: " + sourceDir);
        }
        Files.createDirectories(targetDir);

        log.accept("Источник:  " + sourceDir.toAbsolutePath());
        log.accept("Результат: " + targetDir.toAbsolutePath());
        log.accept("Предварительная проверка файлов: " + (checkBeforeConvert ? "ВКЛЮЧЕНА" : "ОТКЛЮЧЕНА"));
        log.accept("Потоков: " + parallelism);
        if (!outputPrefix.isEmpty()) {
            log.accept("Префикс результирующих файлов: " + outputPrefix);
        }

        List<Path> fileList = new ArrayList<>();
        final Path srcAbs = sourceDir.toAbsolutePath().normalize();
        final Path tgtAbs = targetDir.toAbsolutePath().normalize();
        final boolean targetInsideSource = !tgtAbs.equals(srcAbs) && tgtAbs.startsWith(srcAbs);
        try (Stream<Path> walk = Files.walk(sourceDir)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> !targetInsideSource
                            || !p.toAbsolutePath().normalize().startsWith(tgtAbs))
                    .filter(p -> p.toString().toLowerCase().matches(".*\\.(png|jpg|jpeg)$"))
                    .filter(p -> outputPrefix.isEmpty()
                            || !p.getFileName().toString().startsWith(outputPrefix))
                    .forEach(fileList::add);
        }

        int totalFiles = fileList.size();
        if (totalFiles == 0) {
            log.accept("В исходном каталоге не найдено подходящих изображений.");
            if (progressCallback != null) progressCallback.accept(100);
            return;
        }

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);
        AtomicInteger skipCount = new AtomicInteger(0);
        AtomicInteger processedCount = new AtomicInteger(0);

        ExecutorService ex = Executors.newFixedThreadPool(parallelism, r -> {
            Thread t = new Thread(r, "DirConv");
            t.setDaemon(true);
            return t;
        });
        this.executor = ex;

        List<Future<?>> futures = new ArrayList<>(totalFiles);

        for (final Path src : fileList) {
            if (isCancelled.get()) break;

            Future<?> f = ex.submit(() -> {
                if (isCancelled.get() || Thread.currentThread().isInterrupted()) {
                    return;
                }

                Path rel = sourceDir.relativize(src);
                Path dst = targetDir.resolve(rel);

                if (!outputPrefix.isEmpty()) {
                    dst = dst.resolveSibling(outputPrefix + dst.getFileName().toString());
                }

                String dstStr = dst.toString();
                int dotIdx = dstStr.lastIndexOf('.');
                if (dotIdx > 0) {
                    dst = Path.of(dstStr.substring(0, dotIdx) + ".jpg");
                } else {
                    dst = Path.of(dstStr + ".jpg");
                }

                try {
                    Path parent = dst.getParent();
                    if (parent != null) Files.createDirectories(parent);

                    boolean converted;
                    if (fileConverter != null) {
                        if (checkBeforeConvert) {
                            converted = fileConverter.convertIfNeeded(src, dst);
                        } else {
                            fileConverter.convert(src, dst);
                            converted = true;
                        }
                    } else {
                        converted = false;
                    }

                    if (converted) {
                        successCount.incrementAndGet();
                        synchronized (log) {
                            log.accept(ts() + " [OK]   " + rel + " -> " + dst.getFileName());
                        }
                    } else {
                        skipCount.incrementAndGet();
                        synchronized (log) {
                            log.accept(ts() + " [SKIP] " + rel + " (не рыбий глаз или уже панорама)");
                        }
                    }
                } catch (Throwable t) {
                    failCount.incrementAndGet();
                    synchronized (log) {
                        log.accept(ts() + " [FAIL] " + rel + " : " + t.getMessage());
                    }
                } finally {
                    int current = processedCount.incrementAndGet();
                    if (progressCallback != null) {
                        int percent = (int) (((double) current / totalFiles) * 100);
                        progressCallback.accept(percent);
                    }
                }
            });
            futures.add(f);
        }

        ex.shutdown();
        try {
            if (!ex.awaitTermination(24, TimeUnit.HOURS)) {
                ex.shutdownNow();
            }
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            ex.shutdownNow();
            isCancelled.set(true);
        } finally {
            for (Future<?> f : futures) {
                if (!f.isDone()) {
                    try { f.cancel(true); } catch (Exception ignored) {}
                }
            }
            this.executor = null;
        }

        if (isCancelled.get()) {
            log.accept("--- Обработка ПРЕРВАНА пользователем ---");
        }

        log.accept("Успешно: " + successCount.get()
                + ", пропущено: " + skipCount.get()
                + ", с ошибками: " + failCount.get());
    }

    public static String ts() {
        return "[" + LocalTime.now().format(TS_FMT) + "]";
    }
}
