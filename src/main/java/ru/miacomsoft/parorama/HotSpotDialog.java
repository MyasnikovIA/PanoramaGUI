package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

public class HotSpotDialog extends JDialog {

    private final PanoramaViewer viewer;
    private final List<HotSpot> hotspots;
    private final String currentPanoramaUrl;
    private final File currentJsonFile;
    private final double clickPitch, clickYaw;
    private final Consumer<List<HotSpot>> onChanged;
    private final Frame ownerFrame;

    // ---- Форма ----
    private JTextField nameField;
    private JComboBox<String> typeCombo;
    private JTextField textField;
    private JTextField urlField;
    private JLabel savePathLabel;      // «→ в JSON будет сохранено как…»
    private JLabel coordsLabel;
    private JPanel hotspotsContainer;

    // ---- Направление ----
    private double targetPitch = 0.0;
    private double targetYaw = 0.0;
    private boolean hasTargetCoords = false;

    // ---- Редактирование ----
    private int editingIndex = -1;

    // ---- Файлы ----
    private File lastDir = null;

    public HotSpotDialog(JFrame owner,
                         PanoramaViewer viewer,
                         List<HotSpot> hotspots,
                         String currentPanoramaUrl,
                         File currentJsonFile,
                         double clickPitch,
                         double clickYaw,
                         Consumer<List<HotSpot>> onChanged) {
        super(owner, "Настройка HotSpot", true);
        this.ownerFrame = owner;
        this.viewer = viewer;
        this.hotspots = hotspots;
        this.currentPanoramaUrl = currentPanoramaUrl == null ? "" : currentPanoramaUrl;
        this.currentJsonFile = currentJsonFile;
        this.clickPitch = clickPitch;
        this.clickYaw = clickYaw;
        this.onChanged = onChanged;

        initUI();
        setSize(1000, 780);
        setLocationRelativeTo(owner);
    }

    // =====================================================================
    // UI
    // =====================================================================

