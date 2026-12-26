package com.wechatglass;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * App-side debug switches. The same keys are mirrored to WeChat through the
 * config broadcast; the injected side keeps its own copy in HookConfig.
 */
final class DebugConfig {

    static final String PREFS = "settings";
    static final String KEY_DEBUG_MODE = "debug_mode";
    /** Module App debug is independent from the WeChat debug switch. */
    static final String KEY_DEBUG_MODULE_MODE = "debug_module_mode";
    static final String KEY_DEBUG_XLOG = "debug_xlog_logcat";
    static final String KEY_DEBUG_VERBOSE = "debug_module_verbose";
    static final String KEY_DEBUG_INCLUDE_TEXT = "debug_include_text";
    /** Local ADB/PC command interface switches; both default off. */
    static final String KEY_DEBUG_WECHAT_CLI = "debug_wechat_cli";
    static final String KEY_DEBUG_MODULE_CLI = "debug_module_cli";
    static final String ACTION_CLI_WECHAT = "com.wechatglass.cli.WECHAT";
    static final String ACTION_CLI_MODULE = "com.wechatglass.cli.MODULE";
    static final String EXTRA_CLI_COMMAND = "cmd";
    /** WeChat capture duration; the module App has its own field. */
    static final String KEY_CAPTURE_SECONDS = "debug_capture_seconds";
    static final String KEY_CAPTURE_SECONDS_MODULE = "debug_capture_seconds_module";
    static final int DEFAULT_CAPTURE_SECONDS = 30;
    /** One-shot UI/object snapshot request handled inside WeChat. */
    static final String ACTION_DUMP = "com.wechatglass.DEBUG_DUMP";
    /** Debug-only config update; does not touch the other settings. */
    static final String ACTION_CONFIG = "com.wechatglass.DEBUG_CONFIG";
    /**
     * System property readable from WeChat before xlog starts. The module App
     * sets it with root so a cold WeChat start does not have to rely on stale
     * SharedPreferences.
     */
    static final String PROP_DEBUG_PREFIX = "debug.wxglass.debug.";

    static String debugPropName() {
        return PROP_DEBUG_PREFIX + (android.os.Process.myUid() / 100000);
    }

    private DebugConfig() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, 0);
    }

    static boolean debugMode(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_MODE, false);
    }

    static boolean xlogLogcat(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_XLOG, false);
    }

    static boolean moduleDebugMode(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_MODULE_MODE, false);
    }

    static boolean moduleVerbose(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_VERBOSE, false);
    }

    static boolean includeText(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_INCLUDE_TEXT, false);
    }

    static boolean wechatCliEnabled(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_WECHAT_CLI, false);
    }

    static boolean moduleCliEnabled(Context context) {
        return prefs(context).getBoolean(KEY_DEBUG_MODULE_CLI, false);
    }

    static int captureSeconds(Context context) {
        return clampSeconds(prefs(context)
                .getInt(KEY_CAPTURE_SECONDS, DEFAULT_CAPTURE_SECONDS));
    }

    static int captureSecondsModule(Context context) {
        return clampSeconds(prefs(context)
                .getInt(KEY_CAPTURE_SECONDS_MODULE, DEFAULT_CAPTURE_SECONDS));
    }

    private static int clampSeconds(int seconds) {
        if (seconds < 5) {
            return 5;
        }
        if (seconds > 100) {
            return 100;
        }
        return seconds;
    }

    /**
     * Sends only the debug switches to WeChat. This never rewrites the other
     * module settings, so the debug page can live in its own Activity.
     */
    /** Null when the property is unset, otherwise the 1/0 flag. */
    static Boolean readDebugProp() {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, debugPropName(), "");
            if ("1".equals(value)) {
                return Boolean.TRUE;
            }
            if ("0".equals(value)) {
                return Boolean.FALSE;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Keeps the root-written property in sync with the App's debug pref. */
    static void syncDebugProp(Context context) {
        if (context == null) {
            return;
        }
        final boolean want = debugMode(context);
        Boolean current = readDebugProp();
        if (current != null && current == want) {
            return;
        }
        new Thread(() -> {
            try {
                Process process = new ProcessBuilder("su", "-c",
                        "setprop " + debugPropName() + " " + (want ? "1" : "0"))
                        .redirectErrorStream(true).start();
                process.waitFor(3L, java.util.concurrent.TimeUnit.SECONDS);
                if (process.isAlive()) {
                    process.destroy();
                }
            } catch (Throwable ignored) {
            }
        }, "wxglass-debug-prop").start();
    }

    static void sendDebugConfig(Context context) {
        if (context == null) {
            return;
        }
        try {
            boolean debug = debugMode(context);
            android.content.Intent intent = new android.content.Intent(ACTION_CONFIG);
            intent.setPackage("com.tencent.mm");
            intent.putExtra(KEY_DEBUG_MODE, debug);
            // The dedicated xlog switch is intentionally gone: debug mode
            // always means WeChat internal full logging.
            intent.putExtra(KEY_DEBUG_XLOG, debug);
            intent.putExtra(KEY_DEBUG_VERBOSE, moduleDebugMode(context)
                    && moduleVerbose(context));
            intent.putExtra(KEY_DEBUG_INCLUDE_TEXT, includeText(context));
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {
        }
    }

    /** File-safe version names: keep dots/dashes, replace path separators. */
    static String safeName(String value) {
        String source = value == null || value.isEmpty() ? "unknown" : value;
        StringBuilder out = new StringBuilder(source.length());
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '-' || c == '_';
            out.append(ok ? c : '_');
        }
        return out.toString();
    }

    static String stamp(long time) {
        return new SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(new Date(time));
    }

    static String displayTime(long time) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(time));
    }
}
