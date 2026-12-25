package com.wechatglass;

import android.content.Context;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Debug-only WeChat xlog bridge.
 *
 * <p>At startup the {@code XLogSetup.keep_setupXLog} hook forces the internal
 * appender to verbose and turns on console logging. After startup the config
 * broadcast can toggle console logging through the existing XLogSetup instance
 * without adding another hook.
 */
final class DebugXlog {

    private static final String TAG = "WeChatGlassDebug";
    private static final String SETUP_CLASS = "com.tencent.mm.xlog.app.XLogSetup";
    private static final String XLOG_LOG_CLASS = "com.tencent.mars.xlog.Log";

    private static final WeakHashMap<ClassLoader, Boolean> INSTALLED =
            new WeakHashMap<>();
    private static volatile ClassLoader sClassLoader;
    private static volatile boolean sRuntimeKnown;
    private static volatile boolean sRuntimeOpen;
    /** True only when this module turned console logging on. */
    private static volatile boolean sModuleForced;
    private static volatile int sSavedLogLevel = -1;
    private static final ThreadLocal<Boolean> HOOK_FORCED =
            new ThreadLocal<>();

    private DebugXlog() {
    }

    /** Called from HookEntry in the WeChat process. Hook target must be approved. */
    static void install(ClassLoader cl) {
        if (cl == null) {
            return;
        }
        sClassLoader = cl;
        synchronized (INSTALLED) {
            if (Boolean.TRUE.equals(INSTALLED.get(cl))) {
                return;
            }
            INSTALLED.put(cl, Boolean.TRUE);
        }
        try {
            XposedHelpers.findAndHookMethod(SETUP_CLASS, cl, "keep_setupXLog",
                    boolean.class, String.class, String.class, Integer.class,
                    Boolean.class, Boolean.class, String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                boolean enabled = HookConfig.debugXlogStartupEnabled();
                                XposedBridge.log(TAG + " keep_setupXLog seen enabled="
                                        + enabled + " args=" + param.args.length);
                                if (!enabled) {
                                    HOOK_FORCED.set(Boolean.FALSE);
                                    return;
                                }
                                // args: append, cache, log, level, sync, logcat, prefix
                                if (param.args.length > 5) {
                                    param.args[3] = Integer.valueOf(0); // verbose
                                    param.args[5] = Boolean.TRUE;         // console
                                    HOOK_FORCED.set(Boolean.TRUE);
                                }
                                XposedBridge.log(TAG
                                        + " xlog full/console requested at startup");
                            } catch (Throwable throwable) {
                                XposedBridge.log(TAG + " xlog before failed: " + throwable);
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                ClassLoader loader = param.thisObject != null
                                        ? param.thisObject.getClass().getClassLoader()
                                        : cl;
                                Boolean actual = readLogcatFlag(loader);
                                if (actual != null) {
                                    sRuntimeKnown = true;
                                    sRuntimeOpen = actual;
                                }
                                boolean forced = Boolean.TRUE.equals(HOOK_FORCED.get());
                                HOOK_FORCED.remove();
                                sModuleForced = forced;
                                if (forced) {
                                    setVerboseLevel(loader, true);
                                }
                                XposedBridge.log(TAG + " xlog setup actual=" + actual
                                        + " forced=" + forced);
                            } catch (Throwable throwable) {
                                XposedBridge.log(TAG + " xlog after failed: " + throwable);
                            }
                        }
                    });
            XposedBridge.log(TAG + " xlog hook installed");
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " xlog hook skipped: " + throwable);
        }
    }

    /** Applies the current debug switches after a broadcast or at startup. */
    static void onConfigChanged(Context context) {
        if (context == null) {
            return;
        }
        boolean want = HookConfig.debugModeEnabled(context)
                && HookConfig.debugXlogLogcat(context);
        if (want) {
            if (applyConsole(context, true)) {
                sRuntimeKnown = true;
                sRuntimeOpen = true;
            }
            return;
        }
        // Never overwrite WeChat's own logcat state unless this module turned
        // it on. Only then turn it back off.
        if (sModuleForced && sRuntimeKnown && sRuntimeOpen
                && applyConsole(context, false)) {
            sRuntimeKnown = true;
            sRuntimeOpen = false;
        }
    }

    static void applyRuntime(Context context) {
        onConfigChanged(context);
    }

    /** Actual console state reported to the App. */
    static boolean isActive(Context context) {
        if (sRuntimeKnown) {
            return sRuntimeOpen;
        }
        Boolean actual = readLogcatFlag(classLoader(context));
        if (actual != null) {
            sRuntimeKnown = true;
            sRuntimeOpen = actual;
            return actual;
        }
        return false;
    }

    private static ClassLoader classLoader(Context context) {
        if (sClassLoader != null) {
            return sClassLoader;
        }
        return context == null ? null : context.getClassLoader();
    }

    private static boolean applyConsole(Context context, boolean open) {
        ClassLoader loader = classLoader(context);
        if (loader == null) {
            return false;
        }
        try {
            Class<?> setup = XposedHelpers.findClass(SETUP_CLASS, loader);
            Field initialized = setup.getDeclaredField("hasInit");
            initialized.setAccessible(true);
            if (!initialized.getBoolean(null)) {
                return false;
            }
            Field xlogField = setup.getDeclaredField("xlog");
            xlogField.setAccessible(true);
            Object xlog = xlogField.get(null);
            if (xlog == null) {
                return false;
            }
            Method method = xlog.getClass().getMethod(
                    "setConsoleLogOpen", long.class, boolean.class);
            method.setAccessible(true);
            method.invoke(xlog, 0L, open);
            try {
                Field logcat = setup.getDeclaredField("isLogcatOpen");
                logcat.setAccessible(true);
                logcat.set(null, Boolean.valueOf(open));
            } catch (Throwable ignored) {
            }
            setVerboseLevel(loader, open);
            sModuleForced = open;
            if (open) {
                try {
                    Field level = setup.getDeclaredField("toolsLevel");
                    level.setAccessible(true);
                    level.set(null, Integer.valueOf(0));
                } catch (Throwable ignored) {
                }
            }
            android.util.Log.i(TAG, "xlog console=" + open);
            return true;
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " xlog console toggle failed: " + throwable);
            return false;
        }
    }

    private static void setVerboseLevel(ClassLoader loader, boolean verbose) {
        try {
            Class<?> log = XposedHelpers.findClass(XLOG_LOG_CLASS, loader);
            Method setLevel = log.getMethod("setLevel", int.class, boolean.class);
            if (verbose) {
                if (sSavedLogLevel < 0) {
                    try {
                        Field level = log.getDeclaredField("level");
                        level.setAccessible(true);
                        sSavedLogLevel = level.getInt(null);
                    } catch (Throwable ignored) {
                    }
                }
                setLevel.invoke(null, 0, true);
            } else if (sSavedLogLevel >= 0) {
                setLevel.invoke(null, sSavedLogLevel, true);
                sSavedLogLevel = -1;
            }
        } catch (Throwable ignored) {
        }
    }

    private static Boolean readLogcatFlag(ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        try {
            Class<?> setup = XposedHelpers.findClass(SETUP_CLASS, loader);
            Field field = setup.getDeclaredField("isLogcatOpen");
            field.setAccessible(true);
            Object value = field.get(null);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
