// SPDX-License-Identifier: MIT
package net.gsantner.markor.update;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.preference.Preference;
import net.gsantner.markor.R;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class AppUpdates {
    private static final String REPOSITORY = "JakeHPark/markor-translucent-widget";
    private static final String LAST_CHECK = "lastCheck";
    private static final long CHECK_INTERVAL = TimeUnit.DAYS.toMillis(1);
    private static final Pattern RELEASE_TAG = Pattern.compile(
            "markor-([0-9a-f]{40})(?:-rebuild-[0-9]+-[0-9]+)?");
    private static final Pattern APK_NAME = Pattern.compile(
            "markor-translucent-widget-([0-9]{1,10})-([0-9a-f]{12})[.]apk");
    private final Activity activity;
    private Preference checkPreference;
    private final SharedPreferences preferences;
    private boolean resumed;
    private boolean busy;
    private boolean waitingForInstallPermission;
    private File readyApk;
    private Runnable pendingResult;

    public AppUpdates(Activity activity) {
        this.activity = activity;
        preferences = activity.getSharedPreferences("markor_fork_updates", Activity.MODE_PRIVATE);
    }

    public void bindCheckPreference(Preference preference) {
        checkPreference = preference;
        preference.setEnabled(!busy);
        preference.setOnPreferenceClickListener(clicked -> {
            check(true);
            return true;
        });
    }

    private boolean isAutomatic() {
        return activity.getSharedPreferences("app", Activity.MODE_PRIVATE)
                .getBoolean(activity.getString(R.string.markor_update_automatic_key), true);
    }

    private void setCheckEnabled(boolean enabled) {
        if (checkPreference != null) {
            checkPreference.setEnabled(enabled);
        }
    }

    public void onResume(boolean automaticCheck) {
        resumed = true;
        if (readyApk != null) {
            requestInstall();
        } else if (pendingResult != null) {
            Runnable result = pendingResult;
            pendingResult = null;
            result.run();
        } else if (automaticCheck) {
            check(false);
        }
    }

    public void onPause() {
        resumed = false;
    }

    private void check(boolean manual) {
        long elapsed = System.currentTimeMillis() - preferences.getLong(LAST_CHECK, 0);
        if (busy || !resumed || (!manual && (!isAutomatic()
                || (elapsed >= 0 && elapsed < CHECK_INTERVAL)))) {
            return;
        }
        busy = true;
        setCheckEnabled(false);
        new Thread(() -> {
            try {
                PackageInfo installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
                Release update = findUpdate(installed.versionCode);
                activity.runOnUiThread(() -> complete(manual, update, false));
            } catch (IOException | JSONException | PackageManager.NameNotFoundException error) {
                activity.runOnUiThread(() -> complete(manual, null, true));
            }
        }, "github-update-check").start();
    }

    private void complete(boolean manual, Release update, boolean failed) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!resumed) {
            pendingResult = () -> complete(manual, update, failed);
            return;
        }
        busy = false;
        setCheckEnabled(true);
        preferences.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply();
        if (!manual && !isAutomatic()) {
            return;
        }
        if (update != null) {
            AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.markor_update_available, update.title))
                    .setPositiveButton(R.string.markor_update_download, (window, button) -> download(update))
                    .setNegativeButton(android.R.string.cancel, null);
            if (!update.changelog.trim().isEmpty()) {
                dialog.setMessage(update.changelog);
            }
            dialog.show();
        } else if (manual) {
            Toast.makeText(activity, failed ? R.string.markor_update_check_failed : R.string.markor_update_not_available,
                    Toast.LENGTH_LONG).show();
        }
    }

    private void download(Release release) {
        busy = true;
        setCheckEnabled(false);
        Toast.makeText(activity, R.string.markor_update_downloading, Toast.LENGTH_SHORT).show();
        Context context = activity.getApplicationContext();
        new Thread(() -> {
            File apk;
            try {
                apk = UpdateApk.download(context, release);
            } catch (IOException | PackageManager.NameNotFoundException | SecurityException error) {
                apk = null;
            }
            File result = apk;
            activity.runOnUiThread(() -> downloadFinished(result));
        }, "github-update-download").start();
    }

    private void downloadFinished(File apk) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            if (apk != null) {
                apk.delete();
            }
            return;
        }
        if (apk == null) {
            if (resumed) {
                finishDownload(R.string.markor_update_download_failed);
            } else {
                pendingResult = () -> finishDownload(R.string.markor_update_download_failed);
            }
            return;
        }
        readyApk = apk;
        if (resumed) {
            requestInstall();
        }
    }

    private void requestInstall() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !activity.getPackageManager().canRequestPackageInstalls()) {
                if (waitingForInstallPermission) {
                    finishDownload(R.string.markor_update_install_not_allowed);
                    return;
                }
                waitingForInstallPermission = true;
                Toast.makeText(activity, R.string.markor_update_allow_installs, Toast.LENGTH_LONG).show();
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.fromParts("package", activity.getPackageName(), null)));
                return;
            }
            Uri apkUri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".markor_fork_updates", readyApk);
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(apkUri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            finishDownload(0);
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            finishDownload(R.string.markor_update_install_failed);
        }
    }

    private void finishDownload(int error) {
        if (error != 0) {
            if (readyApk != null) {
                readyApk.delete();
            }
            Toast.makeText(activity, error, Toast.LENGTH_LONG).show();
        }
        readyApk = null;
        waitingForInstallPermission = false;
        busy = false;
        setCheckEnabled(true);
    }

    private static Release findUpdate(int installedVersion) throws IOException, JSONException {
        URL url = new URL("https://api.github.com/repos/" + REPOSITORY + "/releases?per_page=30");
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(10000);
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        connection.setRequestProperty("X-GitHub-Api-Version", "2026-03-10");
        connection.setRequestProperty("User-Agent", "Markor-Translucent-Widget");
        try {
            int response = connection.getResponseCode();
            if (response == HttpURLConnection.HTTP_NOT_FOUND) {
                return null;
            }
            if (response != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub returned HTTP " + response);
            }
            try (InputStreamReader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
                StringBuilder body = new StringBuilder();
                char[] chunk = new char[4096];
                int read;
                while ((read = reader.read(chunk)) != -1) {
                    body.append(chunk, 0, read);
                    if (body.length() > 1024 * 1024) {
                        throw new IOException("GitHub release response is too large");
                    }
                }
                return parseUpdate(installedVersion, new JSONArray(body.toString()));
            }
        } finally {
            connection.disconnect();
        }
    }

    static Release parseUpdate(int installedVersion, JSONArray releases) throws JSONException {
        Release newest = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            String tag = release.optString("tag_name");
            Matcher tagMatch = RELEASE_TAG.matcher(tag);
            if (release.optBoolean("draft") || !tagMatch.matches()) {
                continue;
            }
            String commit = tagMatch.group(1);
            JSONArray assets = release.getJSONArray("assets");
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                String name = asset.optString("name");
                Matcher assetMatch = APK_NAME.matcher(name);
                if (!assetMatch.matches() || !commit.startsWith(assetMatch.group(2))) {
                    continue;
                }
                long version = Long.parseLong(assetMatch.group(1));
                if (version > Integer.MAX_VALUE || version <= installedVersion
                        || (newest != null && version <= newest.versionCode)) {
                    continue;
                }
                String url = "https://github.com/" + REPOSITORY + "/releases/download/" + tag + "/" + name;
                String digest = asset.optString("digest");
                long size = asset.optLong("size");
                if (!url.equalsIgnoreCase(asset.optString("browser_download_url"))
                        || !digest.matches("sha256:[0-9a-f]{64}") || size <= 0 || size > UpdateApk.MAX_APK_BYTES) {
                    continue;
                }
                newest = new Release((int) version, release.optString("name", tag), url,
                        release.isNull("body") ? "" : release.optString("body"), size, digest);
            }
        }
        return newest;
    }

    static final class Release {
        final int versionCode;
        final String title;
        final String apkUrl;
        final String changelog;
        final long size;
        final String digest;

        Release(int versionCode, String title, String apkUrl, String changelog, long size, String digest) {
            this.versionCode = versionCode;
            this.title = title;
            this.apkUrl = apkUrl;
            this.changelog = changelog;
            this.size = size;
            this.digest = digest;
        }
    }
}
