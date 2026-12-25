package ru.miacomsoft.parorama;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Компонент отображения 360° эквирект-панорамы.
 *
 * Функционально повторяет Pannellum-вьюер из edit.html:
 *  - отображение эквирект-изображения с камерой (yaw, pitch, hfov)
 *  - панорамирование мышью (drag)
 *  - масштабирование колесом мыши
 *  - отрисовка HotSpot-меток (красные круги с текстом)
 *  - hit-test HotSpot-меток
 *  - событие двойного клика → координаты (pitch, yaw)
 *  - событие правого клика по сцене / по HotSpot
 *  - обратная проекция экран → (pitch, yaw)
 *  - прямая проекция (pitch, yaw) → экран
 */
public class PanoramaViewer extends JComponent {

    // ---- Панорама ----
    private BufferedImage pano;      // исходное изображение (RGB)
    private int[] panoPixels;        // кэш пикселей
    private int panoW, panoH;

    // ---- Камера (в градусах) ----
    private double yaw = 0;
    private double pitch = 0;
    private double hfov = 100;
    private double minHfov = 30;
    private double maxHfov = 120;

    // ---- Буфер рендера ----
    private BufferedImage renderBuf;
    private int renderW, renderH;
    private static final int MAX_RENDER_W = 800;      // качество
    private static final int MAX_RENDER_W_DRAG = 400; // при перетаскивании

    // ---- Взаимодействие ----
    private boolean dragging = false;
    private int downX, downY;
    private double downYaw, downPitch;

    // ---- HotSpot-ы ----
    private List<HotSpot> hotspots = new ArrayList<>();

    // ---- Слушатель ----
    public interface Listener {
        void onDoubleClick(double pitch, double yaw, int screenX, int screenY);
        void onHotSpotClick(HotSpot hs);
        void onHotSpotContextMenu(HotSpot hs, double pitch, double yaw, int screenX, int screenY);
        void onSceneContextMenu(double pitch, double yaw, int screenX, int screenY);
        void onViewChanged();
    }
    private Listener listener;

    public PanoramaViewer() {
        setFocusable(true);
        setPreferredSize(new Dimension(1024, 640));
        setBackground(Color.BLACK);

        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { handleMousePressed(e); }
            @Override public void mouseReleased(MouseEvent e) { handleMouseReleased(e); }
            @Override public void mouseDragged(MouseEvent e) { handleMouseDragged(e); }
            @Override public void mouseClicked(MouseEvent e) { handleMouseClicked(e); }
            @Override public void mouseWheelMoved(MouseWheelEvent e) { handleMouseWheel(e); }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        addMouseWheelListener(ma);
    }

    public void setListener(Listener l) { this.listener = l; }

    // =====================================================================
    // Загрузка панорамы
    // =====================================================================

    public void loadPanorama(File file) throws IOException {
        BufferedImage img = ImageIO.read(file);
        if (img == null) throw new IOException("Не удалось прочитать изображение: " + file);
        loadPanorama(img);
    }

    public void loadPanoramaFromUrl(String url) throws IOException {
        BufferedImage img = ImageIO.read(new URL(url));
        if (img == null) throw new IOException("Не удалось загрузить: " + url);
        loadPanorama(img);
    }

    public void loadPanorama(BufferedImage img) {
        // Приводим к TYPE_INT_RGB для быстрого доступа к пикселям
        BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();

        pano = rgb;
        panoW = rgb.getWidth();
        panoH = rgb.getHeight();
        panoPixels = rgb.getRGB(0, 0, panoW, panoH, null, 0, panoW);
        renderBuf = null;
        repaint();
    }

    public boolean hasPanorama() { return pano != null; }

    /** Текущее изображение панорамы (для VR-режима). */
    public BufferedImage getPanoramaImage() { return pano; }

    // =====================================================================
    // Камера
    // =====================================================================

    public double getYaw() { return yaw; }
    public double getPitch() { return pitch; }
    public double getHfov() { return hfov; }

    public void setView(double yaw, double pitch, double hfov) {
        this.yaw = yaw;
        this.pitch = clamp(pitch, -90, 90);
        this.hfov = clamp(hfov, minHfov, maxHfov);
        if (listener != null) listener.onViewChanged();
        repaint();
    }

    public void setYaw(double yaw) { setView(yaw, pitch, hfov); }
    public void setPitch(double pitch) { setView(yaw, pitch, hfov); }
    public void setHfov(double hfov) { setView(yaw, pitch, hfov); }

    // =====================================================================
    // HotSpot-ы
    // =====================================================================

    public void setHotspots(List<HotSpot> list) {
        this.hotspots = list == null ? new ArrayList<>() : new ArrayList<>(list);
        repaint();
    }

    public List<HotSpot> getHotspots() { return hotspots; }

    public void repaintView() { repaint(); }

    // =====================================================================
    // Отрисовка
    // =====================================================================

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);

        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (pano == null) {
            g.setColor(Color.BLACK);
            g.fillRect(0, 0, w, h);
            g.setColor(Color.GRAY);
            g.setFont(g.getFont().deriveFont(14f));
            g.drawString("Панорама не загружена. Откройте изображение через меню Файл.", 20, 30);
            return;
        }

        // Размер буфера рендера
        int maxW = dragging ? MAX_RENDER_W_DRAG : MAX_RENDER_W;
        int targetW = Math.min(w, maxW);
        int targetH = Math.max(1, (int) Math.round((double) targetW * h / w));

        if (renderBuf == null || renderW != targetW || renderH != targetH) {
            renderBuf = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
            renderW = targetW;
            renderH = targetH;
        }

        renderPanorama(renderBuf);

        // Масштабируем буфер на весь компонент
        g.drawImage(renderBuf, 0, 0, w, h, null);

        drawHotSpots(g);
        drawCrosshair(g);
    }

    /**
     * Рендер панорамы в буфер: для каждого пикселя буфера вычисляется
     * направление луча в мире и берётся соответствующая точка эквирект-изображения.
     *
     * ПОРЯДОК ПОВОРОТОВ (FPS-стиль, как в Pannellum):
     *   1) pitch — вокруг ЛОКАЛЬНОЙ оси X камеры  (Rx(-pitch))
     *   2) yaw   — вокруг МИРОВОЙ оси Y          (Ry(yaw))
     *
     * Строки обрабатываются параллельно (IntStream.range().parallel()),
     * разные строки пишут в непересекающиеся участки массива — безопасно.
     */
    private void renderPanorama(BufferedImage buf) {
        final int bw = buf.getWidth(), bh = buf.getHeight();
        final int[] outPixels = new int[bw * bh];

        final double hfovRad = Math.toRadians(hfov);
        final double yawRad  = Math.toRadians(yaw);
        final double pitchRad = Math.toRadians(pitch);

        final double aspect = (double) bh / bw;
        final double tanHalfHfov = Math.tan(hfovRad / 2.0);

        final double cosY = Math.cos(yawRad), sinY = Math.sin(yawRad);
        final double cosP = Math.cos(pitchRad), sinP = Math.sin(pitchRad);

        final int pw = panoW, ph = panoH;
        final int[] src = panoPixels;
        final double halfWf = bw / 2.0, halfHf = bh / 2.0;
        final double twoPi = Math.PI * 2.0;
        final double halfPi = Math.PI / 2.0;

        IntStream.range(0, bh).parallel().forEach(sy -> {
            double v = (halfHf - sy) / halfHf;              // -1 (низ) .. +1 (верх)
            double dy = v * tanHalfHfov * aspect;
            int rowOffset = sy * bw;

            for (int sx = 0; sx < bw; sx++) {
                double u = (sx - halfWf) / halfWf;           // -1 .. +1
                double dx = u * tanHalfHfov;
                double dz = 1.0;

                // Нормализуем направление луча в камере
                double invLen = 1.0 / Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx  *= invLen;
                double ndy = dy * invLen;
                double ndz = dz * invLen;

                // ШАГ 1: pitch — вокруг локальной оси X камеры (Rx(-pitch))
                double py =  ndy * cosP + ndz * sinP;
                double pz = -ndy * sinP + ndz * cosP;
                // dx при этом не меняется

                // ШАГ 2: yaw — вокруг мировой оси Y (Ry(yaw))
                double wx = dx * cosY + pz * sinY;
                double wy = py;
                double wz = -dx * sinY + pz * cosY;

                // Сферические координаты мирового направления
                double worldYaw   = Math.atan2(wx, wz);          // -π .. π
                double worldPitch = Math.asin(clamp(wy, -1, 1)); // -π/2 .. π/2

                // Эквирект-развёртка
                double uImg = (worldYaw + Math.PI) / twoPi;
                double vImg = (halfPi - worldPitch) / Math.PI;

                int ix = (int) (uImg * pw);
                int iy = (int) (vImg * ph);
                if (ix < 0) ix = 0; else if (ix >= pw) ix = pw - 1;
                if (iy < 0) iy = 0; else if (iy >= ph) iy = ph - 1;

                outPixels[rowOffset + sx] = src[iy * pw + ix];
            }
        });

        buf.setRGB(0, 0, bw, bh, outPixels, 0, bw);
    }

    /**
     * Отрисовка HotSpot-меток: красный круг с белой окантовкой и текстом.
     */
    private void drawHotSpots(Graphics2D g) {
        if (hotspots.isEmpty()) return;
        int w = getWidth(), h = getHeight();
        double focal = 0.5 * w / Math.tan(Math.toRadians(hfov / 2.0));

        double yawRad = Math.toRadians(yaw), pitchRad = Math.toRadians(pitch);
        double cosY = Math.cos(yawRad), sinY = Math.sin(yawRad);
        double cosP = Math.cos(pitchRad), sinP = Math.sin(pitchRad);

        for (HotSpot hs : hotspots) {
            double[] scr = projectHotSpot(hs, w, h, focal, cosY, sinY, cosP, sinP);
            if (scr == null) continue;
            int sx = (int) Math.round(scr[0]);
            int sy = (int) Math.round(scr[1]);
            if (sx < -100 || sx > w + 100 || sy < -100 || sy > h + 100) continue;

            // Круг
            int r = 16;
            g.setColor(new Color(220, 50, 50, 210));
            g.fillOval(sx - r, sy - r, r * 2, r * 2);
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(2f));
            g.drawOval(sx - r, sy - r, r * 2, r * 2);

            // Подпись = hs.text (как в Pannellum), иначе hs.name
            String label = (hs.text != null && !hs.text.isEmpty()) ? hs.text
                    : (hs.name != null && !hs.name.isEmpty()) ? hs.name
                    : "Точка";
            g.setFont(g.getFont().deriveFont(12f));
            FontMetrics fm = g.getFontMetrics();
            int tw = fm.stringWidth(label);
            int tx = sx + r + 6;
            int ty = sy + fm.getAscent() / 2 - 2;
            g.setColor(new Color(0, 0, 0, 190));
            g.fillRect(tx - 3, ty - fm.getAscent(), tw + 8, fm.getHeight());
            g.setColor(Color.WHITE);
            g.drawString(label, tx + 2, ty);
        }
    }

    /**
     * Проекция HotSpot на экран. Возвращает {sx, sy} или null если точка за камерой.
     * Обратная к renderPanorama: сначала undo-yaw (Ry(-yaw)), потом undo-pitch (Rx(+pitch)).
     */
    private double[] projectHotSpot(HotSpot hs, int w, int h, double focal,
                                    double cosY, double sinY, double cosP, double sinP) {
        double hsYawRad = Math.toRadians(hs.yaw);
        double hsPitchRad = Math.toRadians(hs.pitch);

        // Мировое направление HotSpot
        double wx = Math.cos(hsPitchRad) * Math.sin(hsYawRad);
        double wy = Math.sin(hsPitchRad);
        double wz = Math.cos(hsPitchRad) * Math.cos(hsYawRad);

        // Обратный шаг 2: undo-yaw — вращаем на -yaw вокруг мировой Y
        double dx =  wx * cosY - wz * sinY;
        double z1 =  wx * sinY + wz * cosY;
        double y1 =  wy;

        // Обратный шаг 1: undo-pitch — вращаем на +pitch вокруг X
        double dy = y1 * cosP - z1 * sinP;
        double dz = y1 * sinP + z1 * cosP;

        if (dz <= 0.001) return null;

        double sx = w / 2.0 + focal * dx / dz;
        double sy = h / 2.0 - focal * dy / dz;
        return new double[] { sx, sy };
    }

    private void drawCrosshair(Graphics2D g) {
        int w = getWidth(), h = getHeight();
        g.setColor(new Color(255, 255, 255, 160));
        g.setStroke(new BasicStroke(1f));
        int cx = w / 2, cy = h / 2;
        g.drawLine(cx - 8, cy, cx + 8, cy);
        g.drawLine(cx, cy - 8, cx, cy + 8);
    }

    // =====================================================================
    // Взаимодействие мышью
    // =====================================================================

    private void handleMousePressed(MouseEvent e) {
        requestFocusInWindow();

        // Правая кнопка → контекстное меню
        if (SwingUtilities.isRightMouseButton(e)) {
            HotSpot hs = findHotSpotAt(e.getX(), e.getY());
            double[] coords = screenToPitchYaw(e.getX(), e.getY());
            if (hs != null) {
                if (listener != null)
                    listener.onHotSpotContextMenu(hs, coords[0], coords[1], e.getX(), e.getY());
            } else {
                if (listener != null)
                    listener.onSceneContextMenu(coords[0], coords[1], e.getX(), e.getY());
            }
            return;
        }

        // Левая кнопка → начало панорамирования
        if (SwingUtilities.isLeftMouseButton(e)) {
            dragging = true;
            downX = e.getX();
            downY = e.getY();
            downYaw = yaw;
            downPitch = pitch;
        }
    }

    private void handleMouseReleased(MouseEvent e) {
        if (dragging) {
            dragging = false;
            repaint(); // Перерисовать в полном качестве
        }
    }

    private void handleMouseDragged(MouseEvent e) {
        if (!dragging) return;
        int w = getWidth();
        if (w <= 0) return;

        double dxPx = e.getX() - downX;
        double dyPx = e.getY() - downY;

        // Как в Pannellum:
        //   yaw уменьшается при движении вправо (тянем вправо → смотрим влево)
        //   pitch увеличивается при движении вниз (тянем вниз → смотрим вверх)
        double newYaw   = downYaw   - dxPx * hfov / w;
        double newPitch = downPitch + dyPx * hfov / w;

        this.yaw   = newYaw;
        this.pitch = clamp(newPitch, -90, 90);

        if (listener != null) listener.onViewChanged();
        repaint();
    }

    private void handleMouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (e.getClickCount() == 2) {
            double[] coords = screenToPitchYaw(e.getX(), e.getY());
            if (listener != null)
                listener.onDoubleClick(coords[0], coords[1], e.getX(), e.getY());
        } else if (e.getClickCount() == 1) {
            HotSpot hs = findHotSpotAt(e.getX(), e.getY());
            if (hs != null && listener != null) {
                listener.onHotSpotClick(hs);
            }
        }
    }

    private void handleMouseWheel(MouseWheelEvent e) {
        double delta = e.getWheelRotation() * 5.0; // как в Pannellum: ~5° на щелчок
        double newHfov = clamp(hfov + delta, minHfov, maxHfov);
        if (Math.abs(newHfov - hfov) > 0.01) {
            hfov = newHfov;
            if (listener != null) listener.onViewChanged();
            repaint();
        }
    }

    /**
     * Находит HotSpot под экранной точкой (в пределах ~25px).
     */
    public HotSpot findHotSpotAt(int screenX, int screenY) {
        int w = getWidth(), h = getHeight();
        double focal = 0.5 * w / Math.tan(Math.toRadians(hfov / 2.0));
        double yawRad = Math.toRadians(yaw), pitchRad = Math.toRadians(pitch);
        double cosY = Math.cos(yawRad), sinY = Math.sin(yawRad);
        double cosP = Math.cos(pitchRad), sinP = Math.sin(pitchRad);

        HotSpot best = null;
        double bestDist = 25.0;
        for (HotSpot hs : hotspots) {
            double[] scr = projectHotSpot(hs, w, h, focal, cosY, sinY, cosP, sinP);
            if (scr == null) continue;
            double dx = scr[0] - screenX;
            double dy = scr[1] - screenY;
            double dist = Math.sqrt(dx * dx + dy * dy);
            if (dist < bestDist) {
                bestDist = dist;
                best = hs;
            }
        }
        return best;
    }

    /**
     * Обратная проекция: экран → (pitch, yaw) в градусах.
     * Использует тот же порядок поворотов, что и renderPanorama
     * (pitch, потом yaw), иначе координаты клика не совпадут с видом.
     * Возвращает { pitch, yaw }.
     */
    public double[] screenToPitchYaw(int screenX, int screenY) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return new double[] { 0, 0 };

        double tanHalfHfov = Math.tan(Math.toRadians(hfov / 2.0));
        double aspect = (double) h / w;

        double u = (screenX - w / 2.0) / (w / 2.0);   // -1 .. 1
        double v = (h / 2.0 - screenY) / (h / 2.0);   // -1 .. 1

        double dx = u * tanHalfHfov;
        double dy = v * tanHalfHfov * aspect;
        double dz = 1.0;

        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= len; dy /= len; dz /= len;

        double yawRad = Math.toRadians(yaw), pitchRad = Math.toRadians(pitch);
        double cosY = Math.cos(yawRad), sinY = Math.sin(yawRad);
        double cosP = Math.cos(pitchRad), sinP = Math.sin(pitchRad);

        // ШАГ 1: pitch вокруг локальной X камеры
        double py =  dy * cosP + dz * sinP;
        double pz = -dy * sinP + dz * cosP;

        // ШАГ 2: yaw вокруг мировой Y
        double wx = dx * cosY + pz * sinY;
        double wy = py;
        double wz = -dx * sinY + pz * cosY;

        double worldYaw   = Math.atan2(wx, wz);
        double worldPitch = Math.asin(clamp(wy, -1, 1));

        return new double[] { Math.toDegrees(worldPitch), Math.toDegrees(worldYaw) };
    }
    
    // =====================================================================
    // Утилиты
    // =====================================================================

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}