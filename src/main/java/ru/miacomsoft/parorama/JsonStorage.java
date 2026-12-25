package ru.miacomsoft.parorama;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Утилиты работы с JSON-файлом HotSpot'ов и путями к панорамам.
 * Повторяет логику edit.html:
 *  - getJsonUrlFromImageUrl: img/foo.jpg -> img/foo.json
 *  - loadHotSpotsFromJson: поддержка нового и legacy форматов
 *  - exportToJson: формирование {pitchCam, yawCam, hotSpots:[...]}
 *  - getExportFileName: <basename>.json
 *  - normalizePath: \ -> /
 */
public class JsonStorage {

    /** Кэш "последняя позиция камеры" (аналог pitchCam/yawCam в edit.html). */
    public static class CameraState {
        public double pitchCam = 0;
        public double yawCam = 0;
    }

    /**
     * Аналог getJsonUrlFromImageUrl: заменяет расширение на .json.
     */
    public static String getJsonUrlFromImageUrl(String imagePath) {
        if (imagePath == null || imagePath.isEmpty()) return "";
        int dot = imagePath.lastIndexOf('.');
        int slash = Math.max(imagePath.lastIndexOf('/'), imagePath.lastIndexOf('\\'));
        if (dot > slash) {
            return imagePath.substring(0, dot) + ".json";
        }
        return imagePath + ".json";
    }

    /**
     * Аналог normalizePath: \ -> /.
     */
    public static String normalizePath(String path) {
        return path == null ? null : path.replace('\\', '/');
    }

    /**
     * Аналог getExportFileName: <basename без расширения>.json
     */
    public static String getExportFileName(String panoramaUrl) {
        if (panoramaUrl == null || panoramaUrl.isEmpty()) return "hotspots_export.json";
        String normalized = normalizePath(panoramaUrl);
        String fileName = normalized;
        int slash = fileName.lastIndexOf('/');
        if (slash >= 0) fileName = fileName.substring(slash + 1);
        int q = fileName.indexOf('?');
        if (q >= 0) fileName = fileName.substring(0, q);
        int dot = fileName.lastIndexOf('.');
        if (dot > 0) fileName = fileName.substring(0, dot);
        return fileName + ".json";
    }

    /**
     * Загрузка HotSpot-ов из JSON-файла.
     * Возвращает пустой список, если файл не существует или пуст (аналог поведения
     * "No JSON file found" в вебе).
     *
     * @param jsonFile  файл .json
     * @param outState  куда записать pitchCam/yawCam (может быть null)
     * @return список HotSpot'ов (не null)
     */
    public static List<HotSpot> loadHotSpots(File jsonFile, CameraState outState) {
        List<HotSpot> result = new ArrayList<>();
        if (jsonFile == null || !jsonFile.exists() || !jsonFile.isFile()) {
            return result;
        }
        try {
            String text = Files.readString(jsonFile.toPath(), StandardCharsets.UTF_8);
            if (text.trim().isEmpty()) return result;

            // Формат 1: { hotSpots: [...], pitchCam, yawCam }
            JSONObject root = null;
            JSONArray arr = null;

            if (text.trim().startsWith("[")) {
                // Формат 2: просто массив
                arr = new JSONArray(text);
            } else {
                root = new JSONObject(text);

                if (root.has("hotSpots") && !root.isNull("hotSpots")) {
                    arr = root.optJSONArray("hotSpots");
                } else if (root.has("hotspots")) {
                    // legacy формат
                    arr = root.optJSONArray("hotspots");
                } else if (root.has("scenes")) {
                    // Pannellum-конфиг: { scenes: { scene1: { hotSpots: [...] } } }
                    JSONObject scenes = root.optJSONObject("scenes");
                    if (scenes != null) {
                        JSONObject scene1 = scenes.optJSONObject("scene1");
                        if (scene1 != null) {
                            arr = scene1.optJSONArray("hotSpots");
                        }
                    }
                }

                if (outState != null) {
                    if (root.has("pitchCam")) outState.pitchCam = root.optDouble("pitchCam", 0.0);
                    if (root.has("yawCam"))   outState.yawCam   = root.optDouble("yawCam", 0.0);
                }
            }

            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o != null) {
                        result.add(HotSpot.fromJson(o));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            // Как в вебе: "No JSON file found or error loading" — не падаем, возвращаем пусто
            System.err.println("loadHotSpots error: " + e.getMessage());
        }
        return result;
    }

    /**
     * Сохранение списка HotSpot'ов в JSON-файл.
     * Формат идентичен exportToJson() веб-приложения.
     */
    public static void saveHotSpots(File jsonFile, List<HotSpot> hotSpots, CameraState state) throws IOException {
        JSONObject root = new JSONObject();
        root.put("pitchCam", state != null ? state.pitchCam : 0.0);
        root.put("yawCam", state != null ? state.yawCam : 0.0);

        JSONArray arr = new JSONArray();
        for (HotSpot h : hotSpots) {
            arr.put(h.toJson());
        }
        root.put("hotSpots", arr);

        String json = root.toString(2);
        if (jsonFile.getParentFile() != null && !jsonFile.getParentFile().exists()) {
            jsonFile.getParentFile().mkdirs();
        }
        Files.writeString(jsonFile.toPath(), json, StandardCharsets.UTF_8);
    }

    /**
     * Удаление дубликатов по (pitch, yaw, panorama_url) — аналог removeDuplicateHotspots.
     */
    public static List<HotSpot> removeDuplicates(List<HotSpot> hotspots) {
        List<HotSpot> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (HotSpot h : hotspots) {
            String key = h.pitch + "|" + h.yaw + "|" + (h.panoramaUrl == null ? "" : h.panoramaUrl);
            if (seen.add(key)) {
                out.add(h);
            }
        }
        return out;
    }
}