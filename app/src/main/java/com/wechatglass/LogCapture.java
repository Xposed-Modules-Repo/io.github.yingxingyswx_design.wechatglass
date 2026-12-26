package com.wechatglass;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * Captures logcat from the module App or from WeChat into the public Download
 * directory. Everything runs through root: the App only reads its own logcat
 * without root, and writing the public Download folder directly avoids
 * storage permissions.
 */
final class LogCapture {

    interface Callback {
        void onDone(boolean ok, String path, String detail);
    }

    private static final String WECHAT = "com.tencent.mm";

    private LogCapture() {
    }

    static void capture(final Context context, final boolean wechatMode,
                        final int seconds, final Callback callback) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                if (!ConflictGuard.hasRoot()) {
                    callback.onDone(false, null, "未授予 Root 权限");
                    return;
                }
                try {
                    Result result = captureNow(app, wechatMode, seconds);
                    callback.onDone(result.ok, result.path, result.detail);
                } catch (Throwable throwable) {
                    android.util.Log.w("WeChatGlassLog", "capture failed", throwable);
                    callback.onDone(false, null, String.valueOf(throwable));
                }
            }
        }, "wxglass-log-capture").start();
    }

    private static final class Result {
        boolean ok;
        String path;
        String detail;
    }

    private static final class CapturePlan {
        String path;
        String script;
        int duration;
    }

    private static CapturePlan plan(Context context, boolean wechatMode,
                                    int seconds, String prelude) {
        int duration = Math.max(5, Math.min(100, seconds));
        long now = System.currentTimeMillis();
        String wechatVersion = wechatVersion(context);
        String moduleVersion = ModuleVersion.NAME;
        String safeVersion = DebugConfig.safeName(
                wechatMode ? wechatVersion : moduleVersion);
        String fileName = (wechatMode ? "wechat_" : "newUI_")
                + safeVersion + "_" + DebugConfig.stamp(now)
                + "_" + duration + "s.log";
        String dir = downloadDir();
        CapturePlan plan = new CapturePlan();
        plan.duration = duration;
        plan.path = dir + "/" + fileName;
        plan.script = buildScript(context, wechatMode, duration, dir, fileName,
                moduleVersion, wechatVersion, now, prelude);
        return plan;
    }

    /**
     * Launches a root capture that is not tied to the App process and returns
     * the expected file path. Used by the ADB/PC CLI interface.
     */
    static String startDetached(final Context context, final boolean wechatMode,
                                final int seconds, final String prelude) {
        final Context app = context.getApplicationContext();
        try {
            CapturePlan plan = plan(app, wechatMode, seconds,
                    prelude == null ? "" : prelude);
            android.util.Log.i("WeChatGlassLog",
                    "detached capture start kind=" + (wechatMode ? "wechat" : "newUI")
                            + " seconds=" + plan.duration + " path=" + plan.path);
            ProcessBuilder builder = new ProcessBuilder("su", "-c", plan.script);
            builder.redirectErrorStream(true);
            Process process = builder.start();
            try {
                process.getOutputStream().close();
            } catch (Throwable ignored) {
            }
            return plan.path;
        } catch (Throwable throwable) {
            android.util.Log.w("WeChatGlassLog", "detached capture failed", throwable);
            return null;
        }
    }

    private static Result captureNow(Context context, boolean wechatMode, int seconds)
            throws Exception {
        CapturePlan plan = plan(context, wechatMode, seconds, "");
        int duration = plan.duration;
        String path = plan.path;
        String script = plan.script;
        android.util.Log.i("WeChatGlassLog",
                "capture start kind=" + (wechatMode ? "wechat" : "newUI")
                        + " seconds=" + duration + " path=" + path);

        Process process = null;
        final StringBuffer output = new StringBuffer();
        try {
            process = new ProcessBuilder("su", "-c", script)
                    .redirectErrorStream(true).start();
            final Process running = process;
            Thread reader = new Thread(new Runnable() {
                @Override
                public void run() {
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(running.getInputStream()))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            if (output.length() < 8192) {
                                output.append(line).append('\n');
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }, "wxglass-log-reader");
            reader.setDaemon(true);
            reader.start();
            // Leave enough time for a root prompt plus the capture itself.
            boolean finished = process.waitFor(duration + 30L, TimeUnit.SECONDS);
            if (!finished) {
                process.destroy();
                Result result = new Result();
                result.detail = "采集超时";
                return result;
            }
            reader.join(1000L);
        } finally {
            if (process != null) {
                process.destroy();
            }
        }

        String text = output.toString();
        Result result = new Result();
        int marker = text.indexOf("CAPTURE_OK:");
        if (marker >= 0) {
            result.ok = true;
            result.path = path;
            result.detail = "ok";
        } else {
            int failMarker = text.indexOf("CAPTURE_FAIL:");
            result.detail = failMarker >= 0
                    ? text.substring(failMarker).trim()
                    : text.trim();
            if (result.detail.isEmpty()) {
                result.detail = "su 未返回成功标记";
            }
        }
        android.util.Log.i("WeChatGlassLog", "capture result ok=" + result.ok
                + " path=" + result.path + " detail=" + result.detail);
        return result;
    }

    private static String buildScript(Context context, boolean wechatMode, int seconds,
                                      String dir, String fileName, String moduleVersion,
                                      String wechatVersion, long now, String prelude) {
        String kind = wechatMode ? "wechat" : "newUI";
        StringBuilder s = new StringBuilder();
        s.append("if [ \"$(id -u)\" != \"0\" ]; then echo 'CAPTURE_FAIL:not-root'; exit 1; fi\n");
        if (prelude != null && !prelude.isEmpty()) {
            s.append(prelude);
            if (!prelude.endsWith("\n")) {
                s.append('\n');
            }
        }
        s.append("D=").append(shellQuote(dir)).append('\n');
        s.append("F=\"$D/").append(fileName).append("\"\n");
        s.append("mkdir -p \"$D\" 2>/dev/null\n");
        s.append("{\n");
        s.append("echo '===== WeChat NewUI debug log ====='\n");
        s.append("echo 'kind=").append(kind).append("'\n");
        s.append("echo 'newui_version=").append(moduleVersion).append("'\n");
        s.append("echo 'wechat_version=").append(wechatVersion).append("'\n");
        s.append("echo 'captured_at=").append(DebugConfig.displayTime(now)).append("'\n");
        s.append("echo 'duration_seconds=").append(seconds).append("'\n");
        s.append("echo 'wechat_debug_mode=")
                .append(DebugConfig.debugMode(context) ? "on" : "off").append("'\n");
        s.append("echo 'module_debug_mode=")
                .append(DebugConfig.moduleDebugMode(context) ? "on" : "off").append("'\n");
        s.append("echo 'module_verbose=")
                .append(DebugConfig.moduleVerbose(context) ? "on" : "off").append("'\n");
        s.append("echo 'wechat_xlog_switch=")
                .append(DebugConfig.xlogLogcat(context) ? "on" : "off").append("'\n");
        s.append("echo \"android_release=$(getprop ro.build.version.release) android_sdk=$(getprop ro.build.version.sdk) security_patch=$(getprop ro.build.version.security_patch)\"\n");
        s.append("echo \"product_brand=$(getprop ro.product.brand) product_manufacturer=$(getprop ro.product.manufacturer) product_model=$(getprop ro.product.model)\"\n");
        s.append("echo \"product_device=$(getprop ro.product.device) product_name=$(getprop ro.product.name)\"\n");
        s.append("echo \"build_display=$(getprop ro.build.display.id) build_incremental=$(getprop ro.build.version.incremental)\"\n");
        s.append("echo \"build_fingerprint=$(getprop ro.build.fingerprint)\"\n");
        s.append("echo \"build_type=$(getprop ro.build.type) build_tags=$(getprop ro.build.tags) build_date=$(getprop ro.build.date)\"\n");
        s.append("echo \"rom_identity: miui=$(getprop ro.miui.ui.version.name) hyperos=$(getprop ro.mi.os.version.name) lineage=$(getprop ro.lineage.version) crdroid=$(getprop ro.crdroid.version) emui=$(getprop ro.build.version.emui) flyme=$(getprop ro.flyme.published) coloros=$(getprop ro.build.version.oplusrom) oxygenos=$(getprop ro.oxygen.version) oneui=$(getprop ro.build.version.oneui) magic=$(getprop ro.build.version.magic) harmony=$(getprop ro.build.version.harmony) vivo=$(getprop ro.vivo.os.version) modversion=$(getprop ro.modversion) cm=$(getprop ro.cm.version)\"\n");
        s.append("echo \"rom_extra: system_build=$(getprop ro.system.build.version.release) product_system_model=$(getprop ro.product.system.model) vendor_build=$(getprop ro.vendor.build.fingerprint) hardware=$(getprop ro.hardware)\"\n");
        s.append("echo '--- system / rom properties ---'\n");
        s.append("getprop 2>/dev/null | grep -Ei '^\\[ro\\.(build|system\\.build|vendor\\.build|odm\\.build|product|miui|mi\\.os|flyme|lineage|crdroid|pixel|evolution|modversion|cm\\.version|hyperos|oplus|oppo|oneplus|vivo|oneui|harmony|magic|realme|aospa|derpfest|boot|hardware)'\n");
        s.append("echo '--- logcat (threadtime, all buffers) ---'\n");
        s.append("} > \"$F\"\n");
        if (wechatMode) {
            s.append("logcat -b all -v threadtime >> \"$F\" 2>&1 &\n");
        } else {
            // The module App's own process is what this capture is for. Old
            // logcat builds do not have --pid, so fall back to all buffers.
            s.append("if logcat --help 2>&1 | grep -q -- '--pid'; then\n");
            s.append("  logcat -b all -v threadtime --pid=")
                    .append(android.os.Process.myPid()).append(" >> \"$F\" 2>&1 &\n");
            s.append("else\n");
            s.append("  logcat -b all -v threadtime >> \"$F\" 2>&1 &\n");
            s.append("fi\n");
        }
        s.append("LP=$!\n");
        s.append("sleep ").append(seconds).append('\n');
        s.append("kill $LP 2>/dev/null\n");
        s.append("wait $LP 2>/dev/null\n");
        s.append("echo '===== capture end =====' >> \"$F\"\n");
        s.append("if [ -f \"$F\" ]; then echo \"CAPTURE_OK:$F\"; else echo 'CAPTURE_FAIL:no-file'; fi\n");
        return s.toString();
    }

    private static String downloadDir() {
        try {
            File dir = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            if (dir != null && dir.getAbsolutePath() != null) {
                return dir.getAbsolutePath();
            }
        } catch (Throwable ignored) {
        }
        return "/sdcard/Download";
    }

    private static String wechatVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(WECHAT, 0);
            String version = info.versionName;
            if (version != null && !version.isEmpty()) {
                return version;
            }
        } catch (Throwable ignored) {
        }
        return "unknown";
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