    private void initUI() {
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(new EmptyBorder(10, 10, 10, 10));
        setContentPane(content);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Название
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        form.add(new JLabel("Название:"), gbc);
        nameField = new JTextField();
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(nameField, gbc);

        // Тип
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
        form.add(new JLabel("Тип:"), gbc);
        typeCombo = new JComboBox<>(new String[] { "scene", "info", "custom" });
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(typeCombo, gbc);

        // Текст
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0;
        form.add(new JLabel("Текст на точке:"), gbc);
        textField = new JTextField();
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(textField, gbc);

        // URL панорамы + кнопки
        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0;
        form.add(new JLabel("URL панорамы:"), gbc);

        urlField = new JTextField(currentPanoramaUrl);
        urlField.setToolTipText(
                "Введите URL (http://...) или локальный путь. " +
                        "Можно указать абсолютный путь, URL или относительный путь от каталога JSON.");

        JButton browseBtn = new JButton("📁");
        browseBtn.setToolTipText("Выбрать локальный файл");
        JButton clsBtn = new JButton("cls");
        clsBtn.setToolTipText("Очистить поле URL");
        JButton previewBtn = new JButton("Предпросмотр");

        JPanel urlBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        urlBtns.add(browseBtn);
        urlBtns.add(clsBtn);
        urlBtns.add(previewBtn);

        savePathLabel = new JLabel(" ");
        savePathLabel.setFont(savePathLabel.getFont().deriveFont(Font.ITALIC, 10f));
        savePathLabel.setForeground(new Color(90, 90, 90));

        JPanel urlRow = new JPanel(new BorderLayout(4, 0));
        urlRow.add(urlField, BorderLayout.CENTER);
        urlRow.add(urlBtns, BorderLayout.EAST);

        JPanel urlPanel = new JPanel(new BorderLayout(0, 2));
        urlPanel.add(urlRow, BorderLayout.NORTH);
        urlPanel.add(savePathLabel, BorderLayout.SOUTH);

        gbc.gridx = 1; gbc.weightx = 1;
        form.add(urlPanel, gbc);

        // Направление
        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0;
        form.add(new JLabel("Направление:"), gbc);
        coordsLabel = new JLabel();
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(coordsLabel, gbc);
        updateCoordsLabel();

        // Кнопки действий
        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        JButton saveBtn = new JButton("Сохранить точку");
        JButton exportBtn = new JButton("Экспорт в JSON");
        JButton importBtn = new JButton("Импорт JSON");
        JButton cancelBtn = new JButton("Отмена");
        actionRow.add(saveBtn);
        actionRow.add(exportBtn);
        actionRow.add(importBtn);
        actionRow.add(cancelBtn);

        // Список точек
        JPanel listWrap = new JPanel(new BorderLayout(4, 4));
        listWrap.setBorder(new TitledBorder("Текущие точки"));
        hotspotsContainer = new JPanel();
        hotspotsContainer.setLayout(new BoxLayout(hotspotsContainer, BoxLayout.Y_AXIS));
        JScrollPane scroll = new JScrollPane(hotspotsContainer);
        listWrap.add(scroll, BorderLayout.CENTER);

        JPanel top = new JPanel(new BorderLayout(4, 4));
        top.add(form, BorderLayout.CENTER);
        top.add(actionRow, BorderLayout.SOUTH);

        // ---- Вкладка выбора панорамы из каталога ----
        FileBrowserPanel browser = new FileBrowserPanel();
        File startBrowserDir = initialBrowserDir();
        if (startBrowserDir != null && startBrowserDir.isDirectory()) {
            browser.navigateTo(startBrowserDir);
        }
        browser.setListener(new FileBrowserPanel.Listener() {
            @Override public void onFileSelected(File file) {
                // превью (плоское / панорамное) показывает сама панель
            }
            @Override public void onFileActivated(File file) {
                lastDir = file.getParentFile();
                urlField.setText(file.getAbsolutePath());
                updateSavePathLabel();
                // Сразу открываем предпросмотр для выбора направления перехода
                openPreview();
            }
        });

        JPanel browseWrap = new JPanel(new BorderLayout(4, 4));
        JLabel browseHint = new JLabel(
                "Двойной клик по файлу — выбрать панораму и задать направление перехода (предпросмотр).");
        browseHint.setForeground(new Color(90, 90, 90));
        browseHint.setBorder(new EmptyBorder(4, 4, 4, 4));
        browseWrap.add(browseHint, BorderLayout.NORTH);
        browseWrap.add(browser, BorderLayout.CENTER);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Точки", listWrap);
        tabs.addTab("Выбор панорамы", browseWrap);

        content.add(top, BorderLayout.NORTH);
        content.add(tabs, BorderLayout.CENTER);

        // Слушатели
        browseBtn.addActionListener(e -> chooseLocalFile());
        clsBtn.addActionListener(e -> urlField.setText(""));
        previewBtn.addActionListener(e -> openPreview());
        saveBtn.addActionListener(e -> saveHotspot());
        exportBtn.addActionListener(e -> exportJson());
        importBtn.addActionListener(e -> importJson());
        cancelBtn.addActionListener(e -> dispose());

        urlField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e)  { updateSavePathLabel(); }
            @Override public void removeUpdate(DocumentEvent e)  { updateSavePathLabel(); }
            @Override public void changedUpdate(DocumentEvent e) { updateSavePathLabel(); }
        });

        getRootPane().setDefaultButton(saveBtn);
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        refreshList();
        updateSavePathLabel();
    }

    // =====================================================================
    // Список текущих точек
    // =====================================================================

    private void refreshList() {
        hotspotsContainer.removeAll();
        if (hotspots.isEmpty()) {
            JLabel empty = new JLabel("Нет созданных точек");
            empty.setForeground(Color.GRAY);
            empty.setBorder(new EmptyBorder(8, 8, 8, 8));
            hotspotsContainer.add(empty);
        } else {
            for (int i = 0; i < hotspots.size(); i++) {
                hotspotsContainer.add(buildHotspotRow(i, hotspots.get(i)));
            }
        }
        hotspotsContainer.revalidate();
        hotspotsContainer.repaint();
    }

    private JComponent buildHotspotRow(int index, HotSpot hs) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(220, 220, 220)),
                new EmptyBorder(6, 8, 6, 8)));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 130));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel info = new JPanel();
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));

        JLabel nameLbl = new JLabel(hs.name == null ? "Без имени" : hs.name);
        nameLbl.setFont(nameLbl.getFont().deriveFont(Font.BOLD));

        JLabel c1 = new JLabel(String.format("Координаты: Yaw %.2f°, Pitch %.2f°", hs.yaw, hs.pitch));
        JLabel c2 = new JLabel(String.format("Направление: Yaw %.2f°, Pitch %.2f°", hs.targetYaw, hs.targetPitch));
        String urlShort = hs.panoramaUrl == null ? "" : hs.panoramaUrl;
        if (urlShort.length() > 60) urlShort = urlShort.substring(0, 60) + "...";
        JLabel c3 = new JLabel("URL: " + urlShort);
        c3.setForeground(Color.GRAY);
        c3.setFont(c3.getFont().deriveFont(10f));

        info.add(nameLbl); info.add(c1); info.add(c2); info.add(c3);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        JButton editBtn = new JButton("✏️");
        editBtn.addActionListener(e -> editHotspot(index));
        JButton delBtn = new JButton("🗑️");
        delBtn.addActionListener(e -> deleteHotspot(index));
        actions.add(editBtn); actions.add(delBtn);

        row.add(info, BorderLayout.CENTER);
        row.add(actions, BorderLayout.EAST);
        return row;
    }

    // =====================================================================
    // Выбор локального файла
    // =====================================================================

    private void chooseLocalFile() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter(
                "Панорамы (JPG, PNG, BMP)", "jpg", "jpeg", "png", "bmp"));

        File startDir = null;
        String cur = urlField.getText().trim();
        if (!cur.isEmpty() && !PathMapper.isHttpUrl(cur)) {
            File f = new File(cur);
            if (f.isAbsolute() && f.getParentFile() != null && f.getParentFile().exists()) {
                startDir = f.getParentFile();
            }
        }
        if (startDir == null && currentPanoramaUrl != null && !currentPanoramaUrl.isEmpty()) {
            if (!PathMapper.isHttpUrl(currentPanoramaUrl)) {
                File p = new File(currentPanoramaUrl);
                if (p.getParentFile() != null && p.getParentFile().exists()) {
                    startDir = p.getParentFile();
                }
            } else {
                AppSettings s = AppSettings.get();
                PathMapper m = new PathMapper(s.rootUrl, s.rootLocal);
                if (m.isConfigured()) {
                    String local = m.urlToLocal(currentPanoramaUrl);
                    if (local != null) {
                        File d = new File(local).getParentFile();
                        if (d != null && d.exists()) startDir = d;
                    }
                }
            }
        }
        if (startDir == null && lastDir != null && lastDir.exists()) startDir = lastDir;
        if (startDir != null) fc.setCurrentDirectory(startDir);

        int r = fc.showOpenDialog(this);
        if (r == JFileChooser.APPROVE_OPTION) {
            File f = fc.getSelectedFile();
            lastDir = f.getParentFile();
            urlField.setText(f.getAbsolutePath());
        }
    }

    // =====================================================================
    // Предпросмотр
    // =====================================================================

    private void openPreview() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Введите URL панорамы",
                    "Ошибка", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String resolved = resolveForPreview(url);
        PreviewDialog pd = new PreviewDialog(ownerFrame, resolved, targetPitch, targetYaw);
        pd.setVisible(true);

        if (pd.isConfirmed()) {
            targetPitch = pd.getSelectedPitch();
            targetYaw = pd.getSelectedYaw();
            hasTargetCoords = true;
            updateCoordsLabel();
        }
    }

    private String resolveForPreview(String url) {
        if (PathMapper.isHttpUrl(url)) {
            AppSettings s = AppSettings.get();
            PathMapper m = new PathMapper(s.rootUrl, s.rootLocal);
            if (m.isConfigured()) {
                String local = m.urlToLocal(url);
                if (local != null && new File(local).exists()) return local;
            }
            return url;
        }

        File f = new File(url);
        if (f.isAbsolute()) return url;

        File baseDir = getBaseDirForRelative();
        if (baseDir == null) return url;
        return new File(baseDir, url).getAbsolutePath();
    }

    /** Каталог, относительно которого резолвятся относительные пути (каталог JSON/панорамы). */
    private File getBaseDirForRelative() {
        if (currentJsonFile != null && currentJsonFile.getParentFile() != null) {
            return currentJsonFile.getParentFile();
        }
        if (currentPanoramaUrl == null || currentPanoramaUrl.isEmpty()) return null;
        if (PathMapper.isHttpUrl(currentPanoramaUrl)) {
            AppSettings s = AppSettings.get();
            PathMapper m = new PathMapper(s.rootUrl, s.rootLocal);
            if (m.isConfigured()) {
                String local = m.urlToLocal(currentPanoramaUrl);
                if (local != null) return new File(local).getParentFile();
            }
            return null;
        }
        return new File(currentPanoramaUrl).getParentFile();
    }

    /** Стартовый каталог для встроенного навигатора в HotSpotDialog. */
    private File initialBrowserDir() {
        File base = getBaseDirForRelative();
        if (base != null && base.isDirectory()) return base;
        if (lastDir != null && lastDir.isDirectory()) return lastDir;
        return null;
    }

    // =====================================================================
    // Преобразование URL при сохранении
    // =====================================================================

    /** Показывает пользователю, что реально попадёт в JSON. */
    private void updateSavePathLabel() {
        String url = urlField.getText().trim();
        if (url.isEmpty()) { savePathLabel.setText(" "); return; }
        String saved = computeSavedUrl(url);
        String display = saved;
        if (display.length() > 90) display = "…" + display.substring(display.length() - 87);
        savePathLabel.setText("→ в JSON: " + display);
    }

    /**
     * Возвращает строку panorama_url для записи в JSON в соответствии
     * с текущими настройками (AppSettings.useRelativePaths).
     */
    private String computeSavedUrl(String url) {
        if (url == null || url.isEmpty()) return "";

        AppSettings s = AppSettings.get();
        if (s.useRelativePaths) {
            if (PathMapper.isHttpUrl(url)) {
                PathMapper m = new PathMapper(s.rootUrl, s.rootLocal);
                if (m.isConfigured()) {
                    String local = m.urlToLocal(url);
                    if (local != null) return computeRelativePath(local);
                }
                return url; // URL не мапится — оставляем как есть
            }
            return computeRelativePath(url);
        }

        PathMapper m = new PathMapper(s.rootUrl, s.rootLocal);
        return m.resolveForSaving(url, false);
    }

    /**
     * Относительный путь от каталога JSON (текущей панорамы) к target.
     * Если target уже относительный — возвращается как есть.
     * Если target — URL — возвращается как есть (без маппинга не преобразовать).
     */
    private String computeRelativePath(String target) {
        if (target == null || target.isEmpty()) return target;
        if (PathMapper.isHttpUrl(target)) return target;

        File targetFile = new File(target);
        if (!targetFile.isAbsolute()) return target;

        File baseDir = getBaseDirForRelative();
        if (baseDir == null) return target;

        try {
            Path base = baseDir.toPath().toAbsolutePath().normalize();
            Path targetPath = targetFile.toPath().toAbsolutePath().normalize();
            Path rel = base.relativize(targetPath);
            return rel.toString().replace('\\', '/');
        } catch (Exception e) {
            // Разные диски на Windows, либо другая ошибка
            return target;
        }
    }

    // =====================================================================
    // Сохранение / редактирование / удаление
    // =====================================================================

    private void saveHotspot() {
        String name = nameField.getText().trim();
        String type = (String) typeCombo.getSelectedItem();
        String text = textField.getText().trim();
        String url = urlField.getText().trim();

        if (url.isEmpty()) {
            JOptionPane.showMessageDialog(this, "URL панорамы обязателен для заполнения",
                    "Ошибка", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (!hasTargetCoords) {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Координаты направления камеры не выбраны.\n" +
                            "Использовать значение по умолчанию (0,0)?",
                    "Подтверждение", JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION) return;
            targetPitch = 0.0; targetYaw = 0.0;
            hasTargetCoords = true;
        }

        HotSpot old = null;
        double posPitch, posYaw;
        if (editingIndex >= 0 && editingIndex < hotspots.size()) {
            old = hotspots.get(editingIndex);
            posPitch = old.pitch;
            posYaw = old.yaw;
        } else {
            posPitch = clickPitch;
            posYaw = clickYaw;
        }

        HotSpot hs = new HotSpot(posPitch, posYaw);
        hs.name = name.isEmpty() ? "Без имени" : name;
        hs.type = type;
        hs.text = text.isEmpty() ? "Точка перехода" : text;
        hs.targetPitch = targetPitch;
        hs.targetYaw = targetYaw;
        hs.panoramaUrl = computeSavedUrl(url);

        if (old != null) {
            hs.id = old.id;
            hs.createdAt = old.createdAt;
            hotspots.set(editingIndex, hs);
            editingIndex = -1;
        } else {
            hotspots.add(hs);
        }

        // Сброс формы
        nameField.setText("");
        typeCombo.setSelectedItem("scene");
        textField.setText("");
        hasTargetCoords = false;
        targetPitch = 0.0; targetYaw = 0.0;
        updateCoordsLabel();

        refreshList();
        notifyChanged();
    }

    private void editHotspot(int index) {
        if (index < 0 || index >= hotspots.size()) return;
        HotSpot hs = hotspots.get(index);
        editingIndex = index;
        nameField.setText(hs.name == null ? "" : hs.name);
        typeCombo.setSelectedItem(hs.type == null ? "scene" : hs.type);
        textField.setText(hs.text == null ? "" : hs.text);
        urlField.setText(hs.panoramaUrl == null ? "" : hs.panoramaUrl);
        targetPitch = hs.targetPitch;
        targetYaw = hs.targetYaw;
        hasTargetCoords = true;
        updateCoordsLabel();
        nameField.requestFocusInWindow();
    }

    private void deleteHotspot(int index) {
        if (index < 0 || index >= hotspots.size()) return;
        int answer = JOptionPane.showConfirmDialog(this,
                "Удалить эту точку?", "Подтверждение", JOptionPane.YES_NO_OPTION);
        if (answer != JOptionPane.YES_OPTION) return;

        hotspots.remove(index);
        if (editingIndex == index) editingIndex = -1;
        else if (editingIndex > index) editingIndex--;

        refreshList();
        notifyChanged();
    }

    // =====================================================================
    // Импорт / экспорт JSON
    // =====================================================================

    private void exportJson() {
        if (hotspots.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Нет точек для экспорта",
                    "Экспорт", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setSelectedFile(new File(JsonStorage.getExportFileName(currentPanoramaUrl)));
        int r = fc.showSaveDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File out = fc.getSelectedFile();
        lastDir = out.getParentFile();
        JsonStorage.CameraState state = new JsonStorage.CameraState();
        if (viewer != null) { state.pitchCam = viewer.getPitch(); state.yawCam = viewer.getYaw(); }
        try {
            JsonStorage.saveHotSpots(out, hotspots, state);
            JOptionPane.showMessageDialog(this, "JSON сохранён:\n" + out.getAbsolutePath(),
                    "Экспорт", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this, "Ошибка сохранения: " + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void importJson() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setFileFilter(new FileNameExtensionFilter("JSON", "json"));
        int r = fc.showOpenDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File in = fc.getSelectedFile();
        lastDir = in.getParentFile();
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
        refreshList();
        notifyChanged();
        JOptionPane.showMessageDialog(this,
                String.format("Импорт завершён.%nДобавлено %d.%nВсего: %d", added, hotspots.size()),
                "Импорт", JOptionPane.INFORMATION_MESSAGE);
    }

    // =====================================================================
    // Утилиты
    // =====================================================================

    private void notifyChanged() { if (onChanged != null) onChanged.accept(hotspots); }

    private void updateCoordsLabel() {
        if (hasTargetCoords) {
            coordsLabel.setText(String.format("Yaw %.2f°, Pitch %.2f°  ✓ выбрано", targetYaw, targetPitch));
            coordsLabel.setForeground(new Color(0, 128, 0));
        } else {
            coordsLabel.setText("не выбрано (используйте «Предпросмотр»)");
            coordsLabel.setForeground(Color.GRAY);
        }
    }

    /** Внешний вход для редактирования точки по индексу. */
    public void beginEdit(int index) {
        if (index < 0 || index >= hotspots.size()) return;
        editHotspot(index);
    }
}
