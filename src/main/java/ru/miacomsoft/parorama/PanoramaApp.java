package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.awt.image.BufferedImage;
import java.util.List;

public class PanoramaApp extends JFrame {

    // ---- Состояние ----
    private PanoramaViewer viewer;
    private FileBrowserPanel fileBrowserPanel;
    private JSplitPane mainSplit;
    private JLabel statusLabel;
    private JLabel hotspotsCountLabel;

    private final AppSettings settings = AppSettings.get();

    private String currentPanoramaUrl = "";
    private File currentJsonFile = null;
    private java.util.List<HotSpot> hotspots = new java.util.ArrayList<>();
    private boolean suppressViewEvents = false;

    // ---- Меню ----
    private Action openPanoramaAction;
    private Action openJsonAction;
    private Action saveJsonAction;
    private Action exportJsonAction;
    private Action importJsonAction;
    private Action exitAction;

    public PanoramaApp() {
        super("Panorama Editor");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        initUI();
        initMenu();
        initListeners();
        setSize(1440, 860);
        setLocationRelativeTo(null);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { onExit(); }
        });
        SwingUtilities.invokeLater(this::loadDefaultPanorama);
    }

    // =====================================================================
    // UI
    // =====================================================================

    private void initUI() {
        JPanel root = new JPanel(new BorderLayout());

        viewer = new PanoramaViewer();
        fileBrowserPanel = new FileBrowserPanel();

        mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, fileBrowserPanel, viewer);
        mainSplit.setDividerLocation(settings.splitMainDivider);
        mainSplit.setResizeWeight(0.32);
        mainSplit.setMinimumSize(new Dimension(0, 0));
        mainSplit.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY, e -> {
            settings.splitMainDivider = mainSplit.getDividerLocation();
        });

        root.add(mainSplit, BorderLayout.CENTER);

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

        JMenu viewMenu = new JMenu("Вид");
        viewMenu.setMnemonic(KeyEvent.VK_V);
        Action resetView = new AbstractAction("Сбросить вид (Yaw=0, Pitch=0)") {
            @Override public void actionPerformed(ActionEvent e) {
                viewer.setView(0, 0, viewer.getHfov());
            }
        };
        Action zoomIn = new AbstractAction("Приблизить") {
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

        JMenu editMenu = new JMenu("Правка");
        editMenu.setMnemonic(KeyEvent.VK_E);
        Action addHotspotAction = new AbstractAction("Добавить HotSpot в центре вида") {
            @Override public void actionPerformed(ActionEvent e) {
                openHotSpotDialog(viewer.getPitch(), viewer.getYaw());
            }
        };
        JCheckBoxMenuItem autoSaveItem = new JCheckBoxMenuItem(
                "Автосохранение JSON", settings.autoSave);
        autoSaveItem.addActionListener(e -> {
            settings.autoSave = autoSaveItem.isSelected();
            settings.save();
        });
        editMenu.add(addHotspotAction);
        editMenu.add(autoSaveItem);

        JMenu vrMenu = new JMenu("VR");
        vrMenu.setMnemonic(KeyEvent.VK_R);
        Action startVrAction = new AbstractAction("Включить VR-режим (полноэкранный)…") {
            @Override public void actionPerformed(ActionEvent e) { onStartVr(); }
        };
        startVrAction.putValue(Action.ACCELERATOR_KEY,
                KeyStroke.getKeyStroke(KeyEvent.VK_V,
                        InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
        Action vrSettingsAction = new AbstractAction("Настройки VR / глаз…") {
            @Override public void actionPerformed(ActionEvent e) { onVrSettings(); }
        };
        vrMenu.add(startVrAction);
        vrMenu.add(vrSettingsAction);

        JMenu toolsMenu = new JMenu("Инструменты");
        toolsMenu.setMnemonic(KeyEvent.VK_T);
        Action batchStitchAction = new AbstractAction("Массовое склеивание панорам…") {
            @Override public void actionPerformed(ActionEvent e) { onBatchStitch(); }
        };
        toolsMenu.add(batchStitchAction);

        menuBar.add(fileMenu);
        menuBar.add(editMenu);
        menuBar.add(viewMenu);
        menuBar.add(toolsMenu);
        menuBar.add(vrMenu);
        setJMenuBar(menuBar);
    }

    private void initListeners() {
        fileBrowserPanel.setListener(new FileBrowserPanel.Listener() {
            @Override public void onFileSelected(File file) { /* превью внутри браузера */ }
            @Override public void onFileActivated(File file) {
                loadPanorama(file.getAbsolutePath(), null);
            }
        });

        viewer.setListener(new PanoramaViewer.Listener() {
            @Override public void onDoubleClick(double pitch, double yaw, int sx, int sy) {
                openHotSpotDialog(pitch, yaw);
            }
            @Override public void onHotSpotClick(HotSpot hs) { navigateToHotSpot(hs); }
            @Override public void onHotSpotContextMenu(HotSpot hs, double pitch, double yaw, int sx, int sy) {
                showHotSpotContextMenu(hs, pitch, yaw, sx, sy);
            }
            @Override public void onSceneContextMenu(double pitch, double yaw, int sx, int sy) {
                showSceneContextMenu(pitch, yaw, sx, sy);
            }
            @Override public void onViewChanged() {
                if (!suppressViewEvents) updateStatus();
            }
        });

        viewer.addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override public void mouseMoved(java.awt.event.MouseEvent e) {
                double[] coords = viewer.screenToPitchYaw(e.getX(), e.getY());
                updateStatus(coords[0], coords[1]);
            }
        });
    }

    // =====================================================================
    // Загрузка панорамы
    // =====================================================================

    public void openPanoramaFromCli(String pathOrUrl) {
        loadPanorama(pathOrUrl, null);
    }

    private void loadDefaultPanorama() {
        String lastJson = settings.lastJsonFile;
        if (lastJson != null && !lastJson.isEmpty()) {
            File jsonFile = new File(lastJson);
            if (jsonFile.exists() && jsonFile.isFile()) {
                String base = jsonFile.getName();
                if (base.toLowerCase().endsWith(".json")) {
                    base = base.substring(0, base.length() - 5);
                }
                File parent = jsonFile.getParentFile();
                if (parent != null) {
                    String[] exts = { ".jpg", ".jpeg", ".png", ".bmp" };
                    for (String ext : exts) {
                        File pano = new File(parent, base + ext);
                        if (pano.exists()) {
                            loadPanorama(pano.getAbsolutePath(), null);
                            return;
                        }
                    }
                }
            }
        }
        setStatus("Выберите панораму в файловом браузере слева");
    }

    /**
     * Загрузка панорамы. SwingWorker — именованный локальный класс,
     * чтобы компилятор однозначно выводил типы (без "method get() on Object").
     */
    private void loadPanorama(String panoramaUrl, double[] targetView) {
        setStatus("Загрузка панорамы: " + panoramaUrl);

        class LoadWorker extends SwingWorker<Object, Void> {
            @Override protected Object doInBackground() {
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

            @Override protected void done() {
                Object res;
                try {
                    res = super.get();
                } catch (Exception ex) {
                    res = ex;
                }

                if (res instanceof Exception) {
                    Exception ex = (Exception) res;
                    setStatus("Ошибка загрузки панорамы: " + ex.getMessage());
                    JOptionPane.showMessageDialog(PanoramaApp.this,
                            "Не удалось загрузить панораму:\n" + ex.getMessage(),
                            "Ошибка", JOptionPane.ERROR_MESSAGE);
                    return;
                }

                currentPanoramaUrl = panoramaUrl;

                File jsonFile = resolveJsonFile(panoramaUrl);
                loadJsonForCurrentPanorama(jsonFile, targetView);

                setStatus("Загружена панорама: " + panoramaUrl);
                updateStatus();
            }
        }

        new LoadWorker().execute();
    }

    private File resolveJsonFile(String panoramaUrl) {
        if (panoramaUrl == null || panoramaUrl.isEmpty()) return null;

        String localPath = panoramaUrl;
        if (isHttpUrl(panoramaUrl)) {
            PathMapper mapper = new PathMapper(settings.rootUrl, settings.rootLocal);
            if (!mapper.isConfigured()) return null;
            String mapped = mapper.urlToLocal(panoramaUrl);
            if (mapped == null) return null;
            localPath = mapped;
        }

        String jsonPath = JsonStorage.getJsonUrlFromImageUrl(localPath);
        File f = new File(jsonPath);
        if (!f.exists() && !f.isAbsolute()) {
            f = new File(System.getProperty("user.dir"), jsonPath);
        }
        return f;
    }

    private void loadJsonForCurrentPanorama(File jsonFile, double[] targetView) {
        JsonStorage.CameraState state = new JsonStorage.CameraState();
        List<HotSpot> loaded = (jsonFile != null && jsonFile.exists())
                ? JsonStorage.loadHotSpots(jsonFile, state)
                : new java.util.ArrayList<>();

        this.currentJsonFile = jsonFile;
        this.hotspots = loaded;

        if (jsonFile != null && jsonFile.exists()) {
            settings.lastJsonFile = jsonFile.getAbsolutePath();
            settings.save();
        }

        viewer.setHotspots(hotspots);

        if (targetView != null && targetView.length >= 2) {
            setViewSuppressed(targetView[1], targetView[0], viewer.getHfov());
        } else if (state.pitchCam != 0 || state.yawCam != 0) {
            setViewSuppressed(state.yawCam, state.pitchCam, viewer.getHfov());
        } else {
            setViewSuppressed(-6.77, -24.41, viewer.getHfov());
        }

        updateHotspotsCount();
        updateStatus();
    }

    private void setViewSuppressed(double yaw, double pitch, double hfov) {
        suppressViewEvents = true;
        try { viewer.setView(yaw, pitch, hfov); }
        finally { suppressViewEvents = false; }
    }

    // =====================================================================
    // Действия меню
    // =====================================================================

    private void onOpenPanorama() {
        JFileChooser fc = new JFileChooser(settings.lastBrowserDir == null || settings.lastBrowserDir.isEmpty()
                ? new File(System.getProperty("user.dir"))
                : new File(settings.lastBrowserDir));
        fc.setFileFilter(new FileNameExtensionFilter(
                "Панорамы (JPG, PNG, BMP)", "jpg", "jpeg", "png", "bmp"));
        int r = fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File f = fc.getSelectedFile();
        if (f.getParentFile() != null) {
            settings.lastBrowserDir = f.getParentFile().getAbsolutePath();
            settings.save();
        }
        loadPanorama(f.getAbsolutePath(), null);
    }

    private void onOpenJson() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("JSON", "json"));
        int r = fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File f = fc.getSelectedFile();
        this.currentJsonFile = f;
        loadJsonForCurrentPanorama(f, null);
        setStatus("Загружен JSON: " + f.getAbsolutePath());
    }

    private void onSaveJson() {
        if (currentJsonFile == null) { onExportJson(); return; }
        saveJsonToFile(currentJsonFile);
    }

    private void onExportJson() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("JSON", "json"));
        fc.setSelectedFile(new File(JsonStorage.getExportFileName(currentPanoramaUrl)));
        int r = fc.showSaveDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File out = fc.getSelectedFile();
        if (!out.getName().toLowerCase().endsWith(".json")) {
            out = new File(out.getAbsolutePath() + ".json");
        }
        saveJsonToFile(out);
    }

    private void onImportJson() {
        JFileChooser fc = new JFileChooser();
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

        int added = 0;
        for (HotSpot h : imported) {
            boolean dup = false;
            for (HotSpot e : hotspots) if (e.id == h.id) { dup = true; break; }
            if (!dup) { hotspots.add(h); added++; }
        }

        viewer.setHotspots(hotspots);
        updateHotspotsCount();

        if (settings.autoSave && currentJsonFile != null) saveJsonToFile(currentJsonFile);

        JOptionPane.showMessageDialog(this,
                String.format("Импорт завершён.%nДобавлено %d.%nВсего: %d",
                        added, hotspots.size()),
                "Импорт", JOptionPane.INFORMATION_MESSAGE);
    }

    private void onExit() {
        if (settings.autoSave && currentJsonFile != null && !hotspots.isEmpty()) {
            saveJsonToFile(currentJsonFile);
        }
        settings.splitMainDivider = mainSplit.getDividerLocation();
        settings.save();
        dispose();
        System.exit(0);
    }

    // =====================================================================
    // VR-режим
    // =====================================================================

    private void onVrSettings() {
        VrSettingsDialog dlg = new VrSettingsDialog(this);
        dlg.setVisible(true);
    }

    private void onStartVr() {
        if (viewer == null || !viewer.hasPanorama()) {
            JOptionPane.showMessageDialog(this,
                    "Сначала откройте панораму (Файл → Открыть панораму…).",
                    "VR-режим", JOptionPane.WARNING_MESSAGE);
            return;
        }
        BufferedImage pano = viewer.getPanoramaImage();
        if (pano == null) return;

        HeadTracker tracker;
        if ("OCULUS_DK2".equalsIgnoreCase(settings.vrDevice)) {
            tracker = new OculusDk2Tracker(settings);
        } else {
            tracker = new Mpu9250Tracker(settings);
        }

        VrWindow vr = new VrWindow(pano, tracker, settings);
        vr.open();
    }

    private void onBatchStitch() {
        File dir = (fileBrowserPanel != null) ? fileBrowserPanel.getCurrentDir() : null;
        BatchStitchDialog dlg = new BatchStitchDialog(this, dir);
        dlg.setVisible(true);
    }

    private void saveJsonToFile(File out) {
        JsonStorage.CameraState state = new JsonStorage.CameraState();
        state.pitchCam = viewer.getPitch();
        state.yawCam = viewer.getYaw();
        try {
            JsonStorage.saveHotSpots(out, hotspots, state);
            this.currentJsonFile = out;
            settings.lastJsonFile = out.getAbsolutePath();
            settings.save();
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
        HotSpotDialog dlg = new HotSpotDialog(this, viewer, hotspots,
                currentPanoramaUrl, currentJsonFile, pitch, yaw,
                list -> {
                    viewer.setHotspots(hotspots);
                    updateHotspotsCount();
                    if (settings.autoSave && currentJsonFile != null) {
                        saveJsonToFile(currentJsonFile);
                    }
                });
        dlg.setVisible(true);
        viewer.setHotspots(hotspots);
        updateHotspotsCount();
    }

    private void openEditDialogFor(HotSpot hs) {
        int index = hotspots.indexOf(hs);
        if (index < 0) return;

        HotSpotDialog dlg = new HotSpotDialog(this, viewer, hotspots,
                currentPanoramaUrl, currentJsonFile, hs.pitch, hs.yaw,
                list -> {
                    viewer.setHotspots(hotspots);
                    updateHotspotsCount();
                    if (settings.autoSave && currentJsonFile != null) {
                        saveJsonToFile(currentJsonFile);
                    }
                });
        dlg.beginEdit(index);
        dlg.setVisible(true);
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
            setViewSuppressed(hs.yaw, hs.pitch, viewer.getHfov());
            setStatus("HotSpot без panorama_url — вид центрирован на точку");
            return;
        }
        String resolved = resolveTargetUrl(url);
        loadPanorama(resolved, new double[] { hs.targetPitch, hs.targetYaw });
    }

    private String resolveTargetUrl(String url) {
        if (url == null || url.isEmpty()) return url;

        if (isHttpUrl(url)) {
            PathMapper mapper = new PathMapper(settings.rootUrl, settings.rootLocal);
            if (mapper.isConfigured()) {
                String local = mapper.urlToLocal(url);
                if (local != null && new File(local).exists()) return local;
            }
            return url;
        }

        File f = new File(url);
        if (f.isAbsolute()) return url;

        if (currentPanoramaUrl == null || currentPanoramaUrl.isEmpty()) return url;

        if (isHttpUrl(currentPanoramaUrl)) {
            try { return URI.create(currentPanoramaUrl).resolve(url).toString(); }
            catch (Exception e) { return url; }
        }

        File baseFile = new File(currentPanoramaUrl);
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
        editItem.addActionListener(e -> openEditDialogFor(hs));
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
                if (settings.autoSave && currentJsonFile != null) saveJsonToFile(currentJsonFile);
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

    // =====================================================================
    // Статус
    // =====================================================================

    private void updateStatus() { updateStatus(Double.NaN, Double.NaN); }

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

    private void setStatus(String text) { statusLabel.setText(text); }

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
        } catch (Exception e) { return false; }
    }
}
