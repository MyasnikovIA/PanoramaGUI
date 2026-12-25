package ru.miacomsoft.parorama;

import nu.pattern.OpenCV;
import org.opencv.core.Core;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.core.MatOfInt;
import org.opencv.core.Rect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Склейка двух кадров «рыбий глаз» (dual-fisheye) в эквирект-панораму.
 * Перенесено и объединено с новой версией MiSphereConverter.
 *
 * Настройки (instance-level, задаются ДО конвертации):
 *   • setFov(double)      — угол обзора объектива (10..359°), по умолчанию 195°.
 *   • setFlipY(boolean)   — отразить результат по вертикали.
 *   • setQuality(int)     — качество JPEG (1..100).
 *   • setBlendWidth(double) — ширина зоны смешивания (доп. параметр PanoramaGUI).
 *
 * Один проход: convertIfNeeded() декодирует Mat один раз.
 */
public class FisheyeConverter implements FileConverter {

    static {
        OpenCV.loadLocally();
    }

    /** FOV по умолчанию (градусы). */
    public static final double DEFAULT_FOV = 195.0;

    private static final double MIN_FOV = 10.0;
    private static final double MAX_FOV = 359.0;

    private static final int MIN_QUALITY = 1;
    private static final int MAX_QUALITY = 100;
    private static final int DEFAULT_QUALITY = 95;

    private double fovDegrees = DEFAULT_FOV;
    private volatile boolean flipY = false;
    private volatile int jpegQuality = DEFAULT_QUALITY;
    private volatile double blendWidth = 0.2;

    // ── Кэш карт искажений ──
    private int lastW = -1;
    private int lastH = -1;
    private Mat map_x_L, map_y_L, map_x_R, map_y_R;
    private Mat mask3, invMask3;

    // ══════════════════════════════════════════════════════════════
    //  Конструкторы
    // ══════════════════════════════════════════════════════════════

    public FisheyeConverter() { }

    public FisheyeConverter(double fovDegrees, boolean flipY) {
        setFov(fovDegrees);
        this.flipY = flipY;
    }

    public FisheyeConverter(double fovDegrees, boolean flipY, int quality) {
        setFov(fovDegrees);
        this.flipY = flipY;
        setQuality(quality);
    }

    // ══════════════════════════════════════════════════════════════
    //  Настройки
    // ══════════════════════════════════════════════════════════════

    @Override
    public void setFov(double fovDegrees) {
        if (!Double.isFinite(fovDegrees)) return;
        if (fovDegrees < MIN_FOV) fovDegrees = MIN_FOV;
        if (fovDegrees > MAX_FOV) fovDegrees = MAX_FOV;
        synchronized (this) {
            if (Math.abs(fovDegrees - this.fovDegrees) < 0.01) return;
            this.fovDegrees = fovDegrees;
            invalidateMapsLocked();
        }
    }

    /** Алиас для совместимости. */
    public void setFovDegrees(double fovDegrees) { setFov(fovDegrees); }

    public double getFov() { return fovDegrees; }
    public double getFovDegrees() { return fovDegrees; }

    @Override
    public void setFlipY(boolean flipY) { this.flipY = flipY; }

    public boolean isFlipY() { return flipY; }

    public void setQuality(int quality) {
        if (quality < MIN_QUALITY) quality = MIN_QUALITY;
        if (quality > MAX_QUALITY) quality = MAX_QUALITY;
        this.jpegQuality = quality;
    }

    public int getQuality() { return jpegQuality; }

    public void setBlendWidth(double blendWidth) {
        if (!Double.isFinite(blendWidth) || blendWidth <= 0) return;
        synchronized (this) {
            if (Math.abs(blendWidth - this.blendWidth) < 1e-9) return;
            this.blendWidth = blendWidth;
            invalidateMapsLocked();
        }
    }

    public double getBlendWidth() { return blendWidth; }

    /** Освободить нативные Mat. */
    public void close() {
        synchronized (this) {
            invalidateMapsLocked();
        }
    }

    private void invalidateMapsLocked() {
        if (map_x_L != null) {
            try { map_x_L.release(); } catch (Exception ignored) {}
            try { map_y_L.release(); } catch (Exception ignored) {}
            try { map_x_R.release(); } catch (Exception ignored) {}
            try { map_y_R.release(); } catch (Exception ignored) {}
            try { if (mask3 != null) mask3.release(); } catch (Exception ignored) {}
            try { if (invMask3 != null) invMask3.release(); } catch (Exception ignored) {}
            map_x_L = null; map_y_L = null; map_x_R = null; map_y_R = null;
            mask3 = null; invMask3 = null;
        }
        lastW = -1;
        lastH = -1;
    }

    // ══════════════════════════════════════════════════════════════
    //  FileConverter
    // ══════════════════════════════════════════════════════════════

    @Override
    public boolean isConvertible(Path source) throws IOException {
        Mat src = Imgcodecs.imread(source.toString());
        if (src.empty()) return false;
        boolean result = isConvertibleMat(src);
        src.release();
        return result;
    }

    @Override
    public void convert(Path source, Path target) throws IOException {
        Mat src = Imgcodecs.imread(source.toString());
        if (src.empty()) throw new IOException("Не удалось прочитать: " + source);
        Mat dst = processImage(src);
        try {
            writeJpeg(dst, target);
        } finally {
            dst.release();
            src.release();
        }
    }

    @Override
    public boolean convertIfNeeded(Path source, Path target) throws IOException {
        Mat src = Imgcodecs.imread(source.toString());
        if (src.empty()) return false;

        try {
            if (!isConvertibleMat(src)) return false;

            Mat dst = processImage(src);
            try {
                writeJpeg(dst, target);
            } finally {
                dst.release();
            }
            return true;
        } finally {
            src.release();
        }
    }

    private void writeJpeg(Mat dst, Path target) throws IOException {
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        String outPath = target.toString();
        if (!outPath.toLowerCase().endsWith(".jpg") && !outPath.toLowerCase().endsWith(".jpeg")) {
            int dotIndex = outPath.lastIndexOf('.');
            outPath = (dotIndex > 0 ? outPath.substring(0, dotIndex) : outPath) + ".jpg";
        }
        MatOfInt params = new MatOfInt(Imgcodecs.IMWRITE_JPEG_QUALITY, jpegQuality);
        Imgcodecs.imwrite(outPath, dst, params);
    }

    // ══════════════════════════════════════════════════════════════
    //  Предпросмотр (уменьшенное изображение -> BufferedImage)
    // ══════════════════════════════════════════════════════════════

    public BufferedImage preview(File source, int maxWidth) throws IOException {
        Mat src = Imgcodecs.imread(source.getAbsolutePath());
        if (src.empty()) throw new IOException("Не удалось прочитать: " + source);

        Mat resized = null;
        Mat dst = null;
        try {
            Mat work = src;
            if (maxWidth > 0 && src.cols() > maxWidth) {
                int nh = Math.max(1, (int) Math.round((double) src.rows() * maxWidth / src.cols()));
                resized = new Mat();
                Imgproc.resize(src, resized, new Size(maxWidth, nh));
                work = resized;
            }
            dst = processImage(work);
            return toBufferedImage(dst);
        } finally {
            if (dst != null) dst.release();
            if (resized != null) resized.release();
            src.release();
        }
    }

