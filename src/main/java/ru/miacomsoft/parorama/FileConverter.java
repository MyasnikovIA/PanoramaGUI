package ru.miacomsoft.parorama;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Интерфейс конвертера «файл → файл» (перенесено из MiSphereConverter).
 *
 * Основные методы:
 *   • convertIfNeeded(Path, Path) — один проход: декодирует источник один раз,
 *     проверяет и, если подходит, сразу конвертирует.
 *   • isConvertible(Path) — проверка.
 *   • convert(Path, Path) — конвертация без проверки.
 */
public interface FileConverter {

    boolean isConvertible(Path source) throws IOException;

    void convert(Path source, Path target) throws IOException;

    /**
     * Один проход: проверить и, если подходит, сразу сконвертировать.
     * @return true, если файл сконвертирован; false — если пропущен.
     */
    default boolean convertIfNeeded(Path source, Path target) throws IOException {
        if (!isConvertible(source)) return false;
        convert(source, target);
        return true;
    }

    /** Угол обзора одного объектива (градусы). No-op по умолчанию. */
    default void setFov(double fovDegrees) { }

    /** Отражать ли выход по вертикали. No-op по умолчанию. */
    default void setFlipY(boolean flipY) { }
}
