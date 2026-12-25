package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;
import java.io.File;

/**
 * Диалог настройки привязки URL ↔ локальный путь.
 *
 * Поля:
 *   rootUrl           — корневой URL, например "http://www.smwrap.ru:9092/Pano360Git"
 *   rootLocal         — локальный корень, например "E:\AppServ\www\Pano360.git\img"
 *   useRelativePaths  — писать в panorama_url относительный путь (относительно rootLocal)
 *   autoSave          — автосохранение JSON
 *
 * Сохраняет значения в AppSettings и вызывает AppSettings.save().
 */
public class SettingsDialog extends JDialog {

    private final AppSettings settings = AppSettings.get();

    private JTextField rootUrlField;
    private JTextField rootLocalField;
    private JCheckBox useRelativeCheck;
    private JCheckBox autoSaveCheck;

    public SettingsDialog(Window owner) {
        super(owner, "Привязка URL ↔ локальный путь", ModalityType.APPLICATION_MODAL);
        initUI();
        setSize(640, 340);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private void initUI() {
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(new EmptyBorder(12, 12, 12, 12));
        setContentPane(content);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(new TitledBorder("Привязка корней"));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // rootUrl
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        form.add(new JLabel("URL-корень:"), gbc);
        rootUrlField = new JTextField(settings.rootUrl);
        rootUrlField.setToolTipText("Например: http://www.smwrap.ru:9092/Pano360Git");
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(rootUrlField, gbc);

        // rootLocal
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0;
        form.add(new JLabel("Локальный корень:"), gbc);
        JPanel localPanel = new JPanel(new BorderLayout(4, 0));
        rootLocalField = new JTextField(settings.rootLocal);
        JButton browseBtn = new JButton("…");
        browseBtn.setToolTipText("Выбрать каталог");
        localPanel.add(rootLocalField, BorderLayout.CENTER);
        localPanel.add(browseBtn, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(localPanel, gbc);

        // Опции
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 2; gbc.weightx = 1;
        useRelativeCheck = new JCheckBox(
                "Сохранять относительный путь в panorama_url (относительно локального корня)",
                settings.useRelativePaths);
        form.add(useRelativeCheck, gbc);

        gbc.gridx = 0; gbc.gridy = 3; gbc.gridwidth = 2;
        autoSaveCheck = new JCheckBox("Автосохранение JSON после изменений",
                settings.autoSave);
        form.add(autoSaveCheck, gbc);

        // Подсказка
        gbc.gridx = 0; gbc.gridy = 4; gbc.gridwidth = 2; gbc.weightx = 1;
        JLabel hint = new JLabel("<html><div style='width:500px'>" +
                "<b>Пример:</b> URL <code>http://www.smwrap.ru:9092/Pano360Git/img/Tailand_2024/Phuket/PIC_20240604_174759.jpg</code><br>" +
                "будет сконвертирован в <code>E:\\AppServ\\www\\Pano360.git\\img\\Tailand_2024\\Phuket\\PIC_20240604_174759.jpg</code>" +
                "</div></html>");
        hint.setForeground(new Color(90, 90, 90));
        form.add(hint, gbc);

        content.add(form, BorderLayout.CENTER);

        // Кнопки
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton okBtn = new JButton("Сохранить");
        JButton cancelBtn = new JButton("Отмена");
        btns.add(okBtn);
        btns.add(cancelBtn);
        content.add(btns, BorderLayout.SOUTH);

        // Слушатели
        browseBtn.addActionListener(e -> chooseLocalRoot());
        okBtn.addActionListener(e -> { saveSettings(); dispose(); });
        cancelBtn.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(okBtn);
    }

    private void chooseLocalRoot() {
        JFileChooser fc = new JFileChooser();
        fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        String cur = rootLocalField.getText().trim();
        if (!cur.isEmpty()) {
            File f = new File(cur);
            if (f.exists()) fc.setCurrentDirectory(f);
        }
        int r = fc.showOpenDialog(this);
        if (r == JFileChooser.APPROVE_OPTION) {
            File dir = fc.getSelectedFile();
            rootLocalField.setText(dir.getAbsolutePath());
        }
    }

    private void saveSettings() {
        settings.rootUrl = rootUrlField.getText().trim();
        settings.rootLocal = rootLocalField.getText().trim();
        settings.useRelativePaths = useRelativeCheck.isSelected();
        settings.autoSave = autoSaveCheck.isSelected();
        settings.save();
    }
}