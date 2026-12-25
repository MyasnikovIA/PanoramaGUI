package ru.miacomsoft.parorama;

import java.util.prefs.Preferences;

/**
 * Настройки приложения, переживающие перезапуск (через Preferences API).
 */
public class AppSettings {

    private static final Preferences PREFS =
            Preferences.userRoot().node("ru/miacomsoft/parorama");

    private static final String K_ROOT_URL         = "rootUrl";
    private static final String K_ROOT_LOCAL       = "rootLocal";
    private static final String K_LAST_BROWSER_DIR = "lastBrowserDir";
    private static final String K_LAST_JSON_FILE   = "lastJsonFile";
    private static final String K_SPLIT_MAIN       = "splitMainDivider";
    private static final String K_SPLIT_FILES      = "splitFilesDivider";
    private static final String K_USE_RELATIVE     = "useRelativePaths";
    private static final String K_AUTO_SAVE        = "autoSave";

    // ---- VR ----
    private static final String K_VR_DEVICE        = "vrDevice";
    private static final String K_VR_COM_PORT      = "vrComPort";
    private static final String K_VR_BAUD          = "vrBaud";
    private static final String K_VR_INVERT_YAW    = "vrInvertYaw";
    private static final String K_VR_INVERT_PITCH  = "vrInvertPitch";
    private static final String K_VR_IPD           = "vrIpd";
    private static final String K_VR_CONVERGENCE   = "vrConvergence";
    private static final String K_VR_FOV           = "vrFov";
    private static final String K_VR_STRIP         = "vrStrip";
    private static final String K_VR_SWAP_EYES     = "vrSwapEyes";
    private static final String K_VR_EYE_OFFSET_X  = "vrEyeOffsetX";
    private static final String K_VR_EYE_OFFSET_Y  = "vrEyeOffsetY";
    private static final String K_VR_SCREEN        = "vrScreen";

    public static final String DEFAULT_ROOT_URL    = "";
    public static final String DEFAULT_ROOT_LOCAL  = "";
    public static final int    DEFAULT_SPLIT_MAIN  = 360;
    public static final int    DEFAULT_SPLIT_FILES = 240;

    public String  rootUrl           = DEFAULT_ROOT_URL;
    public String  rootLocal         = DEFAULT_ROOT_LOCAL;
    public String  lastBrowserDir    = "";
    public String  lastJsonFile      = "";
    public int     splitMainDivider  = DEFAULT_SPLIT_MAIN;
    public int     splitFilesDivider = DEFAULT_SPLIT_FILES;
    public boolean useRelativePaths  = false;
    public boolean autoSave          = true;

    // ---- VR ----
    public String  vrDevice        = "MPU9250";   // "MPU9250" | "OCULUS_DK2"
    public String  vrComPort       = "COM7";
    public int     vrBaud          = 115200;
    public boolean vrInvertYaw     = false;
    public boolean vrInvertPitch   = false;
    public double  vrIpd           = 0.296;       // межзрачковое (условные единицы)
    public double  vrConvergence   = -13.5;       // угол конвергенции, градусы
    public double  vrFov           = 1.5;         // вертикальный FOV, радианы
    public int     vrStrip         = 0;           // центральная чёрная полоса, px
    public boolean vrSwapEyes      = false;
    public double  vrEyeOffsetX    = 0.0;         // смещение картинки, % ширины глаза
    public double  vrEyeOffsetY    = 0.0;         // смещение картинки, % высоты
    public int     vrScreen        = 0;           // индекс монитора для полноэкранного VR

    private static AppSettings INSTANCE = null;

    public static AppSettings get() {
        if (INSTANCE == null) {
            INSTANCE = new AppSettings();
        }
        return INSTANCE;
    }

    private AppSettings() {
        load();
    }

    public void load() {
        rootUrl           = PREFS.get(K_ROOT_URL, DEFAULT_ROOT_URL);
        rootLocal         = PREFS.get(K_ROOT_LOCAL, DEFAULT_ROOT_LOCAL);
        lastBrowserDir    = PREFS.get(K_LAST_BROWSER_DIR, "");
        lastJsonFile      = PREFS.get(K_LAST_JSON_FILE, "");
        splitMainDivider  = PREFS.getInt(K_SPLIT_MAIN, DEFAULT_SPLIT_MAIN);
        splitFilesDivider = PREFS.getInt(K_SPLIT_FILES, DEFAULT_SPLIT_FILES);
        useRelativePaths  = PREFS.getBoolean(K_USE_RELATIVE, false);
        autoSave          = PREFS.getBoolean(K_AUTO_SAVE, true);

        vrDevice       = PREFS.get(K_VR_DEVICE, "MPU9250");
        vrComPort      = PREFS.get(K_VR_COM_PORT, "COM7");
        vrBaud         = PREFS.getInt(K_VR_BAUD, 115200);
        vrInvertYaw    = PREFS.getBoolean(K_VR_INVERT_YAW, false);
        vrInvertPitch  = PREFS.getBoolean(K_VR_INVERT_PITCH, false);
        vrIpd          = PREFS.getDouble(K_VR_IPD, 0.296);
        vrConvergence  = PREFS.getDouble(K_VR_CONVERGENCE, -13.5);
        vrFov          = PREFS.getDouble(K_VR_FOV, 1.5);
        vrStrip        = PREFS.getInt(K_VR_STRIP, 0);
        vrSwapEyes     = PREFS.getBoolean(K_VR_SWAP_EYES, false);
        vrEyeOffsetX   = PREFS.getDouble(K_VR_EYE_OFFSET_X, 0.0);
        vrEyeOffsetY   = PREFS.getDouble(K_VR_EYE_OFFSET_Y, 0.0);
        vrScreen       = PREFS.getInt(K_VR_SCREEN, 0);
    }

    public void save() {
        PREFS.put(K_ROOT_URL,         rootUrl == null ? "" : rootUrl);
        PREFS.put(K_ROOT_LOCAL,       rootLocal == null ? "" : rootLocal);
        PREFS.put(K_LAST_BROWSER_DIR, lastBrowserDir == null ? "" : lastBrowserDir);
        PREFS.put(K_LAST_JSON_FILE,   lastJsonFile == null ? "" : lastJsonFile);
        PREFS.putInt(K_SPLIT_MAIN,    splitMainDivider);
        PREFS.putInt(K_SPLIT_FILES,   splitFilesDivider);
        PREFS.putBoolean(K_USE_RELATIVE, useRelativePaths);
        PREFS.putBoolean(K_AUTO_SAVE,  autoSave);

        PREFS.put(K_VR_DEVICE, vrDevice == null ? "MPU9250" : vrDevice);
        PREFS.put(K_VR_COM_PORT, vrComPort == null ? "COM7" : vrComPort);
        PREFS.putInt(K_VR_BAUD, vrBaud);
        PREFS.putBoolean(K_VR_INVERT_YAW, vrInvertYaw);
        PREFS.putBoolean(K_VR_INVERT_PITCH, vrInvertPitch);
        PREFS.putDouble(K_VR_IPD, vrIpd);
        PREFS.putDouble(K_VR_CONVERGENCE, vrConvergence);
        PREFS.putDouble(K_VR_FOV, vrFov);
        PREFS.putInt(K_VR_STRIP, vrStrip);
        PREFS.putBoolean(K_VR_SWAP_EYES, vrSwapEyes);
        PREFS.putDouble(K_VR_EYE_OFFSET_X, vrEyeOffsetX);
        PREFS.putDouble(K_VR_EYE_OFFSET_Y, vrEyeOffsetY);
        PREFS.putInt(K_VR_SCREEN, vrScreen);
    }
}