package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import java.awt.*;

/**
 * Диалог настроек VR-режима и адаптации глаз/линз самодельного шлема.
 * Все параметры сохраняются в {@link AppSettings} (Preferences) и переживают перезапуск.
 */
public class VrSettingsDialog extends JDialog {

    private final AppSettings settings = AppSettings.get();

    private JComboBox<String> deviceCombo;
    private JComboBox<String> screenCombo;
    private JTextField comPortField;
    private JSpinner baudSpinner;
    private JCheckBox invertYawCheck, invertPitchCheck, swapCheck;
    private JSpinner ipdSpinner, convSpinner, fovSpinner, stripSpinner, offXSpinner, offYSpinner;

    private static final String DEV_MPU = "MPU9250";
    private static final String DEV_DK2 = "OCULUS_DK2";

    public VrSettingsDialog(Window owner) {
        super(owner, "VR-режим и настройки глаз", ModalityType.APPLICATION_MODAL);
        initUI();
        setSize(700, 560);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private void initUI() {
        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(new EmptyBorder(12, 12, 12, 12));
        setContentPane(content);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        int y = 0;

        // ---- Устройство ----
        gbc.gridx = 0; gbc.gridy = y; gbc.weightx = 0;
        form.add(new JLabel("Устройство:"), gbc);
        deviceCombo = new JComboBox<>(new String[] {
                "Самодельный шлем (MPU9250)", "Oculus DK2" });
        deviceCombo.setSelectedIndex(DEV_DK2.equals(settings.vrDevice) ? 1 : 0);
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(deviceCombo, gbc);
        y++;

        // ---- Монитор ----
        gbc.gridx = 0; gbc.gridy = y; gbc.weightx = 0;
        form.add(new JLabel("Монитор (полный экран):"), gbc);
        GraphicsDevice[] screens = GraphicsEnvironment.getLocalGraphicsEnvironment()
                .getScreenDevices();
        String[] screenNames = new String[screens.length];
        for (int i = 0; i < screens.length; i++) {
            DisplayMode dm = screens[i].getDisplayMode();
            screenNames[i] = "Экран " + (i + 1) + ": " + dm.getWidth() + "×" + dm.getHeight();
        }
        screenCombo = new JComboBox<>(screenNames);
        if (screens.length > 0) {
            screenCombo.setSelectedIndex(Math.max(0, Math.min(settings.vrScreen, screens.length - 1)));
        }
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(screenCombo, gbc);
        y++;

        // ---- COM ----
        gbc.gridx = 0; gbc.gridy = y; gbc.weightx = 0;
        form.add(new JLabel("COM-порт (MPU9250):"), gbc);
        JPanel comPanel = new JPanel(new GridLayout(1, 2, 6, 0));
        comPortField = new JTextField(settings.vrComPort);
        comPortField.setToolTipText("Например: COM7");
        baudSpinner = new JSpinner(new SpinnerNumberModel(settings.vrBaud, 9600, 1000000, 115200));
        baudSpinner.setToolTipText("Скорость порта, обычно 115200");
        comPanel.add(comPortField);
        comPanel.add(baudSpinner);
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(comPanel, gbc);
        y++;

        // ---- Инверсия ----
        invertYawCheck = new JCheckBox("Инвертировать Yaw", settings.vrInvertYaw);
        invertPitchCheck = new JCheckBox("Инвертировать Pitch", settings.vrInvertPitch);
        JPanel invPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        invPanel.add(invertYawCheck);
        invPanel.add(invertPitchCheck);
        gbc.gridx = 0; gbc.gridy = y; gbc.gridwidth = 2; gbc.weightx = 1;
        form.add(invPanel, gbc);
        gbc.gridwidth = 1;
        y++;

        // ---- Разделитель ----
        gbc.gridx = 0; gbc.gridy = y; gbc.gridwidth = 2; gbc.weightx = 1;
        JLabel eyeTitle = new JLabel("Адаптация глаз и линз:");
        eyeTitle.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createEmptyBorder(4, 4, 0, 4), "Геометрия стерео"));
        form.add(eyeTitle, gbc);
        gbc.gridwidth = 1;
        y++;

