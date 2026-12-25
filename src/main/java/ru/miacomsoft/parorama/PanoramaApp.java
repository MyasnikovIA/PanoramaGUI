package ru.miacomsoft.parorama;

import org.json.JSONObject;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.List;

/**
 * Главное окно приложения «Panorama Editor».
 *
 * Полный аналог edit.html + panorama_edit.js:
 *  - загрузка панорамы (локальный файл или URL)
 *  - загрузка/сохранение HotSpot-ов в <basename>.json рядом с панорамой
 *  - двойной клик по панораме → HotSpotDialog
 *  - клик по HotSpot → переход на целевую панораму (если задан panorama_url)
 *  - правый клик по сцене → контекстное меню (добавить точку / копировать координаты / центрировать)
 *  - правый клик по HotSpot → контекстное меню (редактировать / удалить / копировать координаты)
 *  - строка состояния: Yaw, Pitch, HFOV, координаты курсора, счётчик HotSpot-ов
 *  - автосохранение JSON после изменений (по желанию)
 *  - загрузка панорамы по умолчанию при старте
 */
public class PanoramaApp extends JFrame {

    // ---- Состояние ----
    private PanoramaViewer viewer;
    private JLabel statusLabel;
    private JLabel hotspotsCountLabel;

    /** Текущая панорама (файл или URL). */
    private String currentPanoramaUrl = "";

    /** Текущий JSON-файл (может быть null, если ещё не сохранён). */
    private File currentJsonFile = null;

    /** Текущий список HotSpot-ов (разделяется с HotSpotDialog). */
    private java.util.List<HotSpot> hotspots = new java.util.ArrayList<>();

    /** Флаг: идёт ли сейчас программное изменение вида (чтобы не спамить). */
    private boolean suppressViewEvents = false;

    /** Автосохранение JSON после изменений. */
    private boolean autoSave = true;

    // ---- Пункты меню / действия ----
    private Action openPanoramaAction;
    private Action openJsonAction;
    private Action saveJsonAction;
    private Action exportJsonAction;
    private Action importJsonAction;
    private Action exitAction;

    // =====================================================================
    // Конструктор
    // =====================================================================