    private static BufferedImage toBufferedImage(Mat mat) {
        int w = mat.cols(), h = mat.rows();
        byte[] data = new byte[w * h * 3];
        mat.get(0, 0, data);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int b = data[i * 3] & 0xFF;
            int g = data[i * 3 + 1] & 0xFF;
            int r = data[i * 3 + 2] & 0xFF;
            px[i] = (r << 16) | (g << 8) | b;
        }
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        img.setRGB(0, 0, w, h, px, 0, w);
        return img;
    }

    // ══════════════════════════════════════════════════════════════
    //  Проверка «это fisheye?»
    // ══════════════════════════════════════════════════════════════

    private boolean isConvertibleMat(Mat src) {
        int W = src.cols();
        int H = src.rows();

        double ratio = (double) W / H;
        if (ratio < 1.8 || ratio > 2.2) return false;

        int checkSize = Math.min(W, H) / 10;
        if (checkSize < 10) checkSize = 10;

        double avgCornerBrightness = (
                getBrightness(src, 0, 0, checkSize) +
                        getBrightness(src, W - checkSize, 0, checkSize) +
                        getBrightness(src, 0, H - checkSize, checkSize) +
                        getBrightness(src, W - checkSize, H - checkSize, checkSize)
        ) / 4.0;

        return avgCornerBrightness < 20.0;
    }

    private double getBrightness(Mat img, int x, int y, int size) {
        if (x < 0) x = 0;
        if (y < 0) y = 0;
        if (x + size > img.cols()) size = img.cols() - x;
        if (y + size > img.rows()) size = img.rows() - y;
        Mat roi = img.submat(y, y + size, x, x + size);
        Scalar mean = Core.mean(roi);
        roi.release();
        return (mean.val[0] + mean.val[1] + mean.val[2]) / 3.0;
    }

    // ══════════════════════════════════════════════════════════════
    //  Карты искажений
    // ══════════════════════════════════════════════════════════════

    private synchronized void generateMaps(int W_out, int H_out) {
        if (W_out == lastW && H_out == lastH) return;

        if (map_x_L != null) {
            map_x_L.release(); map_y_L.release(); map_x_R.release(); map_y_R.release();
            mask3.release(); invMask3.release();
        }

        final double fov_rad = Math.toRadians(fovDegrees);
        final double blend = blendWidth;

        int halfW = W_out / 2;
        float R = Math.min(halfW, H_out) / 2.0f;
        float cx = halfW / 2.0f;
        float cy = H_out / 2.0f;

        map_x_L = new Mat(H_out, W_out, CvType.CV_32FC1);
        map_y_L = new Mat(H_out, W_out, CvType.CV_32FC1);
        map_x_R = new Mat(H_out, W_out, CvType.CV_32FC1);
        map_y_R = new Mat(H_out, W_out, CvType.CV_32FC1);
        Mat mask = new Mat(H_out, W_out, CvType.CV_32FC1);

        float[] arrXL = new float[W_out * H_out];
        float[] arrYL = new float[W_out * H_out];
        float[] arrXR = new float[W_out * H_out];
        float[] arrYR = new float[W_out * H_out];
        float[] arrMask = new float[W_out * H_out];

        int idx = 0;
        for (int y = 0; y < H_out; y++) {
            for (int x = 0; x < W_out; x++) {
                double lon = (x / (double) W_out) * 2 * Math.PI - Math.PI;
                double lat = (y / (double) H_out) * Math.PI - Math.PI / 2.0;

                double vx = Math.cos(lat) * Math.sin(lon);
                double vy = Math.sin(lat);
                double vz = Math.cos(lat) * Math.cos(lon);

                double theta_L = Math.acos(Math.max(-1.0, Math.min(1.0, vz)));
                double phi_L = Math.atan2(vx, vy);
                double r_L = (R * theta_L) / (fov_rad / 2.0);
                arrXL[idx] = (float) (cx + r_L * Math.sin(phi_L));
                arrYL[idx] = (float) (cy + r_L * Math.cos(phi_L));

                double theta_R = Math.acos(Math.max(-1.0, Math.min(1.0, -vz)));
                double phi_R = Math.atan2(-vx, vy);
                double r_R = (R * theta_R) / (fov_rad / 2.0);
                arrXR[idx] = (float) (cx + r_R * Math.sin(phi_R));
                arrYR[idx] = (float) (cy + r_R * Math.cos(phi_R));

                double m = 0.5 + (vz / blend);
                arrMask[idx] = (float) Math.max(0.0, Math.min(1.0, m));
                idx++;
            }
        }

        map_x_L.put(0, 0, arrXL); map_y_L.put(0, 0, arrYL);
        map_x_R.put(0, 0, arrXR); map_y_R.put(0, 0, arrYR);
        mask.put(0, 0, arrMask);

        mask3 = new Mat();
        Imgproc.cvtColor(mask, mask3, Imgproc.COLOR_GRAY2BGR);
        invMask3 = new Mat();
        Core.absdiff(mask3, new Scalar(1, 1, 1), invMask3);
        mask.release();

        lastW = W_out;
        lastH = H_out;
    }

    private Mat processImage(Mat src) {
        int W = src.cols();
        int H = src.rows();
        int halfW = W / 2;
        int W_out = W;
        int H_out = W / 2;

        generateMaps(W_out, H_out);

        Mat leftImg = new Mat(src, new Rect(0, 0, halfW, H));
        Mat rightImg = new Mat(src, new Rect(halfW, 0, halfW, H));

        Mat dst_L = new Mat();
        Mat dst_R = new Mat();

        Imgproc.remap(leftImg, dst_L, map_x_L, map_y_L, Imgproc.INTER_LINEAR,
                Core.BORDER_CONSTANT, new Scalar(0, 0, 0));
        Imgproc.remap(rightImg, dst_R, map_x_R, map_y_R, Imgproc.INTER_LINEAR,
                Core.BORDER_CONSTANT, new Scalar(0, 0, 0));

        Mat blendL = new Mat();
        Mat blendR = new Mat();

        Core.multiply(dst_L, mask3, blendL, 1.0, CvType.CV_8UC3);
        Core.multiply(dst_R, invMask3, blendR, 1.0, CvType.CV_8UC3);

        Mat dst = new Mat();
        Core.add(blendL, blendR, dst);

        leftImg.release(); rightImg.release();
        dst_L.release(); dst_R.release();
        blendL.release(); blendR.release();

        if (flipY) {
            Mat flipped = new Mat();
            Core.flip(dst, flipped, 0);
            dst.release();
            dst = flipped;
        }

        return dst;
    }
}
