package com.wechatglass;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.util.Log;

import java.util.Locale;

/**
 * ADB / PC CLI for the module's debug features.
 *
 * <p>The receiver is exported with {@code android.permission.DUMP}, so only
 * adb shell / root / system callers can reach it; normal apps cannot. Each
 * command still requires the matching debug mode and its own CLI switch.
 */
public final class DebugCliReceiver extends BroadcastReceiver {

    private static final String TAG = "WeChatGlassCLI";
    private static final String WECHAT = "com.tencent.mm";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) {
            return;
        }
        boolean wechat = DebugConfig.ACTION_CLI_WECHAT.equals(intent.getAction());
        boolean module = DebugConfig.ACTION_CLI_MODULE.equals(intent.getAction());
        if (!wechat && !module) {
            return;
        }
        String raw = commandFrom(intent);
        String result;
        int code = 0;
        try {
            if (wechat) {
                if (!DebugConfig.debugMode(context)) {
                    result = "error: WeChat debug mode is off";
                    code = 1;
                } else if (!DebugConfig.wechatCliEnabled(context)) {
                    result = "error: WeChat debug CLI is off";
                    code = 1;
                } else {
                    result = handleWechat(context, raw);
                }
            } else {
                if (!DebugConfig.moduleDebugMode(context)) {
                    result = "error: module debug mode is off";
                    code = 1;
                } else if (!DebugConfig.moduleCliEnabled(context)) {
                    result = "error: module debug CLI is off";
                    code = 1;
                } else {
                    result = handleModule(context, raw);
                }
            }
        } catch (Throwable throwable) {
            result = "error: " + throwable;
            code = 1;
        }
        if (result.startsWith("error:")) {
            code = 1;
        }
        setResultCode(code);
        setResultData(result);
        Log.i(TAG, (wechat ? "wechat" : "module") + " [" + raw + "] -> " + result);
    }

    private static String commandFrom(Intent intent) {
        String value = intent.getStringExtra(DebugConfig.EXTRA_CLI_COMMAND);
        if (value == null) {
            value = intent.getStringExtra("command");
        }
        if (value == null) {
            value = intent.getStringExtra("cmd");
        }
        return value == null ? "" : value.trim();
    }

    private static String handleWechat(Context context, String raw) {
        String[] parts = raw.isEmpty() ? new String[]{"help"} : raw.split("\\s+");
        String command = parts[0].toLowerCase(Locale.ROOT);
        switch (command) {
            case "help":
            case "?":
                return wechatHelp();
            case "ping":
                return "pong target=wechat";
            case "status":
                return wechatStatus(context);
            case "capture":
                return startWechatCapture(context, seconds(context, parts, true), true);
            case "capture-now":
                return startWechatCapture(context, seconds(context, parts, true), false);
            case "dump":
                return sendDump(context);
            default:
                return "error: unknown command; " + wechatHelp();
        }
    }

    private static String handleModule(Context context, String raw) {
        String[] parts = raw.isEmpty() ? new String[]{"help"} : raw.split("\\s+");
        String command = parts[0].toLowerCase(Locale.ROOT);
        switch (command) {
            case "help":
            case "?":
                return moduleHelp();
            case "ping":
                return "pong target=module";
            case "status":
                return moduleStatus(context);
            case "capture":
                return startModuleCapture(context, seconds(context, parts, false));
            case "verbose":
                return handleVerbose(context, parts);
            default:
                return "error: unknown command; " + moduleHelp();
        }
    }

    private static String wechatHelp() {
        return "commands: status | ping | capture [5..100] | capture-now [5..100]"
                + " | dump | help; capture restarts WeChat first";
    }

    private static String moduleHelp() {
        return "commands: status | ping | capture [5..100] | verbose [on|off] | help";
    }

    private static String wechatStatus(Context context) {
        return "target=wechat"
                + " debug=" + onOff(DebugConfig.debugMode(context))
                + " cli=" + onOff(DebugConfig.wechatCliEnabled(context))
                + " xlog=" + onOff(DebugConfig.xlogLogcat(context))
                + " include_text=" + onOff(DebugConfig.includeText(context))
                + " duration=" + DebugConfig.captureSeconds(context)
                + " root=" + (ConflictGuard.hasRoot() ? "yes" : "no")
                + " wechat=" + wechatVersion(context)
                + " newui=" + ModuleVersion.NAME;
    }

    private static String moduleStatus(Context context) {
        return "target=module"
                + " debug=" + onOff(DebugConfig.moduleDebugMode(context))
                + " cli=" + onOff(DebugConfig.moduleCliEnabled(context))
                + " verbose=" + onOff(DebugConfig.moduleVerbose(context))
                + " duration=" + DebugConfig.captureSecondsModule(context)
                + " root=" + (ConflictGuard.hasRoot() ? "yes" : "no")
                + " newui=" + ModuleVersion.NAME;
    }

    private static String startWechatCapture(Context context, int seconds,
                                             boolean restart) {
        if (!ConflictGuard.hasRoot()) {
            return "error: root is required";
        }
        String prelude = restart ? wechatRestartPrelude() : "";
        if (restart) {
            DebugConfig.sendDebugConfig(context);
        }
        String path = LogCapture.startDetached(context, true, seconds, prelude);
        if (path == null) {
            return "error: could not start capture";
        }
        return "started target=wechat seconds=" + seconds
                + " restart=" + (restart ? "yes" : "no")
                + " path=" + path;
    }

    private static String startModuleCapture(Context context, int seconds) {
        if (!ConflictGuard.hasRoot()) {
            return "error: root is required";
        }
        String path = LogCapture.startDetached(context, false, seconds, "");
        if (path == null) {
            return "error: could not start capture";
        }
        return "started target=module seconds=" + seconds + " path=" + path;
    }

    private static String handleVerbose(Context context, String[] parts) {
        if (parts.length == 1) {
            return "verbose=" + onOff(DebugConfig.moduleVerbose(context));
        }
        String value = parts[1].toLowerCase(Locale.ROOT);
        boolean on;
        if ("on".equals(value) || "1".equals(value) || "true".equals(value)) {
            on = true;
        } else if ("off".equals(value) || "0".equals(value) || "false".equals(value)) {
            on = false;
        } else {
            return "error: verbose expects on or off";
        }
        DebugConfig.prefs(context).edit()
                .putBoolean(DebugConfig.KEY_DEBUG_VERBOSE, on).commit();
        DebugConfig.sendDebugConfig(context);
        return "verbose=" + onOff(on);
    }

    private static String sendDump(Context context) {
        try {
            Intent intent = new Intent(DebugConfig.ACTION_DUMP);
            intent.setPackage(WECHAT);
            intent.putExtra(DebugConfig.KEY_DEBUG_INCLUDE_TEXT,
                    DebugConfig.includeText(context));
            context.sendBroadcast(intent);
            return "dump requested include_text="
                    + onOff(DebugConfig.includeText(context));
        } catch (Throwable throwable) {
            return "error: dump failed: " + throwable;
        }
    }

    private static String wechatRestartPrelude() {
        int user = android.os.Process.myUid() / 100000;
        return "setprop " + DebugConfig.debugPropName() + " 1\n"
                + "am force-stop --user " + user + " " + WECHAT + "\n"
                + "sleep 1\n"
                + "am start --user " + user
                + " -n com.tencent.mm/com.tencent.mm.ui.LauncherUI\n"
                + "sleep 8\n";
    }

    private static int seconds(Context context, String[] parts, boolean wechat) {
        int fallback = wechat ? DebugConfig.captureSeconds(context)
                : DebugConfig.captureSecondsModule(context);
        if (parts.length < 2) {
            return fallback;
        }
        try {
            int value = Integer.parseInt(parts[1]);
            return Math.max(5, Math.min(100, value));
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static String wechatVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(WECHAT, 0);
            if (info.versionName != null && !info.versionName.isEmpty()) {
                return info.versionName;
            }
        } catch (Throwable ignored) {
        }
        return "unknown";
    }

    private static String onOff(boolean value) {
        return value ? "on" : "off";
    }
}
