// SPDX-License-Identifier: MIT
package net.gsantner.markor.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

final class UpdateApk {
    static final long MAX_APK_BYTES = 100L * 1024 * 1024;

    private UpdateApk() { }

    static File download(Context context, AppUpdates.Release release)
            throws IOException, PackageManager.NameNotFoundException {
        if (release.size <= 0 || release.size > MAX_APK_BYTES
                || !release.digest.matches("sha256:[0-9a-f]{64}")) {
            throw new IOException("Invalid APK size or digest");
        }
        File cache = new File(context.getCacheDir(), "updates");
        if (!cache.isDirectory() && !cache.mkdirs()) {
            throw new IOException("Could not create the update cache");
        }
        File[] expired = cache.listFiles(file -> System.currentTimeMillis() - file.lastModified()
                > TimeUnit.DAYS.toMillis(1));
        if (expired != null) {
            for (File file : expired) {
                file.delete();
            }
        }
        File apk = File.createTempFile("markor-update-", ".apk", cache);
        boolean verified = false;
        try {
            transfer(release, apk);
            checkPackage(context, release, apk);
            verified = true;
            return apk;
        } finally {
            if (!verified) {
                apk.delete();
            }
        }
    }

    private static void transfer(AppUpdates.Release release, File apk) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("Could not check APK digest", error);
        }

        HttpsURLConnection connection = (HttpsURLConnection) new URL(release.apkUrl).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(15000);
        try {
            try (DigestInputStream stream = new DigestInputStream(connection.getInputStream(), digest);
                    FileOutputStream output = new FileOutputStream(apk)) {
                byte[] chunk = new byte[65536];
                long size = 0;
                int read;
                while ((read = stream.read(chunk)) != -1) {
                    size += read;
                    if (size > release.size) {
                        throw new IOException("APK is larger than the release asset");
                    }
                    output.write(chunk, 0, read);
                }
                if (size != release.size) {
                    throw new IOException("APK download is incomplete");
                }
            }
        } finally {
            connection.disconnect();
        }
        byte[] expected = new byte[32];
        for (int i = 0; i < expected.length; i++) {
            int start = "sha256:".length() + i * 2;
            expected[i] = (byte) Integer.parseInt(release.digest.substring(start, start + 2), 16);
        }
        if (!MessageDigest.isEqual(expected, digest.digest())) {
            throw new IOException("APK digest does not match the release asset");
        }
    }

    private static void checkPackage(Context context, AppUpdates.Release release, File apk)
            throws IOException, PackageManager.NameNotFoundException {
        PackageManager manager = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo installed = manager.getPackageInfo(context.getPackageName(), flags);
        PackageInfo downloaded = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (downloaded == null || !installed.packageName.equals(downloaded.packageName)
                || downloaded.versionCode <= installed.versionCode || downloaded.versionCode != release.versionCode
                || !sameSigners(installed, downloaded)) {
            throw new IOException("APK is not a signed update for the installed app");
        }
    }

    private static boolean sameSigners(PackageInfo installed, PackageInfo downloaded) {
        Signature[] expected = signers(installed);
        Signature[] actual = signers(downloaded);
        return expected != null && expected.length > 0 && Arrays.equals(expected, actual);
    }

    private static Signature[] signers(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        }
        return info.signatures;
    }
}
