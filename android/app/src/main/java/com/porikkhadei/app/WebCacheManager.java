package com.porikkhadei.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class WebCacheManager {

    private static final String BASE_URL = "https://porikkha-dei.vercel.app";
    private static final String PREFS_NAME = "porikkha_web_cache_prefs";
    private static final String KEY_APP_VERSION_CODE = "cached_app_version_code";
    private static final String[] CORE_FILES = new String[] {
            "index.html",
            "styles.css",
            "script.js"
    };

    private static final Map<String, String> MIME_TYPES;
    static {
        Map<String, String> m = new HashMap<>();
        m.put("index.html", "text/html");
        m.put("styles.css", "text/css");
        m.put("script.js", "application/javascript");
        MIME_TYPES = Collections.unmodifiableMap(m);
    }

    private final Context appContext;
    private final File cacheDir;
    private final Object lock = new Object();

    public WebCacheManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.cacheDir = new File(appContext.getFilesDir(), "web_cache");
        ensureSeededFromAssets();
    }

    private void ensureSeededFromAssets() {
        synchronized (lock) {
            if (!cacheDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                cacheDir.mkdirs();
            }

            long currentVersion = getInstalledVersionCode();
            SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            long cachedVersion = prefs.getLong(KEY_APP_VERSION_CODE, -1L);
            boolean forceReseed = cachedVersion != currentVersion;

            for (String fileName : CORE_FILES) {
                File target = new File(cacheDir, fileName);
                if (forceReseed || !target.exists() || target.length() == 0) {
                    copyAssetToCache(fileName, target);
                }
            }

            if (forceReseed) {
                prefs.edit().putLong(KEY_APP_VERSION_CODE, currentVersion).apply();
            }
        }
    }

    private void copyAssetToCache(String assetName, File target) {
        File tmp = new File(cacheDir, assetName + ".tmp");
        try (InputStream in = appContext.getAssets().open(assetName);
             FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            out.flush();
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.renameTo(target);
        } catch (IOException ignored) {
            if (tmp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    public WebResourceResponse interceptRequest(Uri uri) {
        if (uri == null) {
            return null;
        }
        String host = uri.getHost();
        if (host == null || (!host.equals("porikkha-dei.vercel.app")
                && !host.equals("porikkha-dei-n47mul.vercel.app"))) {
            return null;
        }

        String path = uri.getPath();
        String fileName;
        if (path == null || path.isEmpty() || path.equals("/") || path.equals("/index.html")) {
            fileName = "index.html";
        } else if (path.equals("/styles.css")) {
            fileName = "styles.css";
        } else if (path.equals("/script.js")) {
            fileName = "script.js";
        } else {
            return null;
        }

        String mime = MIME_TYPES.get(fileName);
        if (mime == null) {
            return null;
        }

        try {
            InputStream stream = openCachedStream(fileName);
            if (stream == null) {
                return null;
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-cache");
            headers.put("X-Porikkha-Cache", "HIT");
            return new WebResourceResponse(mime, "UTF-8", 200, "OK", headers, stream);
        } catch (IOException e) {
            return null;
        }
    }

    private InputStream openCachedStream(String fileName) throws IOException {
        synchronized (lock) {
            File cached = new File(cacheDir, fileName);
            if (cached.exists() && cached.length() > 0) {
                return new FileInputStream(cached);
            }
        }
        return appContext.getAssets().open(fileName);
    }

    public void refreshCacheInBackground() {
        new Thread(() -> {
            for (String fileName : CORE_FILES) {
                String remotePath = fileName.equals("index.html") ? "/" : ("/" + fileName);
                fetchAndUpdateFile(BASE_URL + remotePath, fileName);
            }
        }).start();
    }

    private void fetchAndUpdateFile(String urlString, String fileName) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlString);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "PorikkhaDeiApp");
            conn.setRequestProperty("Cache-Control", "no-cache");

            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return;
            }

            byte[] remoteBytes = readAllBytes(conn.getInputStream());
            if (remoteBytes.length == 0) {
                return;
            }

            // Basic sanity check so an error/redirect page never overwrites cached assets
            if (fileName.equals("index.html")) {
                String preview = new String(remoteBytes, 0, Math.min(remoteBytes.length, 512));
                if (!preview.toLowerCase().contains("<!doctype html") && !preview.toLowerCase().contains("<html")) {
                    return;
                }
            }

            synchronized (lock) {
                File target = new File(cacheDir, fileName);
                if (target.exists() && Arrays.equals(sha256(readFileBytes(target)), sha256(remoteBytes))) {
                    return;
                }
                File tmp = new File(cacheDir, fileName + ".tmp");
                try (FileOutputStream out = new FileOutputStream(tmp)) {
                    out.write(remoteBytes);
                    out.flush();
                }
                if (target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(target);
            }
        } catch (Exception ignored) {
            // Keep existing cached copy when offline or unreachable
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private byte[] readAllBytes(InputStream in) throws IOException {
        try (InputStream input = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = input.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private byte[] readFileBytes(File file) throws IOException {
        return readAllBytes(new FileInputStream(file));
    }

    private byte[] sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(data);
        } catch (Exception e) {
            return data;
        }
    }

    private long getInstalledVersionCode() {
        try {
            PackageInfo info = appContext.getPackageManager().getPackageInfo(appContext.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (Exception e) {
            return 1L;
        }
    }
}