    public PanoramaApp() {
        super("Panorama Editor");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        initUI();
        initMenu();
        initListeners();

        setSize(1280, 800);
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                onExit();
            }
        });

        // Загружаем панораму по умолчанию (аналог loadDefaultPanorama)
        SwingUtilities.invokeLater(this::loadDefaultPanorama);
    }

    // =====================================================================
    // Построение UI
    // =====================================================================

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout());

        // ---- Панорама ----
        viewer = new PanoramaViewer();
        root.add(viewer, BorderLayout.CENTER);

        // ---- Строка состояния ----
        JPanel statusBar = new JPanel(new BorderLayout(8, 0));
        statusBar.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        statusBar.setBackground(new Color(240, 240, 240));

        statusLabel = new JLabel("Готово");
        hotspotsCountLabel = new JLabel("HotSpot-ов: 0");
        hotspotsCountLabel.setForeground(new Color(0, 100, 0));

        statusBar.add(statusLabel, BorderLayout.WEST);
        statusBar.add(hotspotsCountLabel, BorderLayout.EAST);
        root.add(statusBar, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private void initMenu() {
        JMenuBar menuBar = new JMenuBar();

        // ---------- Файл ----------
        JMenu fileMenu = new JMenu("Файл");
        fileMenu.setMnemonic(KeyEvent.VK_F);

        openPanoramaAction = new AbstractAction("Открыть панораму…") {
            @Override public void actionPerformed(ActionEvent e) { onOpenPanorama(); }
        };
        openPanoramaAction.putValue(Action.ACCELERATOR_KEY,
                KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK));

        openJsonAction = new AbstractAction("Открыть JSON…") {
            @Override public void actionPerformed(ActionEvent e) { onOpenJson(); }
        };

        saveJsonAction = new AbstractAction("Сохранить JSON") {
            @Override public void actionPerformed(ActionEvent e) { onSaveJson(); }
        };
        saveJsonAction.putValue(Action.ACCELERATOR_KEY,
                KeyStroke.getKeyStroke(KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK));

        exportJsonAction = new AbstractAction("Экспорт JSON…") {
            @Override public void actionPerformed(ActionEvent e) { onExportJson(); }
        };

        importJsonAction = new AbstractAction("Импорт JSON…") {
            @Override public void actionPerformed(ActionEvent e) { onImportJson(); }
        };

        exitAction = new AbstractAction("Выход") {
            @Override public void actionPerformed(ActionEvent e) { onExit(); }
        };
        exitAction.putValue(Action.ACCELERATOR_KEY,
                KeyStroke.getKeyStroke(KeyEvent.VK_Q, InputEvent.CTRL_DOWN_MASK));

        fileMenu.add(openPanoramaAction);
        fileMenu.add(openJsonAction);
        fileMenu.addSeparator();
        fileMenu.add(saveJsonAction);
        fileMenu.add(exportJsonAction);
        fileMenu.add(importJsonAction);
        fileMenu.addSeparator();
        fileMenu.add(exitAction);

        // ---------- Вид ----------
        JMenu viewMenu = new JMenu("Вид");
        viewMenu.setMnemonic(KeyEvent.VK_V);

        Action resetView = new AbstractAction("Сбросить вид (Yaw=0, Pitch=0)") {
            @Override public void actionPerformed(ActionEvent e) {
                viewer.setView(0, 0, viewer.getHfov());
            }
        };
        Action zoomIn  = new AbstractAction("Приблизить") {
            @Override public void actionPerformed(ActionEvent e) { viewer.setHfov(viewer.getHfov() - 5); }
        };
        Action zoomOut = new AbstractAction("Отдалить") {
            @Override public void actionPerformed(ActionEvent e) { viewer.setHfov(viewer.getHfov() + 5); }
        };
        zoomIn.putValue(Action.ACCELERATOR_KEY,
                KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, InputEvent.CTRL_DOWN_MASK));
        zoomOut.putValue(Action.ACCELERATOR_KEY,
                KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, InputEvent.CTRL_DOWN_MASK));

        viewMenu.add(zoomIn);
        viewMenu.add(zoomOut);
        viewMenu.add(resetView);

        // ---------- Правка ----------
        JMenu editMenu = new JMenu("Правка");
        editMenu.setMnemonic(KeyEvent.VK_E);

        JCheckBoxMenuItem autoSaveItem = new JCheckBoxMenuItem("Автосохранение JSON", autoSave);
        autoSaveItem.addActionListener(e -> autoSave = autoSaveItem.isSelected());

        Action addHotspotAction = new AbstractAction("Добавить HotSpot в центре вида") {
            @Override public void actionPerformed(ActionEvent e) {
                openHotSpotDialog(viewer.getPitch(), viewer.getYaw());
            }
        };

        editMenu.add(addHotspotAction);
        editMenu.add(autoSaveItem);

        menuBar.add(fileMenu);
        menuBar.add(editMenu);
        menuBar.add(viewMenu);

        setJMenuBar(menuBar);
    }

    private void initListeners() {
        viewer.setListener(new PanoramaViewer.Listener() {
            @Override
            public void onDoubleClick(double pitch, double yaw, int sx, int sy) {
                openHotSpotDialog(pitch, yaw);
            }

            @Override
            public void onHotSpotClick(HotSpot hs) {
                navigateToHotSpot(hs);
            }

            @Override
            public void onHotSpotContextMenu(HotSpot hs, double pitch, double yaw, int sx, int sy) {
                showHotSpotContextMenu(hs, pitch, yaw, sx, sy);
            }

            @Override
            public void onSceneContextMenu(double pitch, double yaw, int sx, int sy) {
                showSceneContextMenu(pitch, yaw, sx, sy);
            }

            @Override
            public void onViewChanged() {
                if (!suppressViewEvents) updateStatus();
            }
        });

        // Слежение за курсором — статус с координатами
        viewer.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override
            public void mouseMoved(java.awt.event.MouseEvent e) {
                double[] coords = viewer.screenToPitchYaw(e.getX(), e.getY());
                updateStatus(coords[0], coords[1]);
            }
        });
    }

    // =====================================================================
    // Загрузка панорамы
    // =====================================================================

    private void loadDefaultPanorama() {
        // Аналог loadDefaultPanorama из edit.html
        File def = new File("img/04.01.2026/DSCN0021.JPG");
        if (def.exists()) {
            loadPanorama(def.getAbsolutePath(), null);
        } else {
            setStatus("Панорама по умолчанию не найдена. Откройте панораму через меню Файл → Открыть панораму…");
        }
    }

    /**
     * Загрузка панорамы по пути/URL и, опционально, переход к направлению камеры.
     *
     * @param panoramaUrl путь или URL панорамы
     * @param targetView  если не null — { pitch, yaw } для начального вида
     */
    private void loadPanorama(String panoramaUrl, double[] targetView) {
        setStatus("Загрузка панорамы: " + panoramaUrl);

        SwingWorker<Object, Void> worker = new SwingWorker<>() {
            @Override
            protected Object doInBackground() {
                try {
                    if (isHttpUrl(panoramaUrl)) {
                        viewer.loadPanoramaFromUrl(panoramaUrl);
                    } else {
                        File f = new File(panoramaUrl);
                        if (!f.exists() && !f.isAbsolute()) {
                            f = new File(System.getProperty("user.dir"), panoramaUrl);
                        }
                        if (!f.exists()) {
                            throw new java.io.FileNotFoundException("Файл не найден: " + panoramaUrl);
                        }
                        viewer.loadPanorama(f);
                    }
                    return null;
                } catch (Exception ex) {
                    return ex;
                }
            }

            @Override
            protected void done() {
                Object res;
                try { res = get(); } catch (Exception ex) { res = ex; }

                if (res instanceof Exception) {
                    Exception ex = (Exception) res;
                    setStatus("Ошибка загрузки панорамы: " + ex.getMessage());
                    JOptionPane.showMessageDialog(PanoramaApp.this,
                            "Не удалось загрузить панораму:\n" + ex.getMessage(),
                            "Ошибка", JOptionPane.ERROR_MESSAGE);
                    return;
                }

                currentPanoramaUrl = panoramaUrl;

                // Пытаемся загрузить JSON с HotSpot-ами рядом с панорамой
                File jsonFile = resolveJsonFile(panoramaUrl);
                loadJsonForCurrentPanorama(jsonFile, targetView);

                setStatus("Загружена панорама: " + panoramaUrl);
                updateStatus();
            }
        };
        worker.execute();
    }

    /**
     * Определяет JSON-файл рядом с панорамой: <basename>.json.
     */
    private File resolveJsonFile(String panoramaUrl) {
        if (panoramaUrl == null || panoramaUrl.isEmpty()) return null;
        String jsonPath = JsonStorage.getJsonUrlFromImageUrl(panoramaUrl);
        if (isHttpUrl(jsonPath)) return null; // удалённые JSON не поддерживаем локально
        File f = new File(jsonPath);
        if (!f.exists() && !f.isAbsolute()) {
            f = new File(System.getProperty("user.dir"), jsonPath);
        }
        return f;
    }

    /**
     * Загружает JSON для текущей панорамы (если существует), устанавливает HotSpot-ы и,
     * опционально, начальное направление камеры.
     */
    private void loadJsonForCurrentPanorama(File jsonFile, double[] targetView) {
        JsonStorage.CameraState state = new JsonStorage.CameraState();
        List<HotSpot> loaded = (jsonFile != null && jsonFile.exists())
                ? JsonStorage.loadHotSpots(jsonFile, state)
                : new java.util.ArrayList<>();

        this.currentJsonFile = (jsonFile != null && jsonFile.exists()) ? jsonFile : jsonFile;
        this.hotspots = loaded;

        viewer.setHotspots(hotspots);

        // Устанавливаем начальный вид
        if (targetView != null && targetView.length >= 2) {
            // Приоритет: параметры перехода (point_pitch/point_yaw из HotSpot)
            setViewSuppressed(targetView[1], targetView[0], viewer.getHfov());
        } else if (state.pitchCam != 0 || state.yawCam != 0) {
            // Иначе — направление камеры из JSON
            setViewSuppressed(state.yawCam, state.pitchCam, viewer.getHfov());
        } else {
            // Иначе — вид по умолчанию (аналог edit.html: pitch=-24.41, yaw=-6.77)
            setViewSuppressed(-6.77, -24.41, viewer.getHfov());
        }

        updateHotspotsCount();
        updateStatus();
    }

    private void setViewSuppressed(double yaw, double pitch, double hfov) {
        suppressViewEvents = true;
        try {
            viewer.setView(yaw, pitch, hfov);
        } finally {
            suppressViewEvents = false;
        }
    }

    // =====================================================================
    // Действия меню
    // =====================================================================

    private void onOpenPanorama() {
        JFileChooser fc = new JFileChooser(new File(System.getProperty("user.dir")));
        fc.setFileFilter(new FileNameExtensionFilter(
                "Панорамы (JPG, PNG, BMP)", "jpg", "jpeg", "png", "bmp"));
        int r = fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File f = fc.getSelectedFile();
        loadPanorama(f.getAbsolutePath(), null);
    }

    private void onOpenJson() {
        JFileChooser fc = new JFileChooser(new File(System.getProperty("user.dir")));
        fc.setFileFilter(new FileNameExtensionFilter("JSON", "json"));
        int r = fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File f = fc.getSelectedFile();
        this.currentJsonFile = f;
        loadJsonForCurrentPanorama(f, null);
        setStatus("Загружен JSON: " + f.getAbsolutePath());
    }

    private void onSaveJson() {
        if (currentJsonFile == null) {
            onExportJson();
            return;
        }
        saveJsonToFile(currentJsonFile);
    }

    private void onExportJson() {
        JFileChooser fc = new JFileChooser(new File(System.getProperty("user.dir")));
        fc.setFileFilter(new FileNameExtensionFilter("JSON", "json"));

        String defaultName = JsonStorage.getExportFileName(currentPanoramaUrl);
        fc.setSelectedFile(new File(defaultName));

        int r = fc.showSaveDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File out = fc.getSelectedFile();
        if (!out.getName().toLowerCase().endsWith(".json")) {
            out = new File(out.getAbsolutePath() + ".json");
        }
        saveJsonToFile(out);
    }

    private void onImportJson() {
        JFileChooser fc = new JFileChooser(new File(System.getProperty("user.dir")));
        fc.setFileFilter(new FileNameExtensionFilter("JSON", "json"));
        int r = fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File in = fc.getSelectedFile();
        JsonStorage.CameraState state = new JsonStorage.CameraState();
        List<HotSpot> imported = JsonStorage.loadHotSpots(in, state);

        if (imported.isEmpty()) {
            JOptionPane.showMessageDialog(this,
                    "В файле не найдено ни одной точки или файл некорректен",
                    "Импорт", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Исключаем дубликаты по id (аналог логики в handleJsonFileSelect)
        int added = 0;
        for (HotSpot h : imported) {
            boolean dup = false;
            for (HotSpot e : hotspots) {
                if (e.id == h.id) { dup = true; break; }
            }
            if (!dup) { hotspots.add(h); added++; }
        }

        viewer.setHotspots(hotspots);
        updateHotspotsCount();

        if (autoSave && currentJsonFile != null) {
            saveJsonToFile(currentJsonFile);
        }

        JOptionPane.showMessageDialog(this,
                String.format("Импорт завершён.%nДобавлено %d.%nВсего: %d",
                        added, hotspots.size()),
                "Импорт", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onExit() {
        // Предложить сохранить, если есть несохранённые изменения
        if (autoSave && currentJsonFile != null && !hotspots.isEmpty()) {
            saveJsonToFile(currentJsonFile);
        }
        dispose();
        System.exit(0);
    }

    private void saveJsonToFile(File out) {
        JsonStorage.CameraState state = new JsonStorage.CameraState();
        state.pitchCam = viewer.getPitch();
        state.yawCam = viewer.getYaw();

        try {
            JsonStorage.saveHotSpots(out, hotspots, state);
            this.currentJsonFile = out;
            setStatus("JSON сохранён: " + out.getAbsolutePath());
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Ошибка сохранения JSON:\n" + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    // =====================================================================
    // HotSpotDialog
    // =====================================================================

    private void openHotSpotDialog(double pitch, double yaw) {
        // При редактировании из контекстного меню мы используем тот же диалог,
        // но с флагом "редактировать конкретный индекс". Проще: открыть диалог
        // как для создания; редактирование доступно через список внутри диалога.
        HotSpotDialog dlg = new HotSpotDialog(this, viewer, hotspots,
                currentPanoramaUrl, pitch, yaw,
                list -> {
                    viewer.setHotspots(hotspots);
                    updateHotspotsCount();
                    if (autoSave && currentJsonFile != null) {
                        saveJsonToFile(currentJsonFile);
                    }
                });
        dlg.setVisible(true);

        // После закрытия — обновить отображение HotSpot-ов
        viewer.setHotspots(hotspots);
        updateHotspotsCount();
    }

    // =====================================================================
    // Переход по HotSpot
    // =====================================================================

    private void navigateToHotSpot(HotSpot hs) {
        if (hs == null) return;

        String url = hs.panoramaUrl;
        if (url == null || url.trim().isEmpty()) {
            // Если panorama_url не задан — просто центрируем вид на точку
            setViewSuppressed(hs.yaw, hs.pitch, viewer.getHfov());
            setStatus("HotSpot без panorama_url — вид центрирован на точку");
            return;
        }

        // Нормализуем: если это относительный путь — пробуем относительно текущей панорамы
        String resolved = resolveRelativePath(currentPanoramaUrl, url);
        loadPanorama(resolved, new double[] { hs.targetPitch, hs.targetYaw });
    }

    /**
     * Аналог обработки photo/hotSpots в edit.html:
     * если url относительный и текущая панорама локальная — резолвим относительно её каталога.
     */
    private String resolveRelativePath(String baseUrl, String url) {
        if (url == null) return "";
        if (isHttpUrl(url)) return url;
        File f = new File(url);
        if (f.isAbsolute()) return url;
        if (baseUrl == null || baseUrl.isEmpty()) return url;
        if (isHttpUrl(baseUrl)) {
            try {
                return URI.create(baseUrl).resolve(url).toString();
            } catch (Exception e) {
                return url;
            }
        }
        File baseFile = new File(baseUrl);
        File parent = baseFile.getParentFile();
        if (parent == null) return url;
        return new File(parent, url).getAbsolutePath();
    }

    // =====================================================================
    // Контекстные меню
    // =====================================================================

    private void showSceneContextMenu(double pitch, double yaw, int sx, int sy) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem addItem = new JMenuItem("Добавить HotSpot здесь");
        addItem.addActionListener(e -> openHotSpotDialog(pitch, yaw));
        menu.add(addItem);

        JMenuItem copyItem = new JMenuItem("Скопировать координаты");
        copyItem.addActionListener(e -> copyToClipboard(
                String.format("Yaw: %.2f°, Pitch: %.2f°", yaw, pitch)));
        menu.add(copyItem);

        menu.addSeparator();

        JMenuItem centerItem = new JMenuItem("Центрировать вид здесь");
        centerItem.addActionListener(e -> setViewSuppressed(yaw, pitch, viewer.getHfov()));
        menu.add(centerItem);

        menu.show(viewer, sx, sy);
    }

    private void showHotSpotContextMenu(HotSpot hs, double pitch, double yaw, int sx, int sy) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem editItem = new JMenuItem("Редактировать HotSpot");
        editItem.addActionListener(e -> {
            // Открываем HotSpotDialog и сразу инициируем редактирование
            openEditDialogFor(hs);
        });
        menu.add(editItem);

        JMenuItem deleteItem = new JMenuItem("Удалить HotSpot");
        deleteItem.addActionListener(e -> {
            int ans = JOptionPane.showConfirmDialog(this,
                    "Удалить HotSpot «" + hs.name + "»?",
                    "Удаление", JOptionPane.YES_NO_OPTION);
            if (ans == JOptionPane.YES_OPTION) {
                hotspots.remove(hs);
                viewer.setHotspots(hotspots);
                updateHotspotsCount();
                if (autoSave && currentJsonFile != null) {
                    saveJsonToFile(currentJsonFile);
                }
            }
        });
        menu.add(deleteItem);

        menu.addSeparator();

        JMenuItem copyItem = new JMenuItem("Скопировать координаты");
        copyItem.addActionListener(e -> copyToClipboard(
                String.format("Yaw: %.2f°, Pitch: %.2f°", hs.yaw, hs.pitch)));
        menu.add(copyItem);

        menu.show(viewer, sx, sy);
    }

    /**
     * Открывает HotSpotDialog и «прокликивает» редактирование нужной точки.
     * Мы ищем индекс в списке и вызываем editHotspot через публичный API диалога
     * (для этого в HotSpotDialog должен быть метод `beginEdit(int index)`).
     */
    private void openEditDialogFor(HotSpot hs) {
        int index = hotspots.indexOf(hs);
        if (index < 0) return;

        HotSpotDialog dlg = new HotSpotDialog(this, viewer, hotspots,
                currentPanoramaUrl, hs.pitch, hs.yaw,
                list -> {
                    viewer.setHotspots(hotspots);
                    updateHotspotsCount();
                    if (autoSave && currentJsonFile != null) {
                        saveJsonToFile(currentJsonFile);
                    }
                });
        dlg.beginEdit(index);
        dlg.setVisible(true);

        viewer.setHotspots(hotspots);
        updateHotspotsCount();
    }

    // =====================================================================
    // Статус
    // =====================================================================

    private void updateStatus() {
        updateStatus(Double.NaN, Double.NaN);
    }

    private void updateStatus(double cursorPitch, double cursorYaw) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Yaw: %.2f°   Pitch: %.2f°   HFOV: %.1f°",
                viewer.getYaw(), viewer.getPitch(), viewer.getHfov()));
        if (!Double.isNaN(cursorPitch) && !Double.isNaN(cursorYaw)) {
            sb.append(String.format("   |   Курсор: Yaw %.2f°, Pitch %.2f°",
                    cursorYaw, cursorPitch));
        }
        if (currentPanoramaUrl != null && !currentPanoramaUrl.isEmpty()) {
            sb.append("   |   ").append(shortPath(currentPanoramaUrl));
        }
        statusLabel.setText(sb.toString());
    }

    private void updateHotspotsCount() {
        hotspotsCountLabel.setText("HotSpot-ов: " + hotspots.size());
    }

    private void setStatus(String text) {
        statusLabel.setText(text);
    }

    private static String shortPath(String s) {
        if (s == null) return "";
        return s.length() > 60 ? "…" + s.substring(s.length() - 57) : s;
    }

    private void copyToClipboard(String text) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(text), null);
            setStatus("Скопировано в буфер: " + text);
        } catch (Exception e) {
            setStatus("Не удалось скопировать: " + e.getMessage());
        }
    }

    private static boolean isHttpUrl(String s) {
        if (s == null) return false;
        try {
            URI u = URI.create(s);
            String scheme = u.getScheme();
            return scheme != null &&
                    (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (Exception e) {
            return false;
        }
    }
}