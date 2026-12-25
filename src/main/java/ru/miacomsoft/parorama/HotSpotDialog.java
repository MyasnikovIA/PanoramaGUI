package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;

/**
 * Модальное окно настройки HotSpot — аналог #hotspotModal из edit.html.
 *
 * Особенности:
 *  - форма name/type/text/url
 *  - кнопки cls, Предпросмотр, Сохранить точку, Экспорт JSON, Импорт JSON, Отмена
 *  - список текущих точек с кнопками ✏️ (edit) / 🗑️ (delete)
 *  - targetPitch/targetYaw заполняются после закрытия PreviewDialog
 *  - при редактировании сохраняется id и createdAt исходной точки
 *  - изменения немедленно отражаются в viewer через onChanged callback
 */
public class HotSpotDialog extends JDialog {

    private final PanoramaViewer viewer;
    private final List<HotSpot> hotspots;              // разделяемый список
    private final String currentPanoramaUrl;
    private final double clickPitch, clickYaw;         // координаты точки на текущей панораме
    private final Consumer<List<HotSpot>> onChanged;   // уведомление родителя
    private final Frame ownerFrame;

    // ---- Форма ----
    private JTextField nameField;
    private JComboBox<String> typeCombo;
    private JTextField textField;
    private JTextField urlField;
    private JLabel coordsLabel;
    private JPanel hotspotsContainer;

