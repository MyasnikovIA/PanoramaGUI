package ru.miacomsoft.parorama;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.concurrent.ExecutionException;
import java.util.stream.IntStream;

/**
 * Панель предпросмотра изображения в двух режимах:
 *  - плоский (масштабирование с сохранением пропорций);
 *  - панорама (эквирект-проекция 360°, drag — осмотр, колесо — зум).
 *
 * Переключение режима — чекбокс «Панорама».
 *
 *  - асинхронная загрузка в фоне (SwingWorker);
 *  - при ошибке/отсутствии файла показывает текстовое сообщение;
 *  - повторный вызов setImage(...) отменяет предыдущую загрузку.
 */
public class ImagePreviewPanel extends JPanel {

    private BufferedImage image;
    private File currentFile;
    private final JLabel infoLabel;
    private final JCheckBox panoCheck;
    private final JPanel bottomBar;

    // ---- Режим панорамы ----
    private boolean panoramaMode = false;
    private double panoYaw = 0;
    private double panoPitch = 0;
    private double panoHfov = 100;
    private static final double MIN_HFOV = 30;
    private static final double MAX_HFOV = 120;

    private int panoW, panoH;
    private int[] panoPixels;               // кэш пикселей (TYPE_INT_RGB)

    private BufferedImage panoBuf;
    private int panoBufW, panoBufH;
    private static final int MAX_PANO_W = 800;       // качество
    private static final int MAX_PANO_W_DRAG = 400;  // при перетаскивании

    private boolean dragging = false;
    private int downX, downY;
    private double downYaw, downPitch;

    private SwingWorker<BufferedImage, Void> worker;

    public ImagePreviewPanel() {
        setLayout(new BorderLayout());
        setBackground(new Color(30, 30, 30));
        setOpaque(true);

        // Чекбокс переключения режима
        panoCheck = new JCheckBox("Панорама");
        panoCheck.setOpaque(false);
        panoCheck.setForeground(new Color(200, 200, 200));
        panoCheck.setToolTipText("Переключить плоский просмотр / просмотр панорамы");
        panoCheck.addActionListener(e -> {
            panoramaMode = panoCheck.isSelected();
            panoBuf = null;
            repaint();
        });

        infoLabel = new JLabel("Предпросмотр", SwingConstants.CENTER);
        infoLabel.setForeground(new Color(180, 180, 180));
        infoLabel.setBorder(BorderFactory.createEmptyBorder(2, 6, 4, 6));
        infoLabel.setFont(infoLabel.getFont().deriveFont(11f));

        bottomBar = new JPanel(new BorderLayout(4, 0));
        bottomBar.setOpaque(false);
        bottomBar.add(panoCheck, BorderLayout.WEST);
        bottomBar.add(infoLabel, BorderLayout.CENTER);
        add(bottomBar, BorderLayout.SOUTH);

        // Мышь (работает только в режиме панорамы)
        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { handlePress(e); }
            @Override public void mouseReleased(MouseEvent e) { handleRelease(e); }
            @Override public void mouseDragged(MouseEvent e) { handleDrag(e); }
            @Override public void mouseWheelMoved(MouseWheelEvent e) { handleWheel(e); }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        addMouseWheelListener(ma);
    }

    /**
     * Устанавливает изображение для превью. Если файл == null — очищает панель.
     * Загрузка происходит в фоне.
     */
    public void setImage(File file) {
        if (worker != null && !worker.isDone()) {
            worker.cancel(true);
            worker = null;
        }

        if (file == null || !file.exists() || !file.isFile()) {
            image = null;
            panoPixels = null;
            panoBuf = null;
            currentFile = null;
            infoLabel.setText(file == null ? "Предпросмотр" : "Файл не найден: " + file.getName());
            repaint();
            return;
        }

        currentFile = file;
        image = null;
        panoPixels = null;
        panoBuf = null;
        infoLabel.setText("Загрузка: " + file.getName());
        repaint();

        final File fileForWorker = file;
        worker = new SwingWorker<BufferedImage, Void>() {
            @Override
            protected BufferedImage doInBackground() throws Exception {
                return ImageIO.read(fileForWorker);
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                try {
                    BufferedImage img = get();
                    if (img == null) {
                        image = null;
                        panoPixels = null;
                        infoLabel.setText("Не удалось прочитать: " + fileForWorker.getName());
                    } else {
                        image = img;
                        panoPixels = null;
                        panoBuf = null;
                        infoLabel.setText(String.format("%s  (%d×%d)",
                                fileForWorker.getName(), img.getWidth(), img.getHeight()));
                    }
                } catch (InterruptedException ignored) {
                    return;
                } catch (ExecutionException ex) {
                    image = null;
                    panoPixels = null;
                    infoLabel.setText("Ошибка: " + ex.getCause().getMessage());
                }
                repaint();
            }
        };
        worker.execute();
    }

    /**
     * Устанавливает уже готовое изображение (например, результат склейки).
     */
    public void setImage(BufferedImage img) {
        if (worker != null && !worker.isDone()) {
            worker.cancel(true);
            worker = null;
        }
        worker = null;
        image = img;
        panoPixels = null;
        panoBuf = null;
        currentFile = null;
        infoLabel.setText(img == null ? "Предпросмотр"
                : String.format("Результат (%d×%d)", img.getWidth(), img.getHeight()));
        repaint();
    }

    /** Очистить предпросмотр. */
    public void clearImage() {
        setImage((BufferedImage) null);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        if (image == null) return;

        int w = getWidth();
        int h = getHeight() - bottomBar.getHeight();
        if (w <= 0 || h <= 0) return;

        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING,
                RenderingHints.VALUE_RENDER_QUALITY);

        if (panoramaMode) {
            paintPanorama(g, w, h);
        } else {
            paintFlat(g, w, h);
        }
    }

    private void paintFlat(Graphics2D g, int w, int h) {
        double sx = (double) w / image.getWidth();
        double sy = (double) h / image.getHeight();
        double scale = Math.min(sx, sy);
        int dw = (int) Math.round(image.getWidth() * scale);
        int dh = (int) Math.round(image.getHeight() * scale);
        int x = (w - dw) / 2;
        int y = (h - dh) / 2;
        g.drawImage(image, x, y, dw, dh, null);
    }

    private void paintPanorama(Graphics2D g, int w, int h) {
        ensurePanoPixels();
        if (panoPixels == null) return;

        int maxW = dragging ? MAX_PANO_W_DRAG : MAX_PANO_W;
        int targetW = Math.min(w, maxW);
        int targetH = Math.max(1, (int) Math.round((double) targetW * h / w));

        if (panoBuf == null || panoBufW != targetW || panoBufH != targetH) {
            panoBuf = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
            panoBufW = targetW;
            panoBufH = targetH;
        }

        renderPano(panoBuf);
        g.drawImage(panoBuf, 0, 0, w, h, null);
    }

    private void ensurePanoPixels() {
        if (panoPixels != null || image == null) return;
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.drawImage(image, 0, 0, null);
        g.dispose();
        panoW = rgb.getWidth();
        panoH = rgb.getHeight();
        panoPixels = rgb.getRGB(0, 0, panoW, panoH, null, 0, panoW);
    }

    /**
     * Рендер эквирект-панорамы в буфер (тот же порядок поворотов, что и PanoramaViewer).
     */
    private void renderPano(BufferedImage buf) {
        final int bw = buf.getWidth(), bh = buf.getHeight();
        final int[] out = new int[bw * bh];

        final double hfovRad = Math.toRadians(panoHfov);
        final double yawRad = Math.toRadians(panoYaw);
        final double pitchRad = Math.toRadians(panoPitch);

        final double aspect = (double) bh / bw;
        final double tanHalfHfov = Math.tan(hfovRad / 2.0);
        final double cosY = Math.cos(yawRad), sinY = Math.sin(yawRad);
        final double cosP = Math.cos(pitchRad), sinP = Math.sin(pitchRad);

        final int pw = panoW, ph = panoH;
        final int[] src = panoPixels;
        final double halfWf = bw / 2.0, halfHf = bh / 2.0;
        final double twoPi = Math.PI * 2.0, halfPi = Math.PI / 2.0;

        IntStream.range(0, bh).parallel().forEach(sy -> {
            double v = (halfHf - sy) / halfHf;
            double dy = v * tanHalfHfov * aspect;
            int rowOffset = sy * bw;

            for (int sx = 0; sx < bw; sx++) {
                double u = (sx - halfWf) / halfWf;
                double dx = u * tanHalfHfov;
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
                double worldPitch = Math.asin(clamp(wy, -1, 1));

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

    // =====================================================================
    // Взаимодействие мышью (режим панорамы)
    // =====================================================================

    private void handlePress(MouseEvent e) {
        if (!panoramaMode || image == null) return;
        if (SwingUtilities.isLeftMouseButton(e)) {
            dragging = true;
            downX = e.getX();
            downY = e.getY();
            downYaw = panoYaw;
            downPitch = panoPitch;
        }
    }

    private void handleRelease(MouseEvent e) {
        if (dragging) {
            dragging = false;
            repaint();
        }
    }

    private void handleDrag(MouseEvent e) {
        if (!dragging || !panoramaMode) return;
        int w = getWidth();
        if (w <= 0) return;
        double dxPx = e.getX() - downX;
        double dyPx = e.getY() - downY;
        panoYaw = downYaw - dxPx * panoHfov / w;
        panoPitch = clamp(downPitch + dyPx * panoHfov / w, -90, 90);
        repaint();
    }

    private void handleWheel(MouseWheelEvent e) {
        if (!panoramaMode || image == null) return;
        double delta = e.getWheelRotation() * 5.0;
        double newHfov = clamp(panoHfov + delta, MIN_HFOV, MAX_HFOV);
        if (Math.abs(newHfov - panoHfov) > 0.01) {
            panoHfov = newHfov;
            repaint();
        }
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
