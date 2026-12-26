package com.wechatglass;

import android.app.Activity;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * Checks the LSPosed public repo for a newer release. Optional releases are
 * announced with a toast on cold start; a release whose GitHub markdown
 * contains {@link #MANDATORY_MARKER} opens the forced update dialog instead.
 */
final class UpdateChecker {

    /** Official LSPosed module repo (owned by LSPosed, not the author). */
    private static final String API =
            "https://api.github.com/repos/Xposed-Modules-Repo/"
                    + "io.github.yingxingyswx_design.wechatglass/releases/latest";

    private static final String MANDATORY_MARKER = "此更新不可跳过";
    private static final String MANDATORY_MARKER_ALT = "此次更新不可跳过";

    private static Dialog mandatoryDialog;
    private static volatile boolean autoCheckedThisProcess;

    private UpdateChecker() {
    }

    /** Parsed release. */
    static final class Release {
        int code;
        String name;
        String notes;
        String pageUrl;
        String apkUrl;
    }

    interface Callback {
        void onResult(Release release);
    }

    /** Auto check once per app process ("cold start"), not on every resume. */
    static void maybeAutoCheck(final Activity activity) {
        if (autoCheckedThisProcess) {
            return;
        }
        autoCheckedThisProcess = true;
        check(activity, false);
    }

    /** Manual check from the settings button. */
    static void checkNow(final Activity activity) {
        check(activity, true);
    }

    /** About-page button: always report the result with a plain Android Toast. */
    static void checkNowToast(final Activity activity) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Release release = fetch();
                final boolean fetched = release != null;
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        if (!fetched) {
                            toast(activity, "检查更新失败：网络不可用或被系统限制");
                            return;
                        }
                        if (ModuleVersion.CODE >= release.code) {
                            toast(activity, "已经是最新版本");
                        } else {
                            toast(activity, "检测到新版本，可前往下载");
                        }
                    }
                });
            }
        }, "wxglass-update").start();
    }

    private static void check(final Activity activity, final boolean manual) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Release release = fetch();
                final boolean fetched = release != null;
                android.util.Log.i("WeChatGlassUpdate", "check result="
                        + (release == null ? "failed"
                        : release.name + " code=" + release.code));
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing()) {
                            return;
                        }
                        if (!fetched) {
                            if (manual) {
                                toast(activity, "检查更新失败：网络不可用或被系统限制");
                            }
                            return;
                        }
                        showIfNewer(activity, release, manual);
                    }
                });
            }
        }, "wxglass-update").start();
    }

    private static void showIfNewer(final Activity activity, final Release release,
                                    boolean manual) {
        if (release.code <= ModuleVersion.CODE) {
            toast(activity, "此版本已经是最新版本");
            return;
        }
        String rawNotes = release.notes == null ? "" : release.notes;
        boolean mandatory = rawNotes.contains(MANDATORY_MARKER)
                || rawNotes.contains(MANDATORY_MARKER_ALT);
        String notes = rawNotes.trim();
        if (notes.length() > 900) {
            notes = notes.substring(0, 900) + "…";
        }
        String message = "当前版本：" + ModuleVersion.NAME
                + "\n最新版本：" + release.name
                + (notes.isEmpty() ? "" : "\n\n" + notes);
        if (mandatory) {
            showMandatoryUpdate(activity, release, message);
            return;
        }
        // Optional updates are only announced with a toast, whether the check
        // came from a cold start or from the manual button. Never show a dialog.
        toast(activity, "发现新版本，可前往“关于”点击“下载最新包”更新");
    }

    /**
     * Mandatory releases cannot be skipped or dismissed; returning from the
     * download notification without installing the APK shows the dialog again.
     */
    private static void showMandatoryUpdate(final Activity activity, final Release release,
                                            final String message) {
        final Runnable[] show = new Runnable[1];
        show[0] = new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()
                        || ModuleVersion.CODE >= release.code
                        || (mandatoryDialog != null && mandatoryDialog.isShowing())) {
                    return;
                }
                final boolean[] downloadStarted = {false};
                final Runnable download = () -> {
                    if (downloadStarted[0]) {
                        toast(activity, "正在下载最新包…");
                        return;
                    }
                    downloadStarted[0] = startApkDownload(activity, release);
                };
                Dialog dialog;
                if (Miuix.enabled(activity)) {
                    dialog = MiuixDialogs.showMessage(
                            activity, "此更新修复恶性bug，不可跳过", message,
                            "下载最新包", download, null, null,
                            false, false, false);
                } else {
                    dialog = com.wechatglass.m3.M3EDialog.showMessage(
                            activity, "此更新修复恶性bug，不可跳过", message,
                            "下载最新包", download,
                            null, null, null, null, false, false);
                }
                mandatoryDialog = dialog;
                dialog.setCancelable(false);
                dialog.setCanceledOnTouchOutside(false);
                dialog.setOnDismissListener(d -> {
                    if (mandatoryDialog == dialog) {
                        mandatoryDialog = null;
                    }
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        new Handler(Looper.getMainLooper()).postDelayed(show[0], 300L);
                    }
                });
            }
        };
        show[0].run();
    }

    /** About page entry: fetch the latest release, then download its APK directly. */
    static void downloadLatest(final Activity activity) {
        toast(activity, "正在获取最新版本…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Release release = fetch();
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        if (release == null) {
                            toast(activity, "获取最新版本失败，请稍后重试");
                            return;
                        }
                        if (release.apkUrl == null || release.apkUrl.isEmpty()) {
                            toast(activity, "最新版本没有可下载的 APK");
                            return;
                        }
                        startApkDownload(activity, release);
                    }
                });
            }
        }, "wxglass-update-download").start();
    }

    /** Starts a direct APK download; never opens the browser or a release page. */
    private static boolean startApkDownload(Activity activity, Release release) {
        if (release == null || release.apkUrl == null || release.apkUrl.isEmpty()) {
            toast(activity, "最新版本没有可下载的 APK");
            return false;
        }
        // Let the default browser handle the direct APK URL. This is the
        // standard ACTION_VIEW path; Chrome decides to download from the
        // response headers/MIME type.
        try {
            Intent browser = new Intent(Intent.ACTION_VIEW,
                    Uri.parse(release.apkUrl));
            browser.addCategory(Intent.CATEGORY_BROWSABLE);
            activity.startActivity(browser);
            toast(activity, "正在浏览器中下载最新包");
            return true;
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlassUpdate", "browser download failed", throwable);
        }
        try {
            String fileName = Uri.parse(release.apkUrl).getLastPathSegment();
            if (fileName == null
                    || !fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                String tag = release.name == null || release.name.isEmpty()
                        ? "latest" : release.name;
                fileName = "wechat-glass-" + tag + ".apk";
            }
            DownloadManager manager = (DownloadManager) activity
                    .getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) {
                toast(activity, "系统下载服务不可用");
                return false;
            }
            DownloadManager.Request request =
                    new DownloadManager.Request(Uri.parse(release.apkUrl));
            request.setMimeType("application/vnd.android.package-archive");
            request.setTitle(fileName);
            request.setDescription("微信NewUI 最新包");
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setAllowedOverMetered(true);
            request.setAllowedOverRoaming(true);
            request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS, fileName);
            manager.enqueue(request);
            toast(activity, "已开始下载，请在通知栏查看：" + fileName);
            return true;
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlassUpdate", "download failed", throwable);
            toast(activity, "下载最新包失败");
            return false;
        }
    }

    private static void toast(Context context, String text) {
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show();
    }

    private static Release fetch() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(API);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", "WeChatNewUI-Updater");
            int responseCode = connection.getResponseCode();
            android.util.Log.i("WeChatGlassUpdate", "http=" + responseCode);
            if (responseCode != 200) {
                return null;
            }
            StringBuilder body = new StringBuilder();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), "UTF-8"));
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line);
            }
            reader.close();

            JSONObject json = new JSONObject(body.toString());
            Release release = new Release();
            release.name = json.optString("tag_name", "");
            release.notes = json.optString("body", "");
            release.pageUrl = json.optString("html_url", "");
            release.code = parseCode(release.name);

            JSONArray assets = json.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) {
                        continue;
                    }
                    String assetName = asset.optString("name", "");
                    if (assetName.endsWith(".apk")) {
                        release.apkUrl = asset.optString("browser_download_url", null);
                        break;
                    }
                }
            }
            return release;
        } catch (Throwable t) {
            android.util.Log.e("WeChatGlassUpdate",
                    "fetch failed: " + t.getClass().getName() + ": " + t.getMessage(), t);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Tag format is "&lt;versionCode&gt;-&lt;versionName&gt;", e.g. 12-1.3.4.release. */
    private static int parseCode(String tag) {
        if (tag == null) {
            return -1;
        }
        int dash = tag.indexOf('-');
        String head = dash > 0 ? tag.substring(0, dash) : tag;
        try {
            return Integer.parseInt(head.replaceAll("[^0-9]", ""));
        } catch (Throwable ignored) {
            return -1;
        }
    }
}
