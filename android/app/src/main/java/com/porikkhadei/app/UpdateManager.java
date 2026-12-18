package com.porikkhadei.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public class UpdateManager {

    private static final String[] VERSION_ENDPOINTS = new String[] {
            "https://raw.githubusercontent.com/N47MUL/porikkha-dei/main/version.json",
            "https://porikkha-dei.vercel.app/version.json"
    };

    private static final String DEFAULT_APK_URL =
            "https://github.com/N47MUL/porikkha-dei/releases/latest/download/porikkha-dei.apk";

    private final Activity activity;
    private File pendingApkFile;
    private boolean checkedThisSession = false;

    public UpdateManager(Activity activity) {
        this.activity = activity;
    }

    public void checkForUpdate() {
        if (checkedThisSession) {
            return;
        }
        checkedThisSession = true;

        new Thread(() -> {
            try {
                JSONObject remote = fetchVersionJson();
                if (remote == null) {
                    return;
                }

                long remoteVersionCode = remote.optLong("versionCode", -1);
                String remoteVersionName = remote.optString("versionName", "").trim();
                String apkUrl = remote.optString("apkUrl", DEFAULT_APK_URL).trim();
                String releaseNotes = remote.optString("releaseNotes", "").trim();

                if (apkUrl.isEmpty()) {
                    apkUrl = DEFAULT_APK_URL;
                }

                long localVersionCode = getInstalledVersionCode();
                String localVersionName = getInstalledVersionName();

                if (remoteVersionCode > localVersionCode) {
                    final String finalVersionName = remoteVersionName.isEmpty()
                            ? String.valueOf(remoteVersionCode)
                            : remoteVersionName;
                    final String finalApkUrl = apkUrl;
                    final String finalNotes = releaseNotes;
                    activity.runOnUiThread(() -> showUpdatePrompt(
                            localVersionName,
                            finalVersionName,
                            finalNotes,
                            finalApkUrl
                    ));
                }
            } catch (Exception ignored) {
                // Silent failure when offline or unreachable
            }
        }).start();
    }

    public void resumePendingInstallIfAllowed() {
        if (pendingApkFile != null && pendingApkFile.exists()) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || activity.getPackageManager().canRequestPackageInstalls()) {
                File fileToInstall = pendingApkFile;
                pendingApkFile = null;
                launchApkInstaller(fileToInstall);
            }
        }
    }

    private long getInstalledVersionCode() throws Exception {
        PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return info.getLongVersionCode();
        }
        return info.versionCode;
    }

    private String getInstalledVersionName() {
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "1.0.0";
        } catch (Exception e) {
            return "1.0.0";
        }
    }

    private JSONObject fetchVersionJson() {
        String cacheBuster = "?t=" + System.currentTimeMillis();
        for (String endpoint : VERSION_ENDPOINTS) {
            HttpURLConnection conn = null;
            try {
                conn = openConnectionFollowingRedirects(endpoint + cacheBuster, 8000);
                if (conn.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                    }
                    return new JSONObject(sb.toString());
                }
            } catch (Exception ignored) {
                // Try fallback endpoint
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }
        return null;
    }

    private void showUpdatePrompt(
            String currentVersion,
            String latestVersion,
            String releaseNotes,
            String apkUrl
    ) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        StringBuilder message = new StringBuilder();
        message.append("A new version of Porikkha Dei (v")
                .append(latestVersion)
                .append(") is available.\n\nCurrent version: v")
                .append(currentVersion);
        if (!releaseNotes.isEmpty()) {
            message.append("\n\nWhat's new:\n").append(releaseNotes);
        }

        new AlertDialog.Builder(activity)
                .setTitle("Update Available")
                .setMessage(message.toString())
                .setNegativeButton("Not Now", (dialog, which) -> dialog.dismiss())
                .setPositiveButton("Update Now", (dialog, which) ->
                        downloadAndInstallUpdate(apkUrl, latestVersion))
                .setCancelable(true)
                .show();
    }

    private void downloadAndInstallUpdate(String apkUrl, String latestVersion) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        int pad = dp(20);
        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, dp(16), pad, dp(8));

        TextView statusText = new TextView(activity);
        statusText.setText("Downloading Porikkha Dei v" + latestVersion + "...");
        container.addView(statusText);

        ProgressBar progressBar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setMax(100);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        pbParams.topMargin = dp(12);
        container.addView(progressBar, pbParams);

        AtomicBoolean cancelled = new AtomicBoolean(false);

        AlertDialog progressDialog = new AlertDialog.Builder(activity)
                .setTitle("Downloading Update")
                .setView(container)
                .setCancelable(false)
                .setNegativeButton("Cancel", (dialog, which) -> cancelled.set(true))
                .create();
        progressDialog.show();

        new Thread(() -> {
            HttpURLConnection conn = null;
            File outFile = null;
            try {
                conn = openConnectionFollowingRedirects(apkUrl, 20000);
                int status = conn.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) {
                    throw new IOException("HTTP " + status);
                }

                int totalBytes = conn.getContentLength();
                File updatesDir = new File(activity.getCacheDir(), "updates");
                if (!updatesDir.exists() && !updatesDir.mkdirs()) {
                    throw new IOException("Failed to create cache directory");
                }
                outFile = new File(updatesDir, "porikkha-dei-update.apk");
                if (outFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                }

                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream out = new FileOutputStream(outFile)) {
                    byte[] buffer = new byte[8192];
                    long downloaded = 0;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        if (cancelled.get()) {
                            //noinspection ResultOfMethodCallIgnored
                            outFile.delete();
                            activity.runOnUiThread(progressDialog::dismiss);
                            return;
                        }
                        out.write(buffer, 0, read);
                        downloaded += read;

                        if (totalBytes > 0) {
                            final int percent = (int) Math.min(100, (downloaded * 100L) / totalBytes);
                            activity.runOnUiThread(() -> {
                                progressBar.setIndeterminate(false);
                                progressBar.setProgress(percent);
                                statusText.setText("Downloading Porikkha Dei v" + latestVersion + "... " + percent + "%");
                            });
                        }
                    }
                    out.flush();
                }

                final File downloadedApk = outFile;
                activity.runOnUiThread(() -> {
                    progressDialog.dismiss();
                    installDownloadedApk(downloadedApk);
                });
            } catch (Exception e) {
                if (outFile != null && outFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                }
                activity.runOnUiThread(() -> {
                    progressDialog.dismiss();
                    if (!cancelled.get()) {
                        showDownloadErrorDialog(apkUrl, latestVersion);
                    }
                });
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }).start();
    }

    private void showDownloadErrorDialog(String apkUrl, String latestVersion) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(activity)
                .setTitle("Download Failed")
                .setMessage("Could not download the latest APK right now. Check your internet connection or open the download link in your browser.")
                .setNegativeButton("Not Now", (d, w) -> d.dismiss())
                .setNeutralButton("Open in Browser", (d, w) -> {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl));
                    activity.startActivity(browserIntent);
                })
                .setPositiveButton("Retry", (d, w) -> downloadAndInstallUpdate(apkUrl, latestVersion))
                .show();
    }

    private void installDownloadedApk(File apkFile) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            pendingApkFile = apkFile;
            new AlertDialog.Builder(activity)
                    .setTitle("Allow App Updates")
                    .setMessage("To install the update, allow \"Install unknown apps\" for Porikkha Dei in Settings, then press Back to continue.")
                    .setNegativeButton("Not Now", (d, w) -> {
                        pendingApkFile = null;
                        d.dismiss();
                    })
                    .setPositiveButton("Open Settings", (d, w) -> {
                        Intent settingsIntent = new Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + activity.getPackageName())
                        );
                        activity.startActivity(settingsIntent);
                    })
                    .show();
            return;
        }

        launchApkInstaller(apkFile);
    }

    private void launchApkInstaller(File apkFile) {
        Uri apkUri = FileProvider.getUriForFile(
                activity,
                activity.getPackageName() + ".fileprovider",
                apkFile
        );
        Intent installIntent = new Intent(Intent.ACTION_VIEW);
        installIntent.setDataAndType(apkUri, "application/vnd.android.package-archive");
        installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(installIntent);
    }

    private HttpURLConnection openConnectionFollowingRedirects(String urlString, int timeoutMs) throws IOException {
        String currentUrl = urlString;
        for (int hops = 0; hops < 6; hops++) {
            URL url = new URL(currentUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent", "PorikkhaDeiApp");
            conn.setRequestProperty("Cache-Control", "no-cache");

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Redirect without Location header");
                }
                currentUrl = new URL(url, location).toString();
            } else {
                return conn;
            }
        }
        throw new IOException("Too many redirects");
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
