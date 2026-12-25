package ru.miacomsoft.parorama;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.util.stream.IntStream;

/**
 * Полноэкранный VR-просмотр панорамы (side-by-side стерео, Java2D).
 *
 *  - два глаза: левая и правая половины экрана, между ними чёрная полоса (strip);
 *  - off-axis сдвиг по конвергенции (conv), IPD, FOV, swap глаз;
 *  - смещение картинки по X/Y для адаптации линз (с запоминанием в AppSettings);
 *  - ориентация от {@link HeadTracker} (MPU9250 или Oculus DK2), плюс мышь/клавиши.
 *
 * Управление:
 *   Esc — выход, R — сброс мышиного смещения,
 *   перетаскивание мышью — дополнительный обзор.
 */
public class VrWindow extends JFrame {

    private static final int MAX_EYE_W = 800;
    private static final int MAX_EYE_W_DRAG = 400;

    private final AppSettings settings;
    private final HeadTracker tracker;
    private final int[] panoPixels;
    private final int panoW, panoH;

    private final Canvas canvas;

    // ---- Ориентация ----
    private volatile double relYaw = 0;
    private volatile double sensorPitch = 0;
    private double mouseYaw = 0, mousePitch = 0;
    private double totalYaw = 0, totalPitch = 0;

    // ---- Мышь ----
    private boolean dragging = false;
    private int downX, downY;
    private double downYaw, downPitch;

    // ---- Буферы ----
    private BufferedImage leftBuf, rightBuf;
    private int bufW, bufH;

    private Timer timer;
    private volatile boolean running = false;
    private GraphicsDevice fullscreenDevice;
    private String hudText = "";

