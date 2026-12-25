package ru.miacomsoft.parorama;

import java.util.Arrays;
import java.util.List;

/**
 * Справочник моделей 360°-камер (dual-fisheye).
 * Перенесено из MiSphereConverter.
 */
public enum CameraModel {

    MI_SPHERE            ("Xiaomi Mi Sphere (Mijia)",          195.0, false),
    INSTA360_ONE_X       ("Insta360 One X",                    200.0, false),
    INSTA360_ONE_X2      ("Insta360 One X2",                   200.0, false),
    INSTA360_ONE_X3      ("Insta360 One X3",                   200.0, false),
    INSTA360_ONE_R       ("Insta360 One R (360 lens)",         200.0, false),
    RICOH_THETA_S        ("Ricoh Theta S",                     190.0, false),
    RICOH_THETA_V        ("Ricoh Theta V",                     190.0, false),
    RICOH_THETA_Z1       ("Ricoh Theta Z1",                    190.0, false),
    SAMSUNG_GEAR_360     ("Samsung Gear 360 (2016/2017)",      195.0, false),
    LG_360_CAM           ("LG 360 Cam",                        195.0, false),
    GARMIN_VIRB_360      ("Garmin VIRB 360",                   195.0, false),
    YI_360               ("YI 360 VR",                         195.0, false),
    KODAK_PIXPRO_SP360   ("Kodak PIXPRO SP360 4K (dual)",      197.0, false),
    CUSTOM               ("Custom / Manual FOV",               FisheyeConverter.DEFAULT_FOV, false);

    public final String displayName;
    public final double defaultFov;
    public final boolean flipY;

    CameraModel(String displayName, double defaultFov, boolean flipY) {
        this.displayName = displayName;
        this.defaultFov = defaultFov;
        this.flipY = flipY;
    }

    /** Поиск модели по идентификатору (имя enum) или displayName. */
    public static CameraModel fromId(String id) {
        if (id == null || id.isEmpty()) return CUSTOM;
        for (CameraModel m : values()) {
            if (m.name().equalsIgnoreCase(id)) return m;
            if (m.displayName.equalsIgnoreCase(id)) return m;
            if (m.displayName.replaceAll("\\s+", "")
                    .equalsIgnoreCase(id.replaceAll("\\s+", ""))) return m;
        }
        return CUSTOM;
    }

    public static List<CameraModel> all() {
        return Arrays.asList(values());
    }

    @Override
    public String toString() {
        if (this == CUSTOM) return displayName;
        return displayName + " (" + (int) Math.round(defaultFov) + "°)";
    }
}
