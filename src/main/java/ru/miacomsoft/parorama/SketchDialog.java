package ru.miacomsoft.parorama;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Окно со скетчем прошивки датчика положения головы (ESP8266 / ESP32 /
 * Arduino UNO) и схемой подключения. Скетч можно скопировать в буфер обмена.
 */
public class SketchDialog extends JDialog {

    private final JTextArea codeArea;
    private final JLabel boardNote;
    private final JComboBox<String> boardCombo;
    private final String sketchCode;

    private static final String WIRING_SCHEME =
            "Схема подключения MPU9250 / MPU6050 (модуль GY-521)\n" +
            "=====================================================\n\n" +
            "   MPU-модуль          Плата\n" +
            "   ----------          -----\n" +
            "   VCC    -------------> 3.3V\n" +
            "   GND    -------------> GND\n" +
            "   SDA    -------------> SDA (см. ниже)\n" +
            "   SCL    -------------> SCL (см. ниже)\n" +
            "   AD0    -------------> GND  (I2C-адрес 0x68)\n" +
            "   INT    -------------> не подключается\n\n" +
            "Пины SDA/SCL по платам:\n" +
            "   ESP8266 (NodeMCU / Wemos D1 mini):  SDA = D2 (GPIO4),  SCL = D1 (GPIO5)\n" +
            "   ESP32:                              SDA = GPIO21,      SCL = GPIO22\n" +
            "   Arduino UNO / Nano:                 SDA = A4,          SCL = A5\n\n" +
            "Примечания:\n" +
            "   * Питание MPU — 3.3 В (не 5 В!).\n" +
            "   * Для MPU9250 замените в скетче Adafruit_MPU6050 -> Adafruit_MPU9250\n" +
            "     и Adafruit_MPU6050 mpu -> Adafruit_MPU9250 mpu.\n" +
            "   * Установите библиотеки Arduino IDE:\n" +
            "       - Adafruit MPU6050 (или Adafruit MPU9250)\n" +
            "       - Adafruit Unified Sensor\n" +
            "     (Wire входит в стандартный набор).\n" +
            "   * Скорость порта 115200 бод. Плату и COM-порт выбирают в Arduino IDE.\n" +
            "   * Желателен конденсатор 0.1 мкФ между VCC и GND модуля.\n\n" +
            "Протокол (ASCII, построчный, 115200 бод):\n" +
            "   ESP -> ПК :  {\"pitch\":12.34,\"roll\":-5.6,\"yaw\":89.0}\n" +
            "   ПК -> ESP :  {\"type\":\"resetYaw\"} / {\"type\":\"recalibrate\"}\n";

    public SketchDialog(Window owner) {
        super(owner, "Скетч ESP8266 / ESP32 / Arduino UNO и схема подключения",
                ModalityType.APPLICATION_MODAL);
        this.sketchCode = loadSketch();

        setLayout(new BorderLayout(8, 8));
        ((JComponent) getContentPane()).setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel top = new JPanel(new BorderLayout(8, 4));
        JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        topRow.add(new JLabel("Плата:"));
        boardCombo = new JComboBox<>(new String[] {
                "ESP8266 (NodeMCU / Wemos D1 mini)",
                "ESP32",
                "Arduino UNO / Nano"
        });
        topRow.add(boardCombo);
        JButton copyBtn = new JButton("Скопировать скетч");
        copyBtn.addActionListener(e -> copySketch());
        topRow.add(copyBtn);
        top.add(topRow, BorderLayout.NORTH);

        boardNote = new JLabel();
        boardNote.setForeground(new Color(60, 60, 60));
        top.add(boardNote, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();

        codeArea = new JTextArea(sketchCode);
        codeArea.setEditable(false);
        codeArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        codeArea.setLineWrap(false);
        codeArea.setCaretPosition(0);
        tabs.addTab("Скетч (Arduino IDE)", new JScrollPane(codeArea,
                JScrollPane.VERTICAL_SCROLLBAR_ALWAYS,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED));

        JTextArea wiringArea = new JTextArea(WIRING_SCHEME);
        wiringArea.setEditable(false);
        wiringArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
        wiringArea.setLineWrap(false);
        wiringArea.setCaretPosition(0);
        tabs.addTab("Схема подключения", new JScrollPane(wiringArea,
                JScrollPane.VERTICAL_SCROLLBAR_ALWAYS,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED));

        add(tabs, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton closeBtn = new JButton("Закрыть");
        closeBtn.addActionListener(e -> dispose());
        bottom.add(closeBtn);
        add(bottom, BorderLayout.SOUTH);

        boardCombo.addActionListener(e -> updateBoardNote());
        updateBoardNote();

        setSize(900, 720);
        setLocationRelativeTo(owner);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
    }

    private void updateBoardNote() {
        int idx = boardCombo.getSelectedIndex();
        String pins;
        if (idx == 0) pins = "SDA = D2 (GPIO4), SCL = D1 (GPIO5)";
        else if (idx == 1) pins = "SDA = GPIO21, SCL = GPIO22";
        else pins = "SDA = A4, SCL = A5";

        boardNote.setText("<html>Скетч одинаков для всех плат. Для выбранной платы: " + pins
                + ". Установите библиотеки Adafruit MPU6050 (или Adafruit MPU9250) и "
                + "Adafruit Unified Sensor. Скорость порта 115200.</html>");
    }

    private void copySketch() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(sketchCode), null);
            JOptionPane.showMessageDialog(this, "Скетч скопирован в буфер обмена.",
                    "Копирование", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Не удалось скопировать:\n" + ex.getMessage(),
                    "Ошибка", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String loadSketch() {
        try (InputStream in = SketchDialog.class.getResourceAsStream("/MPU9250_Serial.ino")) {
            if (in != null) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
        // Фолбэк: если ресурсы не попали в classpath, читаем из исходников
        try {
            java.nio.file.Path p = java.nio.file.Path.of(
                    "src", "main", "resources", "MPU9250_Serial.ino");
            if (java.nio.file.Files.exists(p)) {
                return java.nio.file.Files.readString(p, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
        return "// Не удалось загрузить ресурс MPU9250_Serial.ino";
    }
}