    // ---- Направление из PreviewDialog ----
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
                         double clickPitch,
                         double clickYaw,
                         Consumer<List<HotSpot>> onChanged) {
        super(owner, "Настройка HotSpot", true);

        this.ownerFrame = owner;
        this.viewer = viewer;
        this.hotspots = hotspots;
        this.currentPanoramaUrl = currentPanoramaUrl == null ? "" : currentPanoramaUrl;
        this.clickPitch = clickPitch;
        this.clickYaw = clickYaw;
        this.onChanged = onChanged;

        initUI();
        setSize(760, 640);
        setLocationRelativeTo(owner);
    }

    // =====================================================================
    // Построение UI
    // =====================================================================

    private void initUI() {
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(new EmptyBorder(10, 10, 10, 10));
        setContentPane(content);

        // ---------- Форма ----------
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Название
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        form.add(new JLabel("Название:"), gbc);
        nameField = new JTextField();
        nameField.setToolTipText("Введите название (необязательно)");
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
        textField.setToolTipText("Текст, который будет отображаться");
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(textField, gbc);

        // URL панорамы
        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0;
        form.add(new JLabel("URL панорамы:"), gbc);
        JPanel urlPanel = new JPanel(new BorderLayout(4, 0));
        urlField = new JTextField(currentPanoramaUrl);
        JButton clsBtn = new JButton("cls");
        JButton previewBtn = new JButton("Предпросмотр");
        JPanel urlBtns = new JPanel(new GridLayout(1, 2, 4, 0));
        urlBtns.add(clsBtn);
        urlBtns.add(previewBtn);
        urlPanel.add(urlField, BorderLayout.CENTER);
        urlPanel.add(urlBtns, BorderLayout.EAST);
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

        // ---------- Список текущих точек ----------
        JPanel listWrap = new JPanel(new BorderLayout(4, 4));
        listWrap.setBorder(new TitledBorder("Текущие точки"));
        hotspotsContainer = new JPanel();
        hotspotsContainer.setLayout(new BoxLayout(hotspotsContainer, BoxLayout.Y_AXIS));
        JScrollPane scroll = new JScrollPane(hotspotsContainer);
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        listWrap.add(scroll, BorderLayout.CENTER);

        // ---------- Компоновка ----------
        JPanel top = new JPanel(new BorderLayout(4, 4));
        top.add(form, BorderLayout.CENTER);
        top.add(actionRow, BorderLayout.SOUTH);

        content.add(top, BorderLayout.NORTH);
        content.add(listWrap, BorderLayout.CENTER);

        // ---------- Слушатели ----------
        clsBtn.addActionListener(e -> urlField.setText(""));
        previewBtn.addActionListener(e -> openPreview());
        saveBtn.addActionListener(e -> saveHotspot());
        exportBtn.addActionListener(e -> exportJson());
        importBtn.addActionListener(e -> importJson());
        cancelBtn.addActionListener(e -> dispose());

        getRootPane().setDefaultButton(saveBtn);
        getRootPane().registerKeyboardAction(
                e -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        refreshList();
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

        JLabel c1 = new JLabel(String.format(
                "Координаты: Yaw %.2f°, Pitch %.2f°", hs.yaw, hs.pitch));
        JLabel c2 = new JLabel(String.format(
                "Направление: Yaw %.2f°, Pitch %.2f°", hs.targetYaw, hs.targetPitch));

        String urlShort = hs.panoramaUrl == null ? "" : hs.panoramaUrl;
        if (urlShort.length() > 60) urlShort = urlShort.substring(0, 60) + "...";
        JLabel c3 = new JLabel("URL: " + urlShort);
        c3.setForeground(Color.GRAY);
        c3.setFont(c3.getFont().deriveFont(10f));

        info.add(nameLbl);
        info.add(c1);
        info.add(c2);
        info.add(c3);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        JButton editBtn = new JButton("✏️");
        editBtn.setToolTipText("Редактировать");
        editBtn.addActionListener(e -> editHotspot(index));
        JButton delBtn = new JButton("🗑️");
        delBtn.setToolTipText("Удалить");
        delBtn.addActionListener(e -> deleteHotspot(index));
        actions.add(editBtn);
        actions.add(delBtn);

        row.add(info, BorderLayout.CENTER);
        row.add(actions, BorderLayout.EAST);
        return row;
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

        PreviewDialog pd = new PreviewDialog(ownerFrame, url, targetPitch, targetYaw);
        pd.setVisible(true);

        if (pd.isConfirmed()) {
            targetPitch = pd.getSelectedPitch();
            targetYaw = pd.getSelectedYaw();
            hasTargetCoords = true;
            updateCoordsLabel();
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
            JOptionPane.showMessageDialog(this,
                    "URL панорамы обязателен для заполнения",
                    "Ошибка", JOptionPane.WARNING_MESSAGE);
            return;
        }

        if (!hasTargetCoords) {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Координаты направления камеры не выбраны.\n" +
                            "Использовать значение по умолчанию (0,0)?",
                    "Подтверждение", JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION) return;
            targetPitch = 0.0;
            targetYaw = 0.0;
            hasTargetCoords = true;
        }

        // Координаты позиции HotSpot: при редактировании — берём из старой точки,
        // иначе — из координат двойного клика на текущей панораме.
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
        hs.panoramaUrl = url;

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
        targetPitch = 0.0;
        targetYaw = 0.0;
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

        // Фокус на поле имени для быстрого редактирования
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
        String defaultName = JsonStorage.getExportFileName(currentPanoramaUrl);
        fc.setSelectedFile(new File(defaultName));
        int r = fc.showSaveDialog(this);
        if (r != JFileChooser.APPROVE_OPTION) return;

        File out = fc.getSelectedFile();
        lastDir = out.getParentFile();

        JsonStorage.CameraState state = new JsonStorage.CameraState();
        if (viewer != null) {
            state.pitchCam = viewer.getPitch();
            state.yawCam = viewer.getYaw();
        }

        try {
            JsonStorage.saveHotSpots(out, hotspots, state);
            JOptionPane.showMessageDialog(this,
                    "JSON сохранён:\n" + out.getAbsolutePath(),
                    "Экспорт", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(this,
                    "Ошибка сохранения: " + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void importJson() {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("JSON", "json"));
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

        // Исключаем дубликаты по id
        int added = 0;
        for (HotSpot h : imported) {
            boolean dup = false;
            for (HotSpot e : hotspots) {
                if (e.id == h.id) { dup = true; break; }
            }
            if (!dup) {
                hotspots.add(h);
                added++;
            }
        }

        refreshList();
        notifyChanged();

        JOptionPane.showMessageDialog(this,
                String.format("Импорт завершён.%nДобавлено %d.%nВсего: %d",
                        added, hotspots.size()),
                "Импорт", JOptionPane.INFORMATION_MESSAGE);
    }

    // =====================================================================
    // Утилиты
    // =====================================================================

    private void notifyChanged() {
        if (onChanged != null) {
            onChanged.accept(hotspots);
        }
    }

    private void updateCoordsLabel() {
        if (hasTargetCoords) {
            coordsLabel.setText(String.format(
                    "Yaw %.2f°, Pitch %.2f°  ✓ выбрано", targetYaw, targetPitch));
            coordsLabel.setForeground(new Color(0, 128, 0));
        } else {
            coordsLabel.setText("не выбрано (используйте «Предпросмотр»)");
            coordsLabel.setForeground(Color.GRAY);
        }
    }
    /**
     * Публичный вход для «начать редактирование точки по индексу».
     * Вызывается из PanoramaApp.openEditDialogFor().
     * Переадресует вызов внутреннему editHotspot().
     */
    public void beginEdit(int index) {
        if (index < 0 || index >= hotspots.size()) return;
        editHotspot(index);
    }
}