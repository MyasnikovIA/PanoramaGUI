package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * Модальный диалог склейки одного файла «два рыбих глаза -> панорама».
 *
 *  - параметры FOV / смешивание меняются «на лету», предпросмотр обновляется;
 *  - предпросмотр можно переключать плоский / 360 (чекбокс «Панорама»);
 *  - сохранение: заменить исходный файл ИЛИ сохранить рядом с новым именем.
 *
 * Замена: сначала создаётся новый (временный) файл, затем старый удаляется,
 * и новому присваивается старое имя (как требовалось).
 */
public class StitchDialog extends JDialog {

    private static final int PREVIEW_WIDTH = 1000;

    private final File sourceFile;
    private final Runnable onSaved;

    private final ImagePreviewPanel preview;
    private final JSpinner fovSpinner;
    private final JSpinner blendSpinner;
    private final JRadioButton replaceRadio;
    private final JRadioButton newNameRadio;
    private final JTextField nameField;
    private final JButton saveBtn;
    private final JComboBox<CameraModel> modelCombo;
    private final JCheckBox flipYCheck;
    private final JSpinner qualitySpinner;
    private boolean updatingFromModel = false;

    private SwingWorker<BufferedImage, Void> previewWorker;
    private SwingWorker<File, Void> saveWorker;
    private Timer previewTimer;

    public StitchDialog(Window owner, File sourceFile, Runnable onSaved) {
        super(owner, "Склейка панорамы: " + sourceFile.getName(), ModalityType.APPLICATION_MODAL);
        this.sourceFile = sourceFile;
        this.onSaved = onSaved;

        setLayout(new BorderLayout(8, 8));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(10, 10, 10, 10));

        // ---- Верх: параметры ----
        JPanel params = new JPanel(new GridLayout(2, 1, 4, 0));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        row1.add(new JLabel("Исходник: " + sourceFile.getName()));
        row1.add(Box.createHorizontalStrut(12));
        row1.add(new JLabel("Модель:"));
        modelCombo = new JComboBox<>(CameraModel.values());
        row1.add(modelCombo);
        row1.add(new JLabel("FOV, °:"));
        fovSpinner = new JSpinner(new SpinnerNumberModel(195.0, 10.0, 359.0, 0.5));
        row1.add(fovSpinner);
        row1.add(new JLabel("Смешивание:"));
        blendSpinner = new JSpinner(new SpinnerNumberModel(0.2, 0.02, 1.0, 0.02));
        row1.add(blendSpinner);
        params.add(row1);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        flipYCheck = new JCheckBox("Flip Y (отразить по вертикали)");
        row2.add(flipYCheck);
        row2.add(new JLabel("Качество JPEG:"));
        qualitySpinner = new JSpinner(new SpinnerNumberModel(95, 1, 100, 1));
        row2.add(qualitySpinner);
        params.add(row2);

        add(params, BorderLayout.NORTH);

        // ---- Центр: предпросмотр ----
        preview = new ImagePreviewPanel();
        add(preview, BorderLayout.CENTER);

        // ---- Низ: сохранение ----
        JPanel south = new JPanel(new BorderLayout(6, 6));

        JPanel saveOpts = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(2, 4, 2, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        replaceRadio = new JRadioButton("Заменить исходный файл");
        newNameRadio = new JRadioButton("Сохранить рядом с новым именем:");
        ButtonGroup group = new ButtonGroup();
        group.add(replaceRadio);
        group.add(newNameRadio);
        newNameRadio.setSelected(true);

        nameField = new JTextField(defaultNewName(sourceFile), 26);

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        saveOpts.add(replaceRadio, gbc);
        gbc.gridx = 0; gbc.gridy = 1;
        saveOpts.add(newNameRadio, gbc);
        gbc.gridx = 1; gbc.weightx = 1;
        saveOpts.add(nameField, gbc);

        Runnable sync = () -> nameField.setEnabled(newNameRadio.isSelected());
        newNameRadio.addActionListener(e -> sync.run());
        replaceRadio.addActionListener(e -> sync.run());
        sync.run();

        south.add(saveOpts, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        saveBtn = new JButton("Сохранить");
        JButton cancelBtn = new JButton("Отмена");
        btns.add(saveBtn);
        btns.add(cancelBtn);
        south.add(btns, BorderLayout.EAST);

        add(south, BorderLayout.SOUTH);

        // ---- Слушатели ----
        previewTimer = new Timer(250, e -> updatePreview());
        previewTimer.setRepeats(false);
        fovSpinner.addChangeListener(e -> previewTimer.restart());
        blendSpinner.addChangeListener(e -> previewTimer.restart());
        flipYCheck.addActionListener(e -> previewTimer.restart());

        // Выбор модели подставляет FOV и Flip Y.
        modelCombo.addActionListener(e -> {
            if (updatingFromModel) return;
            CameraModel m = (CameraModel) modelCombo.getSelectedItem();
            if (m != null && m != CameraModel.CUSTOM) {
                updatingFromModel = true;
                try {
                    fovSpinner.setValue(m.defaultFov);
                    flipYCheck.setSelected(m.flipY);
                } finally {
                    updatingFromModel = false;
                }
                previewTimer.restart();
            }
        });

        // Ручное изменение FOV — модель в CUSTOM.
        fovSpinner.addChangeListener(e -> {
            if (updatingFromModel) return;
            CameraModel m = (CameraModel) modelCombo.getSelectedItem();
            if (m != null && m != CameraModel.CUSTOM) {
                double cur = ((Number) fovSpinner.getValue()).doubleValue();
                if (Math.abs(cur - m.defaultFov) > 0.01) {
                    updatingFromModel = true;
                    try {
                        modelCombo.setSelectedItem(CameraModel.CUSTOM);
                    } finally {
                        updatingFromModel = false;
                    }
                }
            }
        });

        saveBtn.addActionListener(e -> doSave());
        cancelBtn.addActionListener(e -> dispose());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        setSize(960, 700);
        setLocationRelativeTo(owner);

        updatePreview();
    }

    private static String defaultNewName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        if (dot > 0) n = n.substring(0, dot);
        return "pano_" + n + ".jpg";
    }