    public VrWindow(BufferedImage pano, HeadTracker tracker, AppSettings settings) {
        super("Panorama VR");
        this.settings = settings;
        this.tracker = tracker;

        BufferedImage rgb = new BufferedImage(pano.getWidth(), pano.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.drawImage(pano, 0, 0, null);
        g.dispose();
        this.panoW = rgb.getWidth();
        this.panoH = rgb.getHeight();
        this.panoPixels = rgb.getRGB(0, 0, panoW, panoH, null, 0, panoW);

        setUndecorated(true);
        setResizable(false);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);

        canvas = new Canvas();
        canvas.setBackground(Color.BLACK);
        canvas.setFocusable(true);
        setContentPane(canvas);

        canvas.addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { onPress(e); }
            @Override public void mouseReleased(MouseEvent e) { dragging = false; }
        });
        canvas.addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) { onDrag(e); }
        });
        canvas.addMouseWheelListener(new MouseAdapter() {
            @Override public void mouseWheelMoved(MouseWheelEvent e) { /* FOV в настройках */ }
        });
        canvas.addKeyListener(new KeyAdapter() {
            @Override public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                    closeVr();
                } else if (e.getKeyCode() == KeyEvent.VK_R) {
                    mouseYaw = 0;
                    mousePitch = 0;
                }
            }
        });
    }

    // =====================================================================
    // Открытие / закрытие
    // =====================================================================

    public void open() {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        GraphicsDevice[] screens = ge.getScreenDevices();
        int idx = Math.max(0, Math.min(settings.vrScreen, screens.length - 1));
        GraphicsDevice gd = screens[idx];
        fullscreenDevice = gd;

        setSize(gd.getDisplayMode().getWidth(), gd.getDisplayMode().getHeight());
        setVisible(true);
        if (gd.isFullScreenSupported()) {
            try { gd.setFullScreenWindow(this); } catch (Throwable ignored) {}
        }
        canvas.requestFocusInWindow();

        if (tracker != null) tracker.start();

        running = true;
        timer = new Timer(16, e -> {
            pollTracker();
            canvas.repaint();
        });
        timer.start();
    }

    private void closeVr() {
        dispose();
    }

    @Override
    public void dispose() {
        running = false;
        if (timer != null) timer.stop();
        if (tracker != null) tracker.stop();
        try {
            if (fullscreenDevice != null) fullscreenDevice.setFullScreenWindow(null);
        } catch (Throwable ignored) {}
        super.dispose();
    }

    private void pollTracker() {
        if (tracker == null) return;
        double[] a = tracker.getViewAngles();
        if (a != null) {
            relYaw = a[0];
            sensorPitch = a[1];
        }
    }

    // =====================================================================
    // Мышь
    // =====================================================================

    private void onPress(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e)) {
            dragging = true;
            downX = e.getX();
            downY = e.getY();
            downYaw = mouseYaw;
            downPitch = mousePitch;
            canvas.requestFocusInWindow();
        }
    }

    private void onDrag(MouseEvent e) {
        if (!dragging) return;
        int w = canvas.getWidth();
        if (w <= 0) return;
        double fovDeg = Math.toDegrees(settings.vrFov);
        double sens = fovDeg / canvas.getHeight();
        double dx = e.getX() - downX;
        double dy = e.getY() - downY;
        mouseYaw = downYaw - dx * sens;
        mousePitch = clamp(downPitch + dy * sens, -85, 85);
    }

    // =====================================================================
    // Отрисовка
    // =====================================================================

    private class Canvas extends JPanel {
        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0;
            int W = getWidth(), H = getHeight();
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, W, H);
            if (W <= 0 || H <= 0 || panoPixels == null) return;

            totalYaw = relYaw + mouseYaw;
            totalPitch = clamp(sensorPitch + mousePitch, -85, 85);

            int strip = Math.max(0, Math.min(settings.vrStrip, W / 2));
            int eyeW = (W - strip) / 2;
            int eyeH = H;
            if (eyeW <= 0) return;

            int maxW = dragging ? MAX_EYE_W_DRAG : MAX_EYE_W;
            int bw = Math.min(eyeW, maxW);
            int bh = Math.max(1, (int) Math.round((double) bw * eyeH / eyeW));

            if (leftBuf == null || bufW != bw || bufH != bh) {
                leftBuf = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_RGB);
                rightBuf = new BufferedImage(bw, bh, BufferedImage.TYPE_INT_RGB);
                bufW = bw;
                bufH = bh;
            }

            double tanConv = Math.tan(Math.toRadians(settings.vrConvergence));
            double ipdTan = settings.vrIpd * 0.1;
            double signL = settings.vrSwapEyes ? 1.0 : -1.0;
            double signR = -signL;

            renderEye(leftBuf, totalYaw, totalPitch, signL * (tanConv + ipdTan));
            renderEye(rightBuf, totalYaw, totalPitch, signR * (tanConv + ipdTan));

            int offX = (int) Math.round(settings.vrEyeOffsetX * eyeW / 100.0);
            int offY = (int) Math.round(settings.vrEyeOffsetY * eyeH / 100.0);

            Graphics2D gl = (Graphics2D) g.create();
            gl.clipRect(0, 0, eyeW, eyeH);
            gl.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            gl.drawImage(leftBuf, offX, offY, eyeW, eyeH, null);
            gl.dispose();

            Graphics2D gr = (Graphics2D) g.create();
            gr.clipRect(eyeW + strip, 0, eyeW, eyeH);
            gr.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            gr.drawImage(rightBuf, eyeW + strip + offX, offY, eyeW, eyeH, null);
            gr.dispose();

            drawHud(g, W, H);
        }
    }

    private void renderEye(BufferedImage buf, double yawDeg, double pitchDeg, double shiftTan) {
        final int bw = buf.getWidth(), bh = buf.getHeight();
        final int[] out = new int[bw * bh];

        final double tanHalfV = Math.tan(settings.vrFov / 2.0);
        final double aspect = (double) bw / bh;
        final double tanHalfH = tanHalfV * aspect;

        final double yawRad = Math.toRadians(yawDeg);
        final double pitchRad = Math.toRadians(pitchDeg);
        final double cosY = Math.cos(yawRad), sinY = Math.sin(yawRad);
        final double cosP = Math.cos(pitchRad), sinP = Math.sin(pitchRad);

        final int pw = panoW, ph = panoH;
        final int[] src = panoPixels;
        final double halfWf = bw / 2.0, halfHf = bh / 2.0;
        final double twoPi = Math.PI * 2.0, halfPi = Math.PI / 2.0;

        IntStream.range(0, bh).parallel().forEach(sy -> {
            double v = (halfHf - sy) / halfHf;
            double dy = v * tanHalfV;
            int rowOffset = sy * bw;

            for (int sx = 0; sx < bw; sx++) {
                double u = (sx - halfWf) / halfWf;
                double dx = u * tanHalfH - shiftTan;
                double dz = 1.0;

                double invLen = 1.0 / Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx *= invLen;
                double ndy = dy * invLen;
                double ndz = dz * invLen;

                double py = ndy * cosP + ndz * sinP;
                double pz = -ndy * sinP + ndz * cosP;

                double wx = dx * cosY + pz * sinY;
                double wy = py;
                double wz = -dx * sinY + pz * cosY;

                double worldYaw = Math.atan2(wx, wz);
                double worldPitch = Math.asin(clamp(wy, -1.0, 1.0));

                double uImg = (worldYaw + Math.PI) / twoPi;
                double vImg = (halfPi - worldPitch) / Math.PI;

                int ix = (int) (uImg * pw);
                int iy = (int) (vImg * ph);
                if (ix < 0) ix = 0; else if (ix >= pw) ix = pw - 1;
                if (iy < 0) iy = 0; else if (iy >= ph) iy = ph - 1;

                out[rowOffset + sx] = src[iy * pw + ix];
            }
        });

        buf.setRGB(0, 0, bw, bh, out, 0, bw);
    }

    private void drawHud(Graphics2D g, int W, int H) {
        g.setFont(g.getFont().deriveFont(12f));
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRect(6, 6, 330, 54);
        g.setColor(new Color(160, 240, 170));
        String line1 = (tracker != null ? tracker.getName() : "без трекера")
                + (tracker != null && tracker.isActive() ? "  [OK]" : "  [нет данных]");
        String line2 = String.format("yaw %.1f°  pitch %.1f°   Esc — выход   R — сброс",
                totalYaw, totalPitch);
        g.drawString(line1, 12, 24);
        g.drawString(line2, 12, 44);
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
