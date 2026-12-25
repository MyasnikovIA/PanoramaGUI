package ru.miacomsoft.parorama;

import org.json.JSONObject;

import java.time.Instant;
import java.util.Objects;

/**
 * Модель HotSpot (точки перехода) — аналог объекта из edit.html.
 * Поля соответствуют JSON-структуре:
 * {
 *   "id": 1234567890,
 *   "name": "Без имени",
 *   "type": "scene|info|custom",
 *   "text": "Точка перехода",
 *   "pitch": -10.5,
 *   "yaw": 45.0,
 *   "targetPitch": 0.0,
 *   "targetYaw": 0.0,
 *   "panorama_url": "img/next.jpg",
 *   "createdAt": "2026-01-04T12:00:00Z"
 * }
 */
public class HotSpot {

    public long id;
    public String name = "Без имени";
    public String type = "scene";         // scene | info | custom
    public String text = "Точка перехода";
    public double pitch;                  // координата на текущей панораме
    public double yaw;
    public double targetPitch;            // куда смотрит камера при переходе
    public double targetYaw;
    public String panoramaUrl = "";       // URL/путь целевой панорамы
    public String createdAt = Instant.now().toString();

    public HotSpot() {
    }

    public HotSpot(double pitch, double yaw) {
        this.id = System.currentTimeMillis();
        this.pitch = pitch;
        this.yaw = yaw;
    }

    /**
     * Преобразование в JSON — как в exportToJson() веб-приложения.
     */
    public JSONObject toJson() {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("name", name == null ? "Без имени" : name);
        o.put("type", type == null ? "scene" : type);
        o.put("text", text == null ? "Переход" : text);
        o.put("pitch", pitch);
        o.put("yaw", yaw);
        o.put("targetPitch", targetPitch);
        o.put("targetYaw", targetYaw);
        o.put("panorama_url", panoramaUrl == null ? "" : panoramaUrl);
        o.put("createdAt", createdAt == null ? Instant.now().toString() : createdAt);
        return o;
    }

    /**
     * Обратное преобразование. Устойчиво к отсутствующим полям
     * (аналогично handleJsonFileSelect в вебе).
     */
    public static HotSpot fromJson(JSONObject o) {
        HotSpot h = new HotSpot();
        if (o == null) return h;

        h.id = o.optLong("id", System.currentTimeMillis() + (long) (Math.random() * 1000));
        h.name = o.optString("name", "Без имени");
        h.type = o.optString("type", "scene");
        h.text = o.optString("text", "Переход");

        // Поддержка обоих вариантов ключей (как в вебе: targetPitch/point_pitch)
        h.pitch = o.has("pitch") ? o.optDouble("pitch", 0.0) : 0.0;
        h.yaw = o.has("yaw") ? o.optDouble("yaw", 0.0) : 0.0;

        if (o.has("targetPitch")) {
            h.targetPitch = o.optDouble("targetPitch", 0.0);
        } else if (o.has("point_pitch")) {
            h.targetPitch = o.optDouble("point_pitch", 0.0);
        }

        if (o.has("targetYaw")) {
            h.targetYaw = o.optDouble("targetYaw", 0.0);
        } else if (o.has("point_yaw")) {
            h.targetYaw = o.optDouble("point_yaw", 0.0);
        }

        h.panoramaUrl = o.optString("panorama_url", "");
        h.createdAt = o.optString("createdAt", Instant.now().toString());
        return h;
    }

    /**
     * Копирование (используется при редактировании — как splice в вебе).
     */
    public HotSpot copy() {
        HotSpot h = new HotSpot();
        h.id = id;
        h.name = name;
        h.type = type;
        h.text = text;
        h.pitch = pitch;
        h.yaw = yaw;
        h.targetPitch = targetPitch;
        h.targetYaw = targetYaw;
        h.panoramaUrl = panoramaUrl;
        h.createdAt = createdAt;
        return h;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof HotSpot)) return false;
        HotSpot other = (HotSpot) o;
        return id == other.id;
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return String.format("%s [yaw=%.2f, pitch=%.2f -> %s (yaw=%.2f, pitch=%.2f)]",
                name, yaw, pitch, panoramaUrl, targetYaw, targetPitch);
    }
}