package com.wechatglass;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Minimal hook surface: two WeChat UI classes (HomeUI.u, ChatFooter.r1), the
 * ActionBarContainer visibility guard, and the two UI shells' lifecycle.
 * No draw/status-bar/inset hooks are registered.
 */
public class HookEntry implements IXposedHookLoadPackage {

    private static final String WECHAT = "com.tencent.mm";
    private static final String CHATTING_UI = "com.tencent.mm.ui.chatting.ChattingUI";
    private static final String LAUNCHER_UI = "com.tencent.mm.ui.LauncherUI";
    private static final String TAG = "WeChatGlass";
    private static final AtomicBoolean CONFIG_RECEIVER_SCHEDULED =
            new AtomicBoolean(false);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !WECHAT.equals(lpparam.packageName)) {
            return;
        }
        try {
            installAllHooks(lpparam.classLoader, lpparam.processName);
            XposedBridge.log(TAG + " hooks installed for " + WECHAT);
            // WeChat's Tinker hotfix replaces LoadedApk.mClassLoader shortly
            // after process start. Hooks registered on the pre-patch classloader
            // stop firing (all UI hooks miss). Watch for the replacement and
            // install the same hooks on the new classloader.
            watchTinkerClassLoader(lpparam.classLoader);
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " hook install failed: " + throwable);
        }
    }

    private static void installAllHooks(ClassLoader cl, String processName) {
        hookExactBarVisibility(cl);
        // 浣欓閲囨牱灞炰簬姝ｅ紡鍔熻兘锛氭寜 GUI 寮€鍏崇敓鏁堬紝release 鍖呭悓鏍峰彲鐢ㄣ€?
        com.wechatglass.WalletBalanceCache.install(cl);
        hookChatLifecycle(cl);
        hookHomeLifecycle(cl);
        hookResume(CHATTING_UI, cl, true);
        hookResume(LAUNCHER_UI, cl, false);
        hookHomeAdapterSetter(cl);
        hookNativeHomeFilter(cl);
        hookHomeBottomTab(cl);
        if (WECHAT.equals(processName)) {
            scheduleConfigReceiver();
            DebugXlog.install(cl);
            AntiRevokeHook.install(cl);
            com.wechatglass.liquidtab.LiquidTabHook.install(cl);
        }
    }

    /**
     * Register the config/status receiver as injected process code, not only
     * from a UI hook. WeChat may be running in a state where neither the home
     * nor chat hook has attached yet; previously the module app then saw
     * "not injected" even though the process was alive. The receiver now comes
     * up as soon as the main application object exists.
     */
    private static void scheduleConfigReceiver() {
        if (!CONFIG_RECEIVER_SCHEDULED.compareAndSet(false, true)) {
            return;
        }
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 150; i++) {
                    try {
                        Object application = Class.forName("android.app.ActivityThread")
                                .getMethod("currentApplication").invoke(null);
                        if (application instanceof Context) {
                            final Context context = (Context) application;
                            final android.os.Handler main =
                                    new android.os.Handler(android.os.Looper.getMainLooper());
                            main.post(new Runnable() {
                                @Override
                                public void run() {
                                    HookConfig.installReceiver(context);
                                }
                            });
                            // The xlog native library may still be initializing
                            // at this point. The startup hook already forces the
                            // full-console path; these retries cover the window
                            // where Tinker replaced the classloader too late for
                            // that hook.
                            for (long delay : new long[]{1500L, 3000L, 6000L, 10000L}) {
                                main.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        DebugXlog.applyRuntime(context);
                                        HookConfig.sendState(context);
                                    }
                                }, delay);
                            }
                            return;
                        }
                        Thread.sleep(100L);
                    } catch (InterruptedException ignored) {
                        return;
                    } catch (Throwable ignored) {
                        try {
                            Thread.sleep(100L);
                        } catch (InterruptedException interrupted) {
                            return;
                        }
                    }
                }
            }
        }, "wxglass-config-receiver");
        thread.setDaemon(true);
        thread.start();
    }

    private static void watchTinkerClassLoader(final ClassLoader initial) {
        Thread watcher = new Thread(new Runnable() {
            @Override
            public void run() {
                ClassLoader installedFor = initial;
                long deadline = android.os.SystemClock.uptimeMillis() + 60000L;
                while (android.os.SystemClock.uptimeMillis() < deadline) {
                    ClassLoader active = activeAppClassLoader();
                    if (active != null && active != installedFor) {
                        try {
                            Class<?> probe = Class.forName(LAUNCHER_UI, false, active);
                            if (probe != null) {
                                installAllHooks(active, currentProcessName());
                                installedFor = active;
                                XposedBridge.log("WeChatGlass hooks reinstalled on "
                                        + "Tinker classloader " + active.getClass().getName());
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log("WeChatGlass Tinker rehook failed: " + throwable);
                        }
                    }
                    try {
                        // Tinker can replace the classloader right before xlog
                        // setup; poll tightly for the first moments so the
                        // debug xlog hook is not installed too late.
                        Thread.sleep(20L);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                }
            }
        }, "wxglass-tinker-watch");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static String currentProcessName() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object name = at.getMethod("currentProcessName").invoke(null);
            return name instanceof String ? (String) name : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Reads LoadedApk.getClassLoader() so Tinker's new loader is picked up. */
    private static ClassLoader activeAppClassLoader() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) {
                return null;
            }
            try {
                java.lang.reflect.Field boundField = at.getDeclaredField("mBoundApplication");
                boundField.setAccessible(true);
                Object bound = boundField.get(thread);
                if (bound != null) {
                    java.lang.reflect.Field infoField = bound.getClass().getDeclaredField("info");
                    infoField.setAccessible(true);
                    Object info = infoField.get(bound);
                    if (info != null) {
                        Object cl = info.getClass().getMethod("getClassLoader").invoke(info);
                        if (cl instanceof ClassLoader) {
                            return (ClassLoader) cl;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            Object app = at.getMethod("getApplication").invoke(thread);
            if (app instanceof android.content.Context) {
                ClassLoader cl = ((android.content.Context) app).getClassLoader();
                if (cl != null) {
                    return cl;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void hookChatLifecycle(final ClassLoader cl) {
        hookPanelBgMethods(cl);
        XposedHelpers.findAndHookMethod(CHATTING_UI, cl, "onCreate",
                Bundle.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.thisObject instanceof Activity) {
                                ChatGlassHook.attach((Activity) param.thisObject);
                                ChatBubbleStyler.attach((Activity) param.thisObject);
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log(TAG + " attach failed: " + throwable);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(CHATTING_UI, cl,
                "onConfigurationChanged", Configuration.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.thisObject instanceof Activity) {
                                ChatGlassHook.attach((Activity) param.thisObject);
                                ChatBubbleStyler.attach((Activity) param.thisObject);
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log(TAG + " config refresh failed: " + throwable);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(CHATTING_UI, cl, "onPause",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof Activity) {
                            ChatBubbleStyler.detach((Activity) param.thisObject);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(CHATTING_UI, cl, "onDestroy",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.thisObject instanceof Activity) {
                                ChatGlassHook.detach((Activity) param.thisObject);
                                ChatBubbleStyler.detach((Activity) param.thisObject);
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log(TAG + " detach failed: " + throwable);
                        }
                    }
                });
    }

    private static void hookHomeLifecycle(final ClassLoader cl) {
        XposedHelpers.findAndHookMethod(LAUNCHER_UI, cl, "onCreate",
                Bundle.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.thisObject instanceof Activity) {
                                HomeGlassHook.logIntent(
                                        ((Activity) param.thisObject).getIntent(), "onCreate");
                                HomeGlassHook.attach((Activity) param.thisObject);
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log(TAG + " home attach failed: " + throwable);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(LAUNCHER_UI, cl, "onDestroy",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.thisObject instanceof Activity) {
                                HomeGlassHook.detach((Activity) param.thisObject);
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log(TAG + " home detach failed: " + throwable);
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(LAUNCHER_UI, cl, "onPause",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        // Read-only lifecycle marker: the launcher went to a
                        // full-screen page, so a later programmatic setTo(0) is
                        // a return, not a tab tap.
                        HomeGlassHook.onLauncherPause((Activity) param.thisObject);
                    }
                });

        XposedHelpers.findAndHookMethod(LAUNCHER_UI, cl,
                "onNewIntent", android.content.Intent.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        // Diagnostic: WeChat re-launches LauncherUI with extras
                        // when 鏈嶅姟 closes; log what it asks for.
                        try {
                            HomeGlassHook.logIntent(
                                    (android.content.Intent) param.args[0], "onNewIntent");
                        } catch (Throwable ignored) {
                        }
                    }
                });

        XposedHelpers.findAndHookMethod(LAUNCHER_UI, cl,
                "onConfigurationChanged", Configuration.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.thisObject instanceof Activity) {
                                HomeGlassHook.attach((Activity) param.thisObject);
                            }
                        } catch (Throwable throwable) {
                            XposedBridge.log(TAG + " home config failed: " + throwable);
                        }
                    }
                });
    }

    private static void hookResume(String className, ClassLoader cl,
                                   final boolean chat) {
        try {
            XposedHelpers.findAndHookMethod(className, cl, "onResume",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                if (!(param.thisObject instanceof Activity)) {
                                    return;
                                }
                                Activity activity = (Activity) param.thisObject;
                                if (chat) {
                                    ChatGlassHook.reapplyStatusBar(activity);
                                    ChatBubbleStyler.attach(activity);
                                } else {
                                    HomeGlassHook.reapplyStatusBar(activity);
                                    com.wechatglass.liquidtab.LiquidGlassInstaller
                                            .scheduleInstall(activity);
                                }
                            } catch (Throwable throwable) {
                                XposedBridge.log(TAG + " resume failed: " + throwable);
                            }
                        }
                    });
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " resume hook skipped for " + className);
        }
    }

    /**
     * WeChat's target-35 fix pushes the ActionBar container down by the status
     * bar height; cancel the margin right after WeChat sets it.
     */
    /**
     * WeChat sets the home conversation adapter from MainUI and can do it again
     * on resume, which would silently drop our filtered wrapper. Re-wrap right
     * after it hands the adapter to the ListView.
     */
    private static void hookHomeAdapterSetter(ClassLoader cl) {
        try {
            String[] adapter = WxNames.homeAdapter(cl);
            if (adapter == null) {
                XposedBridge.log(TAG + " home filter skipped: no known home adapter"
                        + " for this WeChat build");
                return;
            }
            XposedHelpers.findAndHookMethod(adapter[0], cl, adapter[1],
                    android.widget.ListView.class, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object target = param.args[0];
                                if (target instanceof android.widget.ListView) {
                                    HomeConversationFilter.attach(
                                            (android.widget.ListView) target);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            XposedBridge.log(TAG + " home filter hooked: " + adapter[0] + "." + adapter[1]);
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " home filter Z skipped: " + throwable);
        }
    }

    /**
     * 8.0.81's native home uses ConversationRecyclerView, not iq5.a1's ListView.
     * Filter the conversation data source before the native adapter sees it so
     * 好友 / 群聊 / 微信 grouping works in native design too.
     */
    private static void hookNativeHomeFilter(ClassLoader cl) {
        // Different 8.0.81 builds ship different obfuscated base classes:
        // zt5.e (device build) and iq5.e (the other build we support).
        for (String base : new String[]{"zt5.e", "iq5.e"}) {
            try {
                Class<?> dataSource = XposedHelpers.findClass(base, cl);
                // Do not resolve the obfuscated request class eagerly: it may live
                // in a dex that is not loaded at hook-install time. Hook every
                // overload named g and check the arg count instead.
                XposedBridge.hookAllMethods(dataSource, "g", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            if (param.args == null || param.args.length != 1) {
                                return;
                            }
                            HomeConversationFilter.beforeNativeLoad(
                                    param.thisObject, param.args[0]);
                        } catch (Throwable ignored) {
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            if (param.args == null || param.args.length != 1) {
                                return;
                            }
                            HomeConversationFilter.filterNativeResult(
                                    param.thisObject, param.getResult());
                        } catch (Throwable ignored) {
                        }
                    }
                });
                XposedBridge.log(TAG + " native home filter hooked: " + base + ".g");
            } catch (Throwable throwable) {
                XposedBridge.log(TAG + " native home filter skipped " + base + ": "
                        + throwable);
            }
        }
    }

    /**
     * Tracks the bottom tab through LauncherUIBottomTabView.setTo(int) so the
     * floating home bar follows the actual page instead of guessing from the
     * title text (the "Me" page has no title at all).
     */
    /** WeChat rebinds its own 9-patch on every text row; keep our bubble. */
    private static void hookNeatTextBackground(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.tencent.mm.ui.widget.MMNeat7extView", cl,
                    "setBackgroundResource", int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (ChatBubbleStyler.isActive()
                                    && param.thisObject instanceof android.widget.TextView) {
                                ChatBubbleStyler.force((android.widget.TextView) param.thisObject);
                                param.setResult(null);
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    private static void hookNeatTextAttach(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.tencent.mm.ui.widget.MMNeat7extView", cl,
                    "onAttachedToWindow", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (ChatBubbleStyler.isActive()
                                    && param.thisObject instanceof android.widget.TextView) {
                                ChatBubbleStyler.attachText(
                                        (android.widget.TextView) param.thisObject);
                            }
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    private static boolean textSetLogged;
private static boolean canvasTextLogged;
private static void hookHomeBottomTab(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.tencent.mm.ui.LauncherUIBottomTabView", cl, "setTo",
                    int.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (!(param.args[0] instanceof Integer)) {
                                    return;
                                }
                                int tab = (Integer) param.args[0];
                                if (tab != 0 || !(param.thisObject instanceof android.view.View)) {
                                    return;
                                }
                                // WeChat returns from a full-screen page (鎴?鈫?
                                // 鏈嶅姟) with a programmatic setTo(0). The user
                                // did not tap the home tab, so keep the tab they
                                // were on. A real tap happens while the window
                                // has focus and is left untouched.
                                int keep = HomeGlassHook.tabToKeepOnProgrammaticZero(
                                        (android.view.View) param.thisObject);
                                if (keep > 0) {
                                    // Swallow the call entirely: rewriting the
                                    // argument makes WeChat's tab bar and its
                                    // page switch disagree.
                                    param.setResult(null);
                                    param.setObjectExtra("wxglass_skip", Boolean.TRUE);
                                    XposedBridge.log(TAG + " setTo(0) swallowed, stay " + keep);
                                }
                            } catch (Throwable ignored) {
                            }
                        }

                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (param.getObjectExtra("wxglass_skip") != null) {
                                return;
                            }
                            try {
                                Object tab = param.args[0];
                                if (tab instanceof Integer) {
                                    HomeGlassHook.onBottomTab((Integer) tab);
                                    final int navIndex = (Integer) tab;
                                    HomeGlassHook.applyBottomTabTheme(
                                            param.thisObject, navIndex);
                                    // MainTabUI can re-apply its own green
                                    // text color right after setTo(); run once
                                    // more on the next frame to win that race.
                                    if (param.thisObject instanceof android.view.View) {
                                        ((android.view.View) param.thisObject).postDelayed(
                                                () -> HomeGlassHook.applyBottomTabTheme(
                                                        null, navIndex), 80L);
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            XposedBridge.log(TAG + " bottom tab hooked");
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " bottom tab hook skipped: " + throwable);
        }
    }

    private static void hookHomeUiTopMargin(final ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod("com.tencent.mm.ui.HomeUI",
                    cl, "u", Activity.class, View.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                View view = (View) param.args[1];
                                if (view == null) {
                                    return;
                                }
                                if (view.getClass().getName().contains("ActionBarOverlayLayout")) {
                                    return;
                                }
                                ViewGroup.LayoutParams params = view.getLayoutParams();
                                if (params instanceof ViewGroup.MarginLayoutParams) {
                                    ViewGroup.MarginLayoutParams margins =
                                            (ViewGroup.MarginLayoutParams) params;
                                    if (margins.topMargin != 0) {
                                        margins.topMargin = 0;
                                        view.setLayoutParams(margins);
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " HomeUI margin hook skipped: " + throwable);
        }
    }

    private static int readInt(Object target, String name) {
        try {
            Object value = XposedHelpers.getObjectField(target, name);
            if (value instanceof Number) return ((Number) value).intValue();
            if (value instanceof Boolean) return ((Boolean) value) ? 1 : 0;
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static void hookChatFooterPanel(final ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.tencent.mm.pluginsdk.ui.chat.ChatFooter",
                    cl, "r1", int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Object footer = param.thisObject;
                                int x2 = readInt(footer, "x2");
                                if (x2 != 2) return;
                                View contextView = (View) footer;
                                float xdpi = contextView.getResources()
                                        .getDisplayMetrics().xdpi;
                                int reduce = Math.max(1,
                                        Math.round(0.15f / 2.54f * xdpi));
                                int v2 = readInt(footer, "V2");
                                int t2 = readInt(footer, "T2");
                                v2 = Math.max(1, v2 - reduce);
                                t2 = Math.max(1, t2 - reduce);
                                XposedHelpers.setIntField(footer, "V2", v2);
                                XposedHelpers.setIntField(footer, "T2", t2);
                                Object z = XposedHelpers.getObjectField(footer, "z");
                                if (z instanceof View) {
                                    ViewGroup.LayoutParams lp =
                                            ((View) z).getLayoutParams();
                                    if (lp != null) {
                                        lp.height = t2;
                                        ((View) z).setLayoutParams(lp);
                                    }
                                }
                                Object panel = XposedHelpers.getObjectField(footer, "h");
                                if (panel != null) {
                                    XposedHelpers.callMethod(panel, "setPortHeighPx", v2);
                                    XposedHelpers.callMethod(panel, "C");
                                }
                            } catch (Throwable throwable) {
                                XposedBridge.log(TAG + " panel r1 failed: " + throwable);
                            }
                        }
                    });
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " panel hook skipped: " + throwable);
        }
    }

    /**
     * Keep the native home ActionBar hidden. Only the container is hooked:
     * GONE on the parent hides the Toolbar/ActionMenuView as well.
     */
    private static long lastBarReviveLog;

    /** Diagnostic: prints who is re-showing the native top bar. */
    private static void logBarRevive(View view) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastBarReviveLog < 1500L) {
            return;
        }
        lastBarReviveLog = now;
        android.util.Log.i("WeChatGlassBar",
                "ActionBarContainer -> VISIBLE", new Throwable("bar-revive"));
        HomeGlassHook.logBarReviveState(view);
    }

    private static void hookExactBarVisibility(final ClassLoader cl) {
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (((Integer) param.args[0]) != View.VISIBLE
                            || !(param.thisObject instanceof View)) {
                        return;
                    }
                    View view = (View) param.thisObject;
                    if (isLauncherContext(view.getContext())
                            && !HomeGlassHook.isEmbeddedChatActive(view.getContext())
                            && !HomeGlassHook.isNativeBarAllowed(view.getContext())) {
                        logBarRevive(view);
                        param.args[0] = View.GONE;
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            XposedHelpers.findAndHookMethod(
                    "androidx.appcompat.widget.ActionBarContainer",
                    cl, "setVisibility", int.class, hook);
            XposedHelpers.findAndHookMethod(
                    "androidx.appcompat.widget.ActionBarContainer",
                    cl, "setAlpha", float.class, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                if (((Float) param.args[0]) > 0f
                                        && param.thisObject instanceof View
                                        && isLauncherContext(((View) param.thisObject).getContext())
                                        && !HomeGlassHook.isEmbeddedChatActive(
                                                ((View) param.thisObject).getContext())
                                        && !HomeGlassHook.isNativeBarAllowed(
                                                ((View) param.thisObject).getContext())) {
                                    param.args[0] = 0f;
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " visibility hook skipped: " + throwable);
        }
    }

    private static boolean isLauncherContext(android.content.Context context) {
        while (context instanceof android.content.ContextWrapper) {
            if (context.getClass().getName().contains("LauncherUI")) {
                return true;
            }
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        return context != null && context.getClass().getName().contains("LauncherUI");
    }

    private static boolean inPanel(android.view.View v) {
        String self = v.getClass().getSimpleName();
        if (self.contains("Smiley") || self.contains("Emoji")
                || self.contains("AppPanel") || self.contains("NestedBounce")
                || self.contains("ChatFooter")) {
            return true;
        }
        android.view.ViewParent p = v.getParent();
        int guard = 0;
        while (p instanceof android.view.View && guard++ < 12) {
            String cn = p.getClass().getSimpleName();
            if (cn.contains("Smiley") || cn.contains("Emoji") || cn.contains("AppPanel")
                    || cn.contains("NestedBounce") || cn.contains("ChatFooter")) {
                return true;
            }
            p = ((android.view.View) p).getParent();
        }
        return false;
    }
private static void hookPanelBgMethods(ClassLoader cl) { // hookPanelBgMethods
        // SmileyPanelImpl.setPanelBackgroundColor writes an opaque colour onto
        // the emoji content container (NestedBounceView) every time the panel
        // opens, which paints over the panel's liquid glass. The other names are
        // the tab-bar variants and older releases' API.
        String[] names = {"setEmojiPanelBackground", "setEmojiPanelTabBackground",
                "setPanelBackground", "setPanelBackgroundColor",
                "setTabBackgroundColor", "setTabBackgroundResource"};
        for (String n : names) {
            try {
                de.robv.android.xposed.XposedHelpers.findAndHookMethod(
                        "com.tencent.mm.view.SmileyPanelImpl", cl, n, int.class,
                        new de.robv.android.xposed.XC_MethodHook() {
                            @Override protected void beforeHookedMethod(MethodHookParam p) {
                                p.setResult(null);
                            }
                        });
            } catch (Throwable ignored) {
            }
        }
    }


    private static final java.util.HashSet<String> SEEN_BG = new java.util.HashSet<>();


    private static boolean SHADOW_HOOKED;
}