        // ---- Стерео-параметры ----
        ipdSpinner = new JSpinner(new SpinnerNumberModel(settings.vrIpd, 0.0, 1.0, 0.005));
        convSpinner = new JSpinner(new SpinnerNumberModel(settings.vrConvergence, -30.0, 30.0, 0.125));
        fovSpinner = new JSpinner(new SpinnerNumberModel(settings.vrFov, 0.3, 2.6, 0.0125));
        stripSpinner = new JSpinner(new SpinnerNumberModel(settings.vrStrip, 0, 1000, 5));
        offXSpinner = new JSpinner(new SpinnerNumberModel(settings.vrEyeOffsetX, -50.0, 50.0, 0.5));
        offYSpinner = new JSpinner(new SpinnerNumberModel(settings.vrEyeOffsetY, -50.0, 50.0, 0.5));

        y = addSpinnerRow(form, gbc, y, "IPD:", ipdSpinner, "Конвергенция, °:", convSpinner);
        y = addSpinnerRow(form, gbc, y, "FOV, рад:", fovSpinner, "Центр. полоса, px:", stripSpinner);
        y = addSpinnerRow(form, gbc, y, "Смещение X, %:", offXSpinner, "Смещение Y, %:", offYSpinner);

        swapCheck = new JCheckBox("Поменять глаза местами (swap)", settings.vrSwapEyes);
        gbc.gridx = 0; gbc.gridy = y; gbc.gridwidth = 2; gbc.weightx = 1;
        form.add(swapCheck, gbc);
        gbc.gridwidth = 1;
        y++;

        JLabel hint = new JLabel("<html><div style='width:600px'>" +
                "IPD/конвергенция разводят глаза, FOV задаёт обзор, центральная полоса " +
                "компенсирует промежуток линз, смещение X/Y двигает картинку под линзы. " +
                "Параметры сохраняются в памяти и применяются при следующем входе в VR-режим.</div></html>");
        hint.setForeground(new Color(90, 90, 90));
        gbc.gridx = 0; gbc.gridy = y; gbc.gridwidth = 2; gbc.weightx = 1;
        form.add(hint, gbc);

        content.add(form, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton sketchBtn = new JButton("Скетч ESP + схема…");
        sketchBtn.setToolTipText("Код скетча для ESP8266/ESP32/Arduino UNO и схема подключения MPU9250");
        sketchBtn.addActionListener(e -> new SketchDialog(this).setVisible(true));
        JButton okBtn = new JButton("Сохранить");
        JButton cancelBtn = new JButton("Отмена");
        btns.add(sketchBtn);
        btns.add(okBtn);
        btns.add(cancelBtn);
        content.add(btns, BorderLayout.SOUTH);

        okBtn.addActionListener(e -> { saveSettings(); dispose(); });
        cancelBtn.addActionListener(e -> dispose());
        getRootPane().setDefaultButton(okBtn);
    }

    private int addSpinnerRow(JPanel form, GridBagConstraints gbc, int y,
                              String label1, JSpinner spin1,
                              String label2, JSpinner spin2) {
        gbc.gridx = 0; gbc.gridy = y; gbc.weightx = 0;
        form.add(new JLabel(label1), gbc);
        gbc.gridx = 1; gbc.weightx = 1;
        form.add(spin1, gbc);

        gbc.gridx = 2; gbc.weightx = 0;
        form.add(new JLabel(label2), gbc);
        gbc.gridx = 3; gbc.weightx = 1;
        form.add(spin2, gbc);
        return y + 1;
    }

    private void saveSettings() {
        settings.vrDevice = deviceCombo.getSelectedIndex() == 1 ? DEV_DK2 : DEV_MPU;
        settings.vrScreen = Math.max(0, screenCombo.getSelectedIndex());
        settings.vrComPort = comPortField.getText().trim();
        settings.vrBaud = ((Number) baudSpinner.getValue()).intValue();
        settings.vrInvertYaw = invertYawCheck.isSelected();
        settings.vrInvertPitch = invertPitchCheck.isSelected();
        settings.vrSwapEyes = swapCheck.isSelected();
        settings.vrIpd = ((Number) ipdSpinner.getValue()).doubleValue();
        settings.vrConvergence = ((Number) convSpinner.getValue()).doubleValue();
        settings.vrFov = ((Number) fovSpinner.getValue()).doubleValue();
        settings.vrStrip = ((Number) stripSpinner.getValue()).intValue();
        settings.vrEyeOffsetX = ((Number) offXSpinner.getValue()).doubleValue();
        settings.vrEyeOffsetY = ((Number) offYSpinner.getValue()).doubleValue();
        settings.save();
    }
}
