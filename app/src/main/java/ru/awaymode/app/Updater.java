package ru.awaymode.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Checks GitHub Releases, downloads the APK and hands it to Android's package installer. */
final class Updater {
    static final class Release {
        final String tag;
        final String apkUrl;
        final String apkName;

        Release(String tag, String apkUrl, String apkName) {
            this.tag = tag;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
        }
    }

    interface Progress { void onProgress(int percent); }

    private static final String USER_AGENT = "AwayMode-Android/" + BuildConfig.VERSION_NAME;

    private Updater() {}

    static String repoUrl() {
        return "https://github.com/" + BuildConfig.GITHUB_REPO;
    }

    /** Must be called off the main thread. */
    static Release fetchLatest() throws IOException {
        try {
            return fromApi();
        } catch (Exception apiError) {
            // The anonymous API is limited to 60 requests/hour per IP; fall back to the web redirect.
            try {
                return fromWebRedirect();
            } catch (IOException webError) {
                throw new IOException("GitHub недоступен: " + apiError.getMessage(), webError);
            }
        }
    }

    private static Release fromApi() throws Exception {
        HttpURLConnection c = open("https://api.github.com/repos/" + BuildConfig.GITHUB_REPO + "/releases/latest");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            if (c.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + c.getResponseCode());
            JSONObject release;
            try (InputStream in = c.getInputStream()) {
                release = new JSONObject(new String(readAll(in), StandardCharsets.UTF_8));
            }
            String tag = release.optString("tag_name", "");
            JSONArray assets = release.optJSONArray("assets");
            if (assets != null) for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                String name = asset == null ? "" : asset.optString("name", "");
                if (name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    return new Release(tag, asset.optString("browser_download_url"), name);
                }
            }
            throw new IOException("в релизе " + tag + " нет APK");
        } finally {
            c.disconnect();
        }
    }

    private static Release fromWebRedirect() throws IOException {
        HttpURLConnection c = open(repoUrl() + "/releases/latest");
        c.setInstanceFollowRedirects(false);
        try {
            String location = c.getHeaderField("Location");
            int marker = location == null ? -1 : location.indexOf("/releases/tag/");
            if (marker < 0) throw new IOException("не удалось определить последний релиз (HTTP " + c.getResponseCode() + ")");
            String tag = URLDecoder.decode(location.substring(marker + "/releases/tag/".length()), "UTF-8");
            String name = "awaymode-" + tag + ".apk";
            return new Release(tag, repoUrl() + "/releases/download/" + tag + "/" + name, name);
        } finally {
            c.disconnect();
        }
    }

    static boolean isNewer(String tag) {
        return tag != null && !tag.isEmpty() && compareVersions(tag, BuildConfig.VERSION_NAME) > 0;
    }

    /** Must be called off the main thread. */
    static File download(Context context, Release release, Progress progress) throws IOException {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("нет доступа к кэшу");
        File target = new File(dir, release.apkName.replaceAll("[^A-Za-z0-9._-]", "_"));
        File partial = new File(dir, target.getName() + ".part");
        HttpURLConnection c = open(release.apkUrl);
        c.setReadTimeout(30000);
        try {
            if (c.getResponseCode() != HttpURLConnection.HTTP_OK) throw new IOException("скачивание: HTTP " + c.getResponseCode());
            long total = c.getContentLengthLong();
            long done = 0;
            int lastPercent = -1;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(partial)) {
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    done += n;
                    if (total > 0 && progress != null) {
                        int percent = (int) (done * 100 / total);
                        if (percent != lastPercent) { lastPercent = percent; progress.onProgress(percent); }
                    }
                }
            }
            if (total > 0 && done != total) throw new IOException("файл скачан не полностью");
        } finally {
            c.disconnect();
        }
        if (target.exists() && !target.delete()) throw new IOException("не удалось заменить старый файл");
        if (!partial.renameTo(target)) throw new IOException("не удалось сохранить APK");
        return target;
    }

    /** Must be called off the main thread. Android then asks the user to confirm. */
    static void install(Context context, File apk) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int sessionId = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(sessionId)) {
            try (InputStream in = new FileInputStream(apk);
                 OutputStream out = session.openWrite("base.apk", 0, apk.length())) {
                copy(in, out);
                session.fsync(out);
            }
            Intent callback = new Intent(context, InstallStatusReceiver.class).setAction(InstallStatusReceiver.ACTION);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pending = PendingIntent.getBroadcast(context, sessionId, callback, flags);
            session.commit(pending.getIntentSender());
        } catch (IOException | RuntimeException e) {
            try { installer.abandonSession(sessionId); } catch (RuntimeException ignored) {}
            throw e;
        }
    }

    static void clearDownloads(Context context) {
        File[] files = new File(context.getCacheDir(), "updates").listFiles();
        if (files != null) for (File f : files) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    static int compareVersions(String first, String second) {
        String[] a = first.replaceFirst("^[^0-9]*", "").split("\\.");
        String[] b = second.replaceFirst("^[^0-9]*", "").split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? part(a[i]) : 0;
            int y = i < b.length ? part(b[i]) : 0;
            if (x != y) return Integer.compare(x, y);
        }
        return 0;
    }

    private static int part(String value) {
        try { return Integer.parseInt(value.replaceAll("[^0-9].*$", "")); }
        catch (NumberFormatException e) { return 0; }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", USER_AGENT);
        return c;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy(in, out);
        return out.toByteArray();
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[32768];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
    }
}