    // =====================================================================
    // Предпросмотр
    // =====================================================================

    private void updatePreview() {
        if (previewWorker != null && !previewWorker.isDone()) {
            previewWorker.cancel(true);
        }
        final double fov = ((Number) fovSpinner.getValue()).doubleValue();
        final double blend = ((Number) blendSpinner.getValue()).doubleValue();
        final boolean flipY = flipYCheck.isSelected();

        previewWorker = new SwingWorker<BufferedImage, Void>() {
            @Override
            protected BufferedImage doInBackground() throws Exception {
                FisheyeConverter conv = new FisheyeConverter();
                conv.setFov(fov);
                conv.setFlipY(flipY);
                conv.setBlendWidth(blend);
                return conv.preview(sourceFile, PREVIEW_WIDTH);
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                try {
                    preview.setImage(get());
                } catch (Exception ex) {
                    preview.setImage((BufferedImage) null);
                }
            }
        };
        previewWorker.execute();
    }

    // =====================================================================
    // Сохранение
    // =====================================================================

    private void doSave() {
        if (saveWorker != null && !saveWorker.isDone()) return;
        saveBtn.setEnabled(false);

        final double fov = ((Number) fovSpinner.getValue()).doubleValue();
        final double blend = ((Number) blendSpinner.getValue()).doubleValue();
        final boolean flipY = flipYCheck.isSelected();
        final int quality = ((Number) qualitySpinner.getValue()).intValue();
        final boolean replace = replaceRadio.isSelected();

        File target;
        File tempFile = null;
        try {
            if (replace) {
                tempFile = File.createTempFile("stitch_", ".jpg", sourceFile.getParentFile());
                target = sourceFile;
            } else {
                String name = nameField.getText().trim();
                if (name.isEmpty()) name = defaultNewName(sourceFile);
                if (!name.toLowerCase().endsWith(".jpg") && !name.toLowerCase().endsWith(".jpeg")) {
                    name += ".jpg";
                }
                target = new File(sourceFile.getParentFile(), name);
                if (target.exists() && !target.equals(sourceFile)) {
                    int ans = JOptionPane.showConfirmDialog(this,
                            "Файл «" + target.getName() + "» уже существует. Заменить?",
                            "Сохранение", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                    if (ans != JOptionPane.YES_OPTION) {
                        saveBtn.setEnabled(true);
                        return;
                    }
                }
            }
        } catch (IOException ex) {
            saveBtn.setEnabled(true);
            JOptionPane.showMessageDialog(this, "Ошибка: " + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
            return;
        }

        final File finalTarget = target;
        final File finalTemp = tempFile;

        saveWorker = new SwingWorker<File, Void>() {
            @Override
            protected File doInBackground() throws Exception {
                FisheyeConverter conv = new FisheyeConverter();
                conv.setFov(fov);
                conv.setFlipY(flipY);
                conv.setQuality(quality);
                conv.setBlendWidth(blend);

                if (replace) {
                    // 1) новый файл во временный
                    conv.convert(sourceFile.toPath(), finalTemp.toPath());
                    // 2) удаляем старый
                    Files.delete(sourceFile.toPath());
                    // 3) присваиваем новому старое имя
                    Files.move(finalTemp.toPath(), sourceFile.toPath(),
                            StandardCopyOption.REPLACE_EXISTING);
                    return sourceFile;
                } else {
                    conv.convert(sourceFile.toPath(), finalTarget.toPath());
                    return finalTarget;
                }
            }

            @Override
            protected void done() {
                saveBtn.setEnabled(true);
                try {
                    File saved = get();
                    if (onSaved != null) onSaved.run();
                    JOptionPane.showMessageDialog(StitchDialog.this,
                            "Сохранено: " + saved.getAbsolutePath(),
                            "Склейка панорамы", JOptionPane.INFORMATION_MESSAGE);
                    dispose();
                } catch (Exception ex) {
                    // Если исходник ещё на месте — убираем временный файл.
                    if (finalTemp != null && finalTemp.exists() && sourceFile.exists()) {
                        try { Files.deleteIfExists(finalTemp.toPath()); } catch (IOException ignored) {}
                    }
                    JOptionPane.showMessageDialog(StitchDialog.this,
                            "Ошибка сохранения:\n" + causeMessage(ex),
                            "Ошибка", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        saveWorker.execute();
    }

    private static String causeMessage(Throwable t) {
        Throwable c = t;
        while (c.getCause() != null) c = c.getCause();
        return c.getMessage() != null ? c.getMessage() : c.toString();
    }
}
