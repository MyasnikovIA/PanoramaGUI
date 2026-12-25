package ru.miacomsoft.parorama;

import java.io.File;
import java.net.URI;
import java.net.URL;

/**
 * Конвертация URL ↔ локальный путь по заданной привязке:
 *
 *   rootUrl   = "http://www.smwrap.ru:9092/Pano360Git"
 *   rootLocal = "E:\AppServ\www\Pano360.git\img"
 */
public class PathMapper {

    private final String rootUrl;
    private final String rootLocal;

    public PathMapper(String rootUrl, String rootLocal) {
        this.rootUrl   = normalizeUrlPrefix(rootUrl);
        this.rootLocal = normalizeLocalPrefix(rootLocal);
    }

    public boolean isConfigured() {
        return !rootUrl.isEmpty() && !rootLocal.isEmpty();
    }

    public String getRootUrl()   { return rootUrl; }
    public String getRootLocal() { return rootLocal; }

    // =====================================================================
    // URL → локальный путь
    // =====================================================================

    public String urlToLocal(String url) {
        if (url == null || url.isEmpty() || !isConfigured()) return null;

        String urlNorm = url.replace('\\', '/');
        if (urlNorm.startsWith(rootUrl)) {
            String tail = urlNorm.substring(rootUrl.length());
            if (tail.startsWith("/")) tail = tail.substring(1);
            try {
                tail = java.net.URLDecoder.decode(tail, "UTF-8");
            } catch (Exception ignored) {}
            return combineLocal(rootLocal, tail);
        }

        try {
            URL u = URI.create(urlNorm).toURL();
            String path = u.getPath();
            if (path == null) return null;

            URL rootU = URI.create(rootUrl + "/").toURL();
            String rootPath = rootU.getPath();
            if (rootPath == null) return null;
            if (!rootPath.endsWith("/")) rootPath = rootPath + "/";
            if (!path.startsWith(rootPath)) return null;

            String tail = path.substring(rootPath.length());
            try { tail = java.net.URLDecoder.decode(tail, "UTF-8"); } catch (Exception ignored) {}
            return combineLocal(rootLocal, tail);
        } catch (Exception e) {
            return null;
        }
    }

    // =====================================================================
    // Локальный путь → URL
    // =====================================================================

    public String localToUrl(String localPath) {
        if (localPath == null || localPath.isEmpty() || !isConfigured()) return null;

        String pathNorm = localPath.replace('\\', '/');
        String rootNorm = rootLocal.replace('\\', '/');

        boolean starts = pathNorm.startsWith(rootNorm);
        if (!starts && isWindowsDrive(rootNorm) && isWindowsDrive(pathNorm)) {
            String a = pathNorm.length() >= 2 ? pathNorm.substring(0, 2).toLowerCase() : pathNorm;
            String b = rootNorm.length() >= 2 ? rootNorm.substring(0, 2).toLowerCase() : rootNorm;
            if (a.equals(b) && pathNorm.substring(2).startsWith(rootNorm.substring(2))) {
                starts = true;
            }
        }
        if (!starts) return null;

        String tail = pathNorm.substring(rootNorm.length());
        if (tail.startsWith("/")) tail = tail.substring(1);

        String encodedTail = encodePathSegments(tail);
        return rootUrl + "/" + encodedTail;
    }

    // =====================================================================
    // Что записать в panorama_url при сохранении HotSpot
    // =====================================================================

    public String resolveForSaving(String localOrUrl, boolean useRelative) {
        if (localOrUrl == null || localOrUrl.isEmpty()) return "";

        if (isHttpUrl(localOrUrl)) {
            if (!useRelative) return localOrUrl;
            if (!isConfigured()) return localOrUrl;
            String local = urlToLocal(localOrUrl);
            if (local == null) return localOrUrl;
            return relativeFromLocal(local);
        }

        if (useRelative) {
            return relativeFromLocal(localOrUrl);
        }
        String url = localToUrl(localOrUrl);
        return url != null ? url : localOrUrl;
    }

    public String relativeFromLocal(String localPath) {
        if (localPath == null || localPath.isEmpty() || !isConfigured()) return localPath;
        String pathNorm = localPath.replace('\\', '/');
        String rootNorm = rootLocal.replace('\\', '/');
        if (!pathNorm.startsWith(rootNorm)) return localPath;
        String tail = pathNorm.substring(rootNorm.length());
        if (tail.startsWith("/")) tail = tail.substring(1);
        return tail;
    }

    // =====================================================================
    // Утилиты
    // =====================================================================

    public static boolean isHttpUrl(String s) {
        if (s == null) return false;
        try {
            URI u = URI.create(s);
            String sc = u.getScheme();
            return sc != null && (sc.equalsIgnoreCase("http") || sc.equalsIgnoreCase("https"));
        } catch (Exception e) {
            return false;
        }
    }

    private static String normalizeUrlPrefix(String s) {
        if (s == null) return "";
        s = s.trim().replace('\\', '/');
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String normalizeLocalPrefix(String s) {
        if (s == null) return "";
        s = s.trim().replace('\\', '/');
        while (s.endsWith("/") && s.length() > 1) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String combineLocal(String root, String tail) {
        if (tail == null) tail = "";
        if (tail.startsWith("/")) tail = tail.substring(1);
        if (tail.isEmpty()) return root.replace('/', File.separatorChar);
        return (root + "/" + tail).replace('/', File.separatorChar);
    }

    private static boolean isWindowsDrive(String s) {
        return s.length() >= 2 && s.charAt(1) == ':' && Character.isLetter(s.charAt(0));
    }

    private static String encodePathSegments(String path) {
        String[] parts = path.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            try {
                sb.append(java.net.URLEncoder.encode(parts[i], "UTF-8").replace("+", "%20"));
            } catch (Exception e) {
                sb.append(parts[i]);
            }
        }
        return sb.toString();
    }
}