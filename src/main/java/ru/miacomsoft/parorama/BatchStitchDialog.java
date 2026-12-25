package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * Модальное окно массового склеивания (перенос функционала MiSphereConverter).
 *
 * Исходный каталог по умолчанию — текущий каталог файлового навигатора.
 * Новое: выбор модели камеры (FOV/FlipY), ручной FOV, Flip Y, число потоков,
 * качество JPEG.
 */
public class BatchStitchDialog extends JDialog {

    private final JTextField sourceField = new JTextField(30);
    private final JTextField targetField = new JTextField(30);

    private final JTextArea logArea = new JTextArea(15, 70);

    private final JButton convertButton = new JButton("Конвертировать в панораму");
    private final JButton stopButton = new JButton("Остановить");
    private final JProgressBar progressBar = new JProgressBar(0, 100);
    private final JCheckBox skipCheckBox =
            new JCheckBox("Пропускать проверку формата (ускоряет работу)");

    // ── Новые контролы ──
    private final JComboBox<CameraModel> modelCombo =
            new JComboBox<>(CameraModel.values());
    private final JSpinner fovSpinner =
            new JSpinner(new SpinnerNumberModel(FisheyeConverter.DEFAULT_FOV, 10.0, 359.0, 0.5));
    private final JCheckBox flipYCheck =
            new JCheckBox("Flip Y (отразить по вертикали)");
    private final JSpinner threadsSpinner =
            new JSpinner(new SpinnerNumberModel(0, 0, 64, 1));
    private final JSpinner qualitySpinner =
            new JSpinner(new SpinnerNumberModel(95, 1, 100, 1));

    private boolean updatingFromModel = false;

    private SwingWorker<Void, String> currentWorker;
    private DirectoryConverter activeConverter;

    public BatchStitchDialog(Window owner, File initialSourceDir) {
        super(owner, "Массовое склеивание панорам (360 -> панорама)", ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout(10, 10));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel top = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.fill = GridBagConstraints.HORIZONTAL;

        // Пути
        c.gridx = 0; c.gridy = 0; c.weightx = 0; c.gridwidth = 1;
        top.add(new JLabel("Исходный каталог:"), c);
        c.gridx = 1; c.weightx = 1;
        top.add(sourceField, c);
        c.gridx = 2; c.weightx = 0;
        JButton srcBtn = new JButton("...");
        srcBtn.addActionListener(e -> chooseFolder(sourceField));
        top.add(srcBtn, c);

        c.gridx = 0; c.gridy = 1; c.weightx = 0;
        top.add(new JLabel("Результат:"), c);
        c.gridx = 1; c.weightx = 1;
        top.add(targetField, c);
        c.gridx = 2; c.weightx = 0;
        JButton tgtBtn = new JButton("...");
        tgtBtn.addActionListener(e -> chooseFolder(targetField));
        top.add(tgtBtn, c);

        // Модель камеры
        c.gridx = 0; c.gridy = 2; c.weightx = 0; c.gridwidth = 1;
        top.add(new JLabel("Модель камеры:"), c);
        c.gridx = 1; c.weightx = 1; c.gridwidth = 2;
        top.add(modelCombo, c);

        // FOV + FlipY + Threads + Quality
        c.gridx = 0; c.gridy = 3; c.weightx = 0; c.gridwidth = 1;
        top.add(new JLabel("FOV одного объектива:"), c);
        c.gridx = 1; c.weightx = 1; c.gridwidth = 2;
        JPanel settingsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        settingsRow.add(fovSpinner);
        settingsRow.add(new JLabel("°"));
        settingsRow.add(flipYCheck);
        settingsRow.add(new JLabel("   Потоков:"));
        settingsRow.add(threadsSpinner);
        settingsRow.add(new JLabel("   Качество JPEG:"));
        settingsRow.add(qualitySpinner);
        top.add(settingsRow, c);

        // Подсказка
        c.gridx = 0; c.gridy = 4; c.weightx = 1; c.gridwidth = 3;
        JLabel hint = new JLabel(
                "<html><i>Выбор модели подставляет FOV и Flip Y. " +
                        "При ручном изменении FOV модель переключается в CUSTOM. " +
                        "Потоков = 0 → авто (кол-во ядер).</i></html>");
        hint.setForeground(new Color(0x808080));
        top.add(hint, c);

        // Кнопки
        c.gridx = 0; c.gridy = 5; c.gridwidth = 3; c.weightx = 1;
        JPanel controlPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 15, 0));
        controlPanel.add(convertButton);
        controlPanel.add(stopButton);
        controlPanel.add(skipCheckBox);
        top.add(controlPanel, c);

        // Прогресс-бар
        c.gridx = 0; c.gridy = 6; c.gridwidth = 3; c.weightx = 1;
        c.insets = new Insets(10, 3, 3, 3);
        progressBar.setStringPainted(true);
        progressBar.setValue(0);
        progressBar.setString("0%");
        top.add(progressBar, c);

        add(top, BorderLayout.NORTH);

        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        add(new JScrollPane(logArea), BorderLayout.CENTER);

        stopButton.setEnabled(false);
        convertButton.addActionListener(e -> runConversion());
        stopButton.addActionListener(e -> stopConversion());

        if (initialSourceDir != null) {
            sourceField.setText(initialSourceDir.getAbsolutePath());
            targetField.setText(new File(initialSourceDir, "panoramas").getAbsolutePath());
        }

        // Реакция на выбор модели — подставляет FOV и Flip Y.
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

        setSize(980, 760);
        setLocationRelativeTo(owner);
    }

    private void chooseFolder(JTextField target) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);

        String currentText = target.getText().trim();
        if (!currentText.isEmpty()) {
            File currentDir = new File(currentText);
            if (currentDir.exists() && currentDir.isDirectory()) {
                chooser.setCurrentDirectory(currentDir);
            }
        }

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            target.setText(chooser.getSelectedFile().getAbsolutePath());
        }
    }

    private void runConversion() {
        String src = sourceField.getText().trim();
        String tgt = targetField.getText().trim();
        if (src.isEmpty() || tgt.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Укажите оба каталога.",
                    "Внимание", JOptionPane.WARNING_MESSAGE);
            return;
        }

        final Path sourcePath = Path.of(src);
        final Path targetPath = Path.of(tgt);
        final boolean checkFiles = !skipCheckBox.isSelected();
        final double fov = ((Number) fovSpinner.getValue()).doubleValue();
        final boolean flipY = flipYCheck.isSelected();
        final int threads = ((Number) threadsSpinner.getValue()).intValue();
        final int quality = ((Number) qualitySpinner.getValue()).intValue();

        convertButton.setEnabled(false);
        stopButton.setEnabled(true);
        logArea.setText("");
        progressBar.setValue(0);
        progressBar.setString("0%");

        // Если исходники и результат в одном каталоге — префикс, чтобы не затереть исходники.
        final boolean sameDir = sourcePath.toAbsolutePath().normalize()
                .equals(targetPath.toAbsolutePath().normalize());
        final String prefix = sameDir ? "pano_" : "";

        currentWorker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() {
                FisheyeConverter fc = new FisheyeConverter();
                try {
                    fc.setFov(fov);
                    fc.setFlipY(flipY);
                    fc.setQuality(quality);

                    publish(DirectoryConverter.ts() + " Настройки: FOV=" + fov
                            + "°, FlipY=" + flipY
                            + ", Threads=" + (threads > 0 ? threads : "auto")
                            + ", JPEG quality=" + quality);

                    activeConverter = new DirectoryConverter(
                            fc,
                            this::publish,
                            this::setProgress,
                            checkFiles,
                            prefix,
                            threads
                    );
                    activeConverter.convert(sourcePath, targetPath);
                } catch (Exception ex) {
                    publish("КРИТИЧЕСКАЯ ОШИБКА: " + ex.getMessage());
                } finally {
                    try { fc.close(); } catch (Exception ignored) {}
                }
                return null;
            }

            @Override
            protected void process(List<String> chunks) {
                for (String s : chunks) {
                    logArea.append(s + System.lineSeparator());
                }
                logArea.setCaretPosition(logArea.getDocument().getLength());
            }

            @Override
            protected void done() {
                convertButton.setEnabled(true);
                stopButton.setEnabled(false);
                activeConverter = null;

                if (isCancelled()) {
                    logArea.append("=== Процесс остановлен ===" + System.lineSeparator());
                    progressBar.setString("Остановлено");
                } else {
                    logArea.append("=== Обработка завершена ===" + System.lineSeparator());
                    progressBar.setValue(100);
                    progressBar.setString("100%");
                }
            }
        };

        currentWorker.addPropertyChangeListener(evt -> {
            if ("progress".equals(evt.getPropertyName())) {
                int progress = (Integer) evt.getNewValue();
                progressBar.setValue(progress);
                progressBar.setString(progress + "%");
            }
        });

        currentWorker.execute();
    }

    private void stopConversion() {
        if (activeConverter != null) {
            activeConverter.cancel();
        }
        if (currentWorker != null && !currentWorker.isDone()) {
            currentWorker.cancel(true);
            stopButton.setEnabled(false);
        }
    }

    @Override
    public void dispose() {
        if (activeConverter != null) activeConverter.cancel();
        if (currentWorker != null && !currentWorker.isDone()) currentWorker.cancel(true);
        super.dispose();
    }
}
