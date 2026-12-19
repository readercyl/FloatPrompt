package com.readercyl.floatprompt;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 应用内升级：读 GitHub Release 最新版、下载 APK 到缓存并校验包名/签名/版本号。 */
public final class UpdateChecker {

    public static final String REPO = "readercyl/FloatPrompt";
    private static final String TAG = "FloatPrompt";
    private static final String RELEASES_URL = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class UpdateInfo {
        public final String versionName;
        public final String downloadUrl;
        public final String notes;
        public final String assetName;

        UpdateInfo(String versionName, String downloadUrl, String notes, String assetName) {
            this.versionName = versionName;
            this.downloadUrl = downloadUrl;
            this.notes = notes;
            this.assetName = assetName;
        }
    }

    public interface CheckCallback {
        /** info 非空表示有新版本；error 非空表示检查失败。结果在主线程回调。 */
        void onResult(UpdateInfo info, String error);
    }

    public interface ProgressCallback {
        void onProgress(int percent);
    }

    public interface DownloadCallback {
        void onDone(File apk, String error);
    }

    private UpdateChecker() {}

    public static String currentVersionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    private static int currentVersionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static int[] parseVersion(String v) {
        if (v == null) return new int[]{0};
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int cut = s.indexOf('-');
        if (cut >= 0) s = s.substring(0, cut);
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i].trim());
            } catch (Exception e) {
                out[i] = 0;
            }
        }
        return out;
    }

    static int compareVersions(int[] a, int[] b) {
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    public static boolean isNewer(String remote, String local) {
        return compareVersions(parseVersion(remote), parseVersion(local)) > 0;
    }

    public static void check(final Context context, final CheckCallback cb) {
        final Context app = context.getApplicationContext();
        POOL.execute(() -> {
            UpdateInfo info = null;
            String error = null;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(RELEASES_URL).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "FloatPrompt/" + currentVersionName(app));
                int code = conn.getResponseCode();
                if (code != 200) {
                    error = "更新服务返回 " + code;
                } else {
                    String body = readAll(conn.getInputStream());
                    JSONObject json = new JSONObject(body);
                    String tag = json.optString("tag_name", "");
                    String notes = json.optString("body", "");
                    String url = null;
                    String assetName = null;
                    JSONArray assets = json.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.getJSONObject(i);
                            String n = a.optString("name", "");
                            if (n.endsWith(".apk")) {
                                url = a.optString("browser_download_url", null);
                                assetName = n;
                                break;
                            }
                        }
                    }
                    if (tag.isEmpty() || url == null || url.isEmpty()) {
                        error = "未找到可下载的安装包";
                    } else {
                        String ver = (tag.startsWith("v") || tag.startsWith("V")) ? tag.substring(1) : tag;
                        if (isNewer(ver, currentVersionName(app))) {
                            info = new UpdateInfo(ver, url, notes, assetName);
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "check update failed", e);
                error = "检查更新失败，请检查网络后重试";
            } finally {
                if (conn != null) conn.disconnect();
            }
            final UpdateInfo finfo = info;
            final String ferr = error;
            MAIN.post(() -> cb.onResult(finfo, ferr));
        });
    }

    public static void download(final Context context, final UpdateInfo info,
                                final ProgressCallback progress, final DownloadCallback cb) {
        final Context app = context.getApplicationContext();
        POOL.execute(() -> {
            File apk = null;
            String error = null;
            HttpURLConnection conn = null;
            File tmp = null;
            try {
                File dir = new File(app.getCacheDir(), UpdateFileProvider.DIR);
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("mkdirs failed");
                clearDir(dir);
                tmp = new File(dir, info.assetName + ".part");
                apk = new File(dir, info.assetName);
                conn = (HttpURLConnection) new URL(info.downloadUrl).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(20000);
                conn.setRequestProperty("User-Agent", "FloatPrompt/" + currentVersionName(app));
                conn.setInstanceFollowRedirects(true);
                int code = conn.getResponseCode();
                if (code != 200) throw new IOException("HTTP " + code);
                long total = conn.getContentLengthLong();
                long written = 0L;
                int lastPercent = -1;
                byte[] buf = new byte[8192];
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        written += n;
                        if (total > 0) {
                            int pct = (int) Math.min(100L, written * 100L / total);
                            if (pct != lastPercent) {
                                lastPercent = pct;
                                final int fp = pct;
                                MAIN.post(() -> progress.onProgress(fp));
                            }
                        }
                    }
                }
                if (total > 0 && written != total) throw new IOException("文件不完整");
                String verifyError = verifyApk(app, tmp);
                if (verifyError != null) throw new IOException(verifyError);
                if (apk.exists()) apk.delete();
                if (!tmp.renameTo(apk)) throw new IOException("保存安装包失败");
                tmp = null;
            } catch (Exception e) {
                Log.w(TAG, "download update failed", e);
                error = e.getMessage() == null ? "下载失败，请重试" : e.getMessage();
                apk = null;
                if (tmp != null && tmp.exists()) tmp.delete();
            } finally {
                if (conn != null) conn.disconnect();
            }
            final File fapk = apk;
            final String ferr = error;
            MAIN.post(() -> cb.onDone(fapk, ferr));
        });
    }

    private static void clearDir(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isFile()) f.delete();
        }
    }

    /** 校验下载的 APK：包名一致、签名与当前安装一致、versionCode 高于当前。返回 null 表示通过。 */
    private static String verifyApk(Context c, File apk) {
        PackageManager pm = c.getPackageManager();
        try {
            int flag = Build.VERSION.SDK_INT >= 28
                    ? PackageManager.GET_SIGNING_CERTIFICATES
                    : PackageManager.GET_SIGNATURES;
            PackageInfo archive = pm.getPackageArchiveInfo(apk.getAbsolutePath(), flag);
            if (archive == null || !c.getPackageName().equals(archive.packageName)) {
                return "安装包无效";
            }
            if (archive.versionCode <= currentVersionCode(c)) {
                return "安装包版本不高于当前版本";
            }
            PackageInfo self = pm.getPackageInfo(c.getPackageName(), flag);
            byte[] a = firstSigner(archive);
            byte[] b = firstSigner(self);
            if (a == null || b == null || !Arrays.equals(a, b)) {
                return "安装包签名与当前应用不一致";
            }
            return null;
        } catch (Exception e) {
            Log.w(TAG, "verify apk failed", e);
            return "安装包校验失败";
        }
    }

    @SuppressWarnings("deprecation")
    private static byte[] firstSigner(PackageInfo pi) {
        Signature[] sigs = null;
        if (Build.VERSION.SDK_INT >= 28) {
            SigningInfo si = pi.signingInfo;
            if (si != null) sigs = si.getApkContentsSigners();
        }
        if ((sigs == null || sigs.length == 0)) {
            sigs = pi.signatures;
        }
        if (sigs == null || sigs.length == 0) return null;
        return sigs[0].toByteArray();
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream is = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
