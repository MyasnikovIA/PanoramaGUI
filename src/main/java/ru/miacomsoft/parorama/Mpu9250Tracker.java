package ru.miacomsoft.parorama;

import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortDataListener;
import com.fazecast.jSerialComm.SerialPortEvent;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Трекер самодельного шлема: читает MPU9250/MPU6050 через COM-порт ESP8266.
 *
 * Протокол (ASCII, построчный, как в VrDisplayMPU9250):
 *   ESP -> PC:  {"pitch":12.34,"roll":-5.6,"yaw":89.0}
 * Яaw берётся относительным от первого сэмпла (как в panorama_vr.html),
 * pitch — абсолютный. Инверсия осей — из настроек.
 */
public class Mpu9250Tracker implements HeadTracker {

    private final String portName;
    private final int baud;
    private final AppSettings settings;

    private SerialPort port;
    private volatile boolean running = false;
    private volatile boolean broken = false;
    private Thread thread;

    private static volatile boolean nativePrepared = false;

    private final ByteArrayOutputStream lineBuf = new ByteArrayOutputStream(256);

    private volatile boolean initialized = false;
    private volatile double initialYaw = 0;
    private volatile double viewYaw = 0;
    private volatile double viewPitch = 0;

    public Mpu9250Tracker(AppSettings settings) {
        this.settings = settings;
        this.portName = settings.vrComPort;
        this.baud = settings.vrBaud;
    }

    // ==================== Lifecycle ====================

    @Override
    public void start() {
        if (running) return;
        prepareNativeLibrary();
        running = true;
        broken = false;
        initialized = false;
        thread = new Thread(this::runLoop, "Mpu9250Tracker");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void stop() {
        running = false;
        closePort();
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) {}
        }
    }

    @Override
    public boolean isActive() { return running && !broken; }

    @Override
    public String getName() { return "MPU9250 (" + portName + ")"; }

    @Override
    public double[] getViewAngles() {
        if (!initialized) return null;
        return new double[] { viewYaw, viewPitch };
    }

    // ==================== Порт ====================

    private void runLoop() {
        while (running) {
            try {
                if (!openPort()) {
                    sleepMs(500);
                    continue;
                }
                while (running && port != null && port.isOpen()) {
                    sleepMs(100);
                }
                if (running) {
                    closePort();
                    sleepMs(500);
                }
            } catch (LinkageError e) {
                // Нативный код jSerialComm не загрузился (нет DLL / нет доступа).
                // Повторять бессмысленно — останавливаемся, VR работает с мышью.
                broken = true;
                running = false;
                return;
            } catch (Throwable t) {
                closePort();
                sleepMs(500);
            }
        }
    }

    /**
     * jSerialComm при первом обращении распаковывает свою нативную DLL в
     * %TEMP%\\jSerialComm или ~/.jSerialComm. На некоторых машинах эти пути
     * недоступны для записи (антивирус/ACL), что даёт
     * "jSerialComm.dll (Отказано в доступе)".
     *
     * Обходим это: сами извлекаем DLL из jar в заведомо писаемый каталог
     * (рядом с приложением / в домашний / во временный) и указываем её через
     * системное свойство jSerialComm.library.path ДО инициализации SerialPort.
     */
    private static synchronized void prepareNativeLibrary() {
        if (nativePrepared) return;
        nativePrepared = true;
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            if (!os.contains("win")) return; // на Linux/macOS jSerialComm работает сам

            String arch = System.getProperty("os.arch", "").toLowerCase();
            String archDir = arch.contains("64") ? "x86_64" : "x86";
            String res = "/Windows/" + archDir + "/jSerialComm.dll";

            String[] bases = {
                    System.getProperty("user.dir"),
                    System.getProperty("user.home"),
                    System.getProperty("java.io.tmpdir")
            };
            for (String base : bases) {
                if (base == null || base.isEmpty()) continue;
                try {
                    File dir = new File(new File(base, ".jserialcomm-native"),
                            "run" + Long.toHexString(System.nanoTime()));
                    if (!dir.mkdirs()) continue;

                    try (InputStream in = Mpu9250Tracker.class.getResourceAsStream(res)) {
                        if (in == null) return;
                        File dll = new File(dir, "jSerialComm.dll");
                        try (FileOutputStream out = new FileOutputStream(dll)) {
                            byte[] buf = new byte[8192];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        }
                    }
                    System.setProperty("jSerialComm.library.path", dir.getAbsolutePath());
                    return;
                } catch (Throwable ignored) {
                    // пробуем следующий каталог
                }
            }
        } catch (Throwable ignored) {}
    }

    private boolean openPort() {
        try {
            SerialPort p = SerialPort.getCommPort(portName);
            p.setBaudRate(baud);
            p.setNumDataBits(8);
            p.setNumStopBits(SerialPort.ONE_STOP_BIT);
            p.setParity(SerialPort.NO_PARITY);
            p.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);

            if (!p.openPort()) return false;

            synchronized (lineBuf) { lineBuf.reset(); }

            p.addDataListener(new SerialPortDataListener() {
                @Override
                public int getListeningEvents() {
                    return SerialPort.LISTENING_EVENT_DATA_RECEIVED;
                }

                @Override
                public void serialEvent(SerialPortEvent event) {
                    byte[] data = event.getReceivedData();
                    if (data == null || data.length == 0) return;
                    synchronized (lineBuf) {
                        lineBuf.write(data, 0, data.length);
                        drainLinesLocked();
                    }
                }
            });

            port = p;
            return true;
        } catch (Throwable t) {
            closePort();
            return false;
        }
    }

    private void closePort() {
        SerialPort p = port;
        port = null;
        if (p != null) {
            try { p.removeDataListener(); } catch (Throwable ignored) {}
            try { p.closePort(); } catch (Throwable ignored) {}
        }
    }

    // ==================== Разбор строк ====================

    /** Вызывается только под synchronized(lineBuf). */
    private void drainLinesLocked() {
        byte[] arr = lineBuf.toByteArray();
        int start = 0;
        for (int i = 0; i < arr.length; i++) {
            if (arr[i] == '\n') {
                int end = i;
                if (end > start && arr[end - 1] == '\r') end--;
                if (end > start) {
                    handleLine(new String(arr, start, end - start, StandardCharsets.UTF_8));
                }
                start = i + 1;
            }
        }
        lineBuf.reset();
        if (start < arr.length) {
            lineBuf.write(arr, start, arr.length - start);
        }
    }

    private void handleLine(String line) {
        String s = line.trim();
        if (!s.startsWith("{")) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject(s);
            if (!o.has("pitch") || !o.has("roll") || !o.has("yaw")) return;

            double p = o.optDouble("pitch", 0.0);
            double y = o.optDouble("yaw", 0.0);

            if (!initialized) {
                initialYaw = y;
                initialized = true;
            }
            double relYaw = angleDiff(y, initialYaw);

            // Система координат датчика -> система PanoramaViewer.
            // База: yaw инвертирован (как в panorama_vr.html), pitch инвертирован.
            viewYaw   = settings.vrInvertYaw   ?  relYaw : -relYaw;
            viewPitch = settings.vrInvertPitch ?  p      : -p;
        } catch (Throwable ignored) {
            // ESP может печатать не-JSON — молча пропускаем
        }
    }

    private static double angleDiff(double a, double b) {
        double d = a - b;
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        return d;
    }

    private static void sleepMs(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
