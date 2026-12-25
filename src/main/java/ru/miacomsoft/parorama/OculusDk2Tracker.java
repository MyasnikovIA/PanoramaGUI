package ru.miacomsoft.parorama;

import com.sun.jna.Function;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.ptr.PointerByReference;

import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Трекер Oculus DK2 через LibOVR 0.8 (JNA), по образцу SampleLibOVR.
 *
 * Используется только трекинг ориентации головы (ovr_GetTrackingState ->
 * HeadPose.Orientation). Рендер идёт средствами Java2D на выбранном мониторе
 * (DK2 в режиме extended display), поэтому swap-текстуры/OpenGL не нужны.
 *
 * Если LibOVRRT64_0_8.dll / OVRService недоступны — трекер просто не даёт
 * данных, и VR-режим продолжает работать с мышью/клавиатурой.
 */
public class OculusDk2Tracker implements HeadTracker {

    interface LibOvr extends Library {
        int ovr_Initialize(Pointer initParams);
        int ovr_Create(PointerByReference pHmd, Pointer pLuid);
        void ovr_Destroy(Pointer hmd);
        void ovr_Shutdown();
        int ovr_ConfigureTracking(Pointer hmd, int requestedTrackingCaps, int requiredTrackingCaps);
        double ovr_GetPredictedDisplayTime(Pointer hmd, long frameIndex);
        void ovr_GetTrackingState(Pointer retbuf, Pointer hmd, double absTime, byte latencyMarker);
    }

    /** Начало ovrTrackingState: HeadPose (quat + pos). */
    public static class Posef extends Structure {
        public float qx, qy, qz, qw;
        public float px, py, pz;

        public Posef() {}
        public Posef(Pointer p) { super(p); }

        @Override
        protected List<String> getFieldOrder() {
            return Arrays.asList("qx", "qy", "qz", "qw", "px", "py", "pz");
        }
    }

    private final AppSettings settings;

    private volatile LibOvr ovr;
    private volatile Pointer hmd;
    private volatile boolean running = false;
    private volatile boolean failed = false;
    private Thread thread;

    private volatile boolean initialized = false;
    private volatile double initialYaw = 0;
    private volatile double viewYaw = 0;
    private volatile double viewPitch = 0;

    private final Memory trackingMem = new Memory(512);

    public OculusDk2Tracker(AppSettings settings) {
        this.settings = settings;
    }

    // ==================== Lifecycle ====================

    @Override
    public void start() {
        if (running) return;
        running = true;
        failed = false;
        initialized = false;
        thread = new Thread(this::runLoop, "OculusDk2Tracker");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) {}
        }
        try {
            if (hmd != null && ovr != null) ovr.ovr_Destroy(hmd);
        } catch (Throwable ignored) {}
        try {
            if (ovr != null) ovr.ovr_Shutdown();
        } catch (Throwable ignored) {}
        hmd = null;
        ovr = null;
    }

    @Override
    public boolean isActive() { return running && !failed; }

    @Override
    public String getName() { return "Oculus DK2 (LibOVR 0.8)"; }

    @Override
    public double[] getViewAngles() {
        if (!initialized) return null;
        return new double[] { viewYaw, viewPitch };
    }

    // ==================== Трекинг ====================

    private void runLoop() {
        try {
            LibOvr api = load();
            if (api == null) {
                failed = true;
                return;
            }
            ovr = api;

            if (api.ovr_Initialize(null) < 0) {
                failed = true;
                return;
            }

            PointerByReference hmdRef = new PointerByReference();
            if (api.ovr_Create(hmdRef, new Memory(8)) < 0) {
                api.ovr_Shutdown();
                failed = true;
                return;
            }
            hmd = hmdRef.getValue();

            // Orientation (0x0010) + Position (0x0040), обязателен Orientation
            api.ovr_ConfigureTracking(hmd, 0x0010 | 0x0040, 0x0010);

            while (running) {
                double time = api.ovr_GetPredictedDisplayTime(hmd, 0);
                trackingMem.clear();
                api.ovr_GetTrackingState(trackingMem, hmd, time, (byte) 1);

                Posef pose = new Posef(trackingMem.share(0));
                pose.read();

                // forward = quatRotate(q, 0, 0, -1) (Oculus: -Z вперёд)
                float[] fwd = quatRotate(pose.qx, pose.qy, pose.qz, pose.qw, 0f, 0f, -1f);

                double yawDeg = Math.toDegrees(Math.atan2(fwd[0], -fwd[2]));
                double pitchDeg = Math.toDegrees(Math.asin(clamp(fwd[1], -1.0, 1.0)));

                if (!initialized) {
                    initialYaw = yawDeg;
                    initialized = true;
                }
                double relYaw = angleDiff(yawDeg, initialYaw);

                // Oculus: yaw растёт влево -> для Viewer берём как есть;
                // инверсия — из настроек.
                viewYaw = settings.vrInvertYaw ? -relYaw : relYaw;
                viewPitch = settings.vrInvertPitch ? -pitchDeg : pitchDeg;

                Thread.sleep(4);
            }
        } catch (Throwable t) {
            failed = true;
        } finally {
            LibOvr api = ovr;
            try { if (hmd != null && api != null) api.ovr_Destroy(hmd); } catch (Throwable ignored) {}
            try { if (api != null) api.ovr_Shutdown(); } catch (Throwable ignored) {}
            hmd = null;
            ovr = null;
        }
    }

    private static LibOvr load() {
        String arch = System.getProperty("os.arch", "");
        boolean is64 = arch.contains("64");
        String[] candidates = is64
                ? new String[] { "C:\\Windows\\System32\\LibOVRRT64_0_8.dll", "LibOVRRT64_0_8", "LibOVR" }
                : new String[] { "C:\\Windows\\SysWOW64\\LibOVRRT32_0_8.dll", "LibOVRRT32_0_8", "LibOVR" };

        Map<String, Object> options = new HashMap<>();
        options.put(Library.OPTION_CALLING_CONVENTION, Function.C_CONVENTION);

        for (String candidate : candidates) {
            if (candidate.endsWith(".dll") && !new File(candidate).exists()) continue;
            try {
                return Native.load(candidate, LibOvr.class, options);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static float[] quatRotate(float qx, float qy, float qz, float qw,
                                      float vx, float vy, float vz) {
        float ix = qw * vx + qy * vz - qz * vy;
        float iy = qw * vy + qz * vx - qx * vz;
        float iz = qw * vz + qx * vy - qy * vx;
        float iw = -qx * vx - qy * vy - qz * vz;

        return new float[] {
                ix * qw + iw * -qx + iy * -qz - iz * -qy,
                iy * qw + iw * -qy + iz * -qx - ix * -qz,
                iz * qw + iw * -qz + ix * -qy - iy * -qx
        };
    }

    private static double angleDiff(double a, double b) {
        double d = a - b;
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        return d;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
