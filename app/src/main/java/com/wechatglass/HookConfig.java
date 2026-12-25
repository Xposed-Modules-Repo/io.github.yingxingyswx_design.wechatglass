package com.wechatglass;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Settings live in WeChat's own SharedPreferences, written by the hook when it
 * receives a broadcast from the module's settings UI. Cross-app file access is
 * blocked on modern Android, so the broadcast is the transport.
 */
public final class HookConfig {

    static final String ACTION = "com.wechatglass.CONFIG";
    static final String ACTION_QUERY = "com.wechatglass.QUERY";
    static final String ACTION_STATE = "com.wechatglass.STATE";
    static final String PREFS = "wechatglass";
    static final String KEY_GLASS = "glass";
    static final String KEY_NATIVE_LIST = "native_list";
    static final String KEY_COLOR_MONET = "color_monet";
    static final String KEY_COLOR_SEED = "color_seed";
    static final String KEY_MESSAGE_TIME = "message_time";
    /** Media/sticker messages get a bubble (only meaningful under Material Design). */
    static final String KEY_MEDIA_BUBBLE = "media_bubble";
    /** Sender avatars are clipped to circles (only meaningful under Material Design). */
    static final String KEY_ROUND_AVATAR = "round_avatar";
    static final String KEY_BALANCE_CARD = "balance_card";
    /** Draw the little tail on message bubbles; off = plain rounded rectangle. */
    static final String KEY_BUBBLE_TAIL = "bubble_tail";
    /** Force chat message text to white; off keeps WeChat's native black. */
    static final String KEY_CHAT_TEXT_WHITE = "chat_text_white";
    /** Replace the red packet card icon with the themed glyph; off = native. */
    static final String KEY_RED_PACKET_ICON = "red_packet_icon";
    /** Experimental: liquid glass message bubbles (default off). */
    static final String KEY_BUBBLE_GLASS = "bubble_glass";
    /** Experimental: theme-coloured tint on glass bubbles (default off). */
    static final String KEY_BUBBLE_GLASS_TINT = "bubble_glass_tint";
    /** Skip the 1dp rim on glass message bubbles (default off = keep rim). */
    static final String KEY_BUBBLE_NO_RIM = "bubble_no_rim";
    /** Colour used by the glass-bubble tint; default WeChat green. */
    static final String KEY_BUBBLE_GLASS_TINT_COLOR = "bubble_glass_tint_color";
    /** Sticker/emoji rounded corners (off = plain square). */
    static final String KEY_STICKER_ROUND = "sticker_round";
    /** Master switch for our message-bubble styling; off = native bubbles. */
    static final String KEY_BUBBLE_STYLE = "bubble_style";
    /** Bubble fill colour, chosen from the same palette as the glass tint. */
    static final String KEY_BUBBLE_COLOR = "bubble_color";
    static final int DEFAULT_BUBBLE_COLOR = 0xFF07C160;
    static final int DEFAULT_GLASS_TINT_COLOR = 0xFF07C160;
    /** Glass tuning, pushed from the GUI. Values are plain ints. */
    static final String KEY_GLASS_BLUR = "glass_blur_dp";
    static final String KEY_GLASS_REFRACTION = "glass_refraction_dp";
    static final String KEY_GLASS_AMOUNT = "glass_amount_pct";
    static final String KEY_GLASS_WASH = "glass_wash_alpha";
    static final String KEY_GLASS_SATURATION = "glass_saturation_pct";
    static final int DEFAULT_GLASS_BLUR = 12;
    static final int DEFAULT_GLASS_REFRACTION = 38;
    static final int DEFAULT_GLASS_AMOUNT = 140;
    static final int DEFAULT_GLASS_WASH = 51;
    static final int DEFAULT_GLASS_SATURATION = 150;
    /** True enables friend/group conversation grouping; default is flat. */
    static final String KEY_CONVERSATION_GROUPING = "conversation_grouping";
    /** Anti-revoke switch; default off, and it is a risk feature. */
    static final String KEY_ANTI_REVOKE = "anti_revoke";
    /** App-side debug switches mirrored into WeChat's prefs. */
    static final String KEY_DEBUG_MODE = DebugConfig.KEY_DEBUG_MODE;
    static final String KEY_DEBUG_XLOG = DebugConfig.KEY_DEBUG_XLOG;
    static final String KEY_DEBUG_VERBOSE = DebugConfig.KEY_DEBUG_VERBOSE;
    static final String KEY_DEBUG_INCLUDE_TEXT = DebugConfig.KEY_DEBUG_INCLUDE_TEXT;
    static final int DEFAULT_SEED = 0xFF07C160;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static volatile Runnable onChange;
    private static final java.util.List<Runnable> EXTRA_LISTENERS =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    private HookConfig() {
    }

    static void setOnChange(Runnable listener) {
        onChange = listener;
    }

    static void addOnChange(Runnable listener) {
        if (listener != null && !EXTRA_LISTENERS.contains(listener)) {
            EXTRA_LISTENERS.add(listener);
        }
    }

    static void installReceiver(Context context) {
        if (context == null || !REGISTERED.compareAndSet(false, true)) {
            return;
        }
        try {
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) {
                        return;
                    }
                    if (ACTION_QUERY.equals(intent.getAction())) {
                        android.util.Log.i("WeChatGlassCfg", "QUERY received");
                        sendState(ctx);
                        return;
                    }
                    if (DebugConfig.ACTION_DUMP.equals(intent.getAction())) {
                        boolean includeText = intent.getBooleanExtra(
                                KEY_DEBUG_INCLUDE_TEXT, false);
                        if (debugModeEnabled(ctx)) {
                            DebugSnapshot.dump(ctx, includeText
                                    && debugIncludeTextEnabled(ctx));
                        } else {
                            android.util.Log.i("WeChatGlassDump",
                                    "snapshot ignored: debug mode off");
                        }
                        return;
                    }
                    if (DebugConfig.ACTION_CONFIG.equals(intent.getAction())) {
                        boolean debugMode = intent.getBooleanExtra(KEY_DEBUG_MODE, false);
                        boolean debugXlog = intent.getBooleanExtra(KEY_DEBUG_XLOG, debugMode);
                        boolean debugVerbose = intent.getBooleanExtra(
                                KEY_DEBUG_VERBOSE, false);
                        boolean debugIncludeText = intent.getBooleanExtra(
                                KEY_DEBUG_INCLUDE_TEXT, false);
                        ctx.getSharedPreferences(PREFS, 0).edit()
                                .putBoolean(KEY_DEBUG_MODE, debugMode)
                                .putBoolean(KEY_DEBUG_XLOG, debugXlog)
                                .putBoolean(KEY_DEBUG_VERBOSE, debugVerbose)
                                .putBoolean(KEY_DEBUG_INCLUDE_TEXT, debugIncludeText)
                                .apply();
                        DebugXlog.onConfigChanged(ctx);
                        android.util.Log.i("WeChatGlassCfg",
                                "debug config mode=" + debugMode + " xlog=" + debugXlog
                                        + " verbose=" + debugVerbose
                                        + " includeText=" + debugIncludeText);
                        sendState(ctx);
                        return;
                    }
                    if (!ACTION.equals(intent.getAction())) {
                        return;
                    }
                    boolean glass = intent.getBooleanExtra(KEY_GLASS, true);
                    boolean nativeList = intent.getBooleanExtra(KEY_NATIVE_LIST, false);
                    boolean monet = intent.getBooleanExtra(KEY_COLOR_MONET, false);
                    int seed = intent.getIntExtra(KEY_COLOR_SEED, DEFAULT_SEED);
                    boolean messageTime = intent.getBooleanExtra(KEY_MESSAGE_TIME, false);
                    boolean mediaBubble = intent.getBooleanExtra(KEY_MEDIA_BUBBLE, false);
                    boolean roundAvatar = intent.getBooleanExtra(KEY_ROUND_AVATAR, false);
                    boolean balanceCard = intent.getBooleanExtra(KEY_BALANCE_CARD, false);
                    boolean bubbleTail = intent.getBooleanExtra(KEY_BUBBLE_TAIL, false);
                    boolean chatTextWhite = intent.getBooleanExtra(KEY_CHAT_TEXT_WHITE, false);
                    boolean redPacketIcon = intent.getBooleanExtra(KEY_RED_PACKET_ICON, false);
                    boolean bubbleGlass = intent.getBooleanExtra(KEY_BUBBLE_GLASS, false);
                    boolean bubbleGlassTint = intent.getBooleanExtra(
                            KEY_BUBBLE_GLASS_TINT, true);
                    boolean bubbleNoRim = intent.getBooleanExtra(
                            KEY_BUBBLE_NO_RIM, false);
                    int bubbleGlassTintColor = intent.getIntExtra(
                            KEY_BUBBLE_GLASS_TINT_COLOR, DEFAULT_GLASS_TINT_COLOR);
                    boolean stickerRound = intent.getBooleanExtra(KEY_STICKER_ROUND, false);
                    boolean bubbleStyle = intent.getBooleanExtra(KEY_BUBBLE_STYLE, false);
                    int bubbleColor = intent.getIntExtra(KEY_BUBBLE_COLOR,
                            DEFAULT_BUBBLE_COLOR);
                    int glassBlur = intent.getIntExtra(KEY_GLASS_BLUR, DEFAULT_GLASS_BLUR);
                    int glassRefraction = intent.getIntExtra(KEY_GLASS_REFRACTION,
                            DEFAULT_GLASS_REFRACTION);
                    int glassAmount = intent.getIntExtra(KEY_GLASS_AMOUNT, DEFAULT_GLASS_AMOUNT);
                    int glassWash = intent.getIntExtra(KEY_GLASS_WASH, DEFAULT_GLASS_WASH);
                    int glassSaturation = intent.getIntExtra(KEY_GLASS_SATURATION,
                            DEFAULT_GLASS_SATURATION);
                    boolean conversationGrouping = intent.getBooleanExtra(
                            KEY_CONVERSATION_GROUPING, false);
                    boolean antiRevoke = intent.getBooleanExtra(KEY_ANTI_REVOKE, false);
                    boolean debugMode = intent.getBooleanExtra(KEY_DEBUG_MODE, false);
                    boolean debugXlog = intent.getBooleanExtra(KEY_DEBUG_XLOG, false);
                    boolean debugVerbose = intent.getBooleanExtra(KEY_DEBUG_VERBOSE, false);
                    boolean debugIncludeText = intent.getBooleanExtra(
                            KEY_DEBUG_INCLUDE_TEXT, false);
                    ctx.getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_GLASS, glass)
                            .putBoolean(KEY_NATIVE_LIST, nativeList)
                            .putBoolean(KEY_COLOR_MONET, monet)
                            .putInt(KEY_COLOR_SEED, seed)
                            .putBoolean(KEY_MESSAGE_TIME, messageTime)
                            .putBoolean(KEY_MEDIA_BUBBLE, mediaBubble)
                            .putBoolean(KEY_ROUND_AVATAR, roundAvatar)
                            .putBoolean(KEY_BALANCE_CARD, balanceCard)
                            .putBoolean(KEY_BUBBLE_TAIL, bubbleTail)
                            .putBoolean(KEY_CHAT_TEXT_WHITE, chatTextWhite)
                            .putBoolean(KEY_RED_PACKET_ICON, redPacketIcon)
                            .putBoolean(KEY_BUBBLE_GLASS, bubbleGlass)
                            .putBoolean(KEY_BUBBLE_GLASS_TINT, bubbleGlassTint)
                            .putBoolean(KEY_BUBBLE_NO_RIM, bubbleNoRim)
                            .putInt(KEY_BUBBLE_GLASS_TINT_COLOR, bubbleGlassTintColor)
                            .putBoolean(KEY_STICKER_ROUND, stickerRound)
                            .putBoolean(KEY_BUBBLE_STYLE, bubbleStyle)
                            .putInt(KEY_BUBBLE_COLOR, bubbleColor)
                            .putInt(KEY_GLASS_BLUR, glassBlur)
                            .putInt(KEY_GLASS_REFRACTION, glassRefraction)
                            .putInt(KEY_GLASS_AMOUNT, glassAmount)
                            .putInt(KEY_GLASS_WASH, glassWash)
                            .putInt(KEY_GLASS_SATURATION, glassSaturation)
                            .putBoolean(KEY_CONVERSATION_GROUPING, conversationGrouping)
                            .putBoolean(KEY_ANTI_REVOKE, antiRevoke)
                            .putBoolean(KEY_DEBUG_MODE, debugMode)
                            .putBoolean(KEY_DEBUG_XLOG, debugXlog)
                            .putBoolean(KEY_DEBUG_VERBOSE, debugVerbose)
                            .putBoolean(KEY_DEBUG_INCLUDE_TEXT, debugIncludeText)
                            .apply();
                    DebugXlog.onConfigChanged(ctx);
                    com.wechatglass.m3.M3Theme.refresh();
                    android.util.Log.i("WeChatGlass", "config broadcast glass=" + glass
                            + " nativeList=" + nativeList + " monet=" + monet
                            + " seed=#" + Integer.toHexString(seed)
                            + " glassCfg=" + glassBlur + "/" + glassRefraction + "/"
                            + glassAmount + "/" + glassWash + "/" + glassSaturation
                            + " debug=" + debugMode + "/" + debugXlog + "/"
                            + debugVerbose + "/" + debugIncludeText);
                    Runnable listener = onChange;
                    if (listener != null) {
                        listener.run();
                    }
                    for (Runnable extra : EXTRA_LISTENERS) {
                        try {
                            extra.run();
                        } catch (Throwable throwable) {
                            android.util.Log.w("WeChatGlassCfg",
                                    "extra config listener failed", throwable);
                        }
                    }
                }
            };
            IntentFilter filter = new IntentFilter(ACTION);
            filter.addAction(ACTION_QUERY);
            filter.addAction(DebugConfig.ACTION_DUMP);
            filter.addAction(DebugConfig.ACTION_CONFIG);
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(receiver, filter);
            }
            android.util.Log.i("WeChatGlass", "config receiver registered");
            // Announce the injected process once. The GUI also queries on
            // resume; this covers the case where the GUI is already open while
            // WeChat is still starting.
            sendState(context);
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlass", "config receiver failed", throwable);
        }
    }

    /** Sends the real current WeChat-side configuration to the module app. */
    static void sendState(Context ctx) {
        if (ctx == null) {
            return;
        }
        Intent reply = new Intent(ACTION_STATE);
        reply.setPackage("io.github.yingxingyswx_design.wechatglass");
        reply.putExtra(KEY_GLASS, ctx.getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_GLASS, true));
        reply.putExtra(KEY_NATIVE_LIST, ctx.getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_NATIVE_LIST, true));
        reply.putExtra(KEY_COLOR_MONET, ctx.getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_COLOR_MONET, false));
        reply.putExtra(KEY_COLOR_SEED, ctx.getSharedPreferences(PREFS, 0)
                .getInt(KEY_COLOR_SEED, DEFAULT_SEED));
        reply.putExtra(KEY_MESSAGE_TIME, messageTimeEnabled(ctx));
        reply.putExtra(KEY_MEDIA_BUBBLE, mediaBubbleEnabled(ctx));
        reply.putExtra(KEY_ROUND_AVATAR, roundAvatarEnabled(ctx));
        reply.putExtra(KEY_BALANCE_CARD, balanceCardEnabled(ctx));
        reply.putExtra(KEY_BUBBLE_TAIL, bubbleTail(ctx));
        reply.putExtra(KEY_CHAT_TEXT_WHITE, chatTextWhite(ctx));
        reply.putExtra(KEY_RED_PACKET_ICON, redPacketIcon(ctx));
        reply.putExtra(KEY_BUBBLE_GLASS, bubbleGlass(ctx));
        reply.putExtra(KEY_BUBBLE_GLASS_TINT, bubbleGlassTint(ctx));
        reply.putExtra(KEY_BUBBLE_NO_RIM, bubbleNoRim(ctx));
        reply.putExtra(KEY_BUBBLE_GLASS_TINT_COLOR, bubbleGlassTintColor(ctx));
        reply.putExtra(KEY_STICKER_ROUND, stickerRound(ctx));
        reply.putExtra(KEY_BUBBLE_STYLE, bubbleStyle(ctx));
        reply.putExtra(KEY_BUBBLE_COLOR, bubbleColor(ctx));
        reply.putExtra(KEY_GLASS_BLUR, glassBlur(ctx));
        reply.putExtra(KEY_GLASS_REFRACTION, glassRefraction(ctx));
        reply.putExtra(KEY_GLASS_AMOUNT, glassAmount(ctx));
        reply.putExtra(KEY_GLASS_WASH, glassWash(ctx));
        reply.putExtra(KEY_GLASS_SATURATION, glassSaturation(ctx));
        reply.putExtra(KEY_CONVERSATION_GROUPING, conversationGrouping(ctx));
        reply.putExtra(KEY_ANTI_REVOKE, antiRevokeEnabled(ctx));
        reply.putExtra(KEY_DEBUG_MODE, debugModeEnabled(ctx));
        reply.putExtra(KEY_DEBUG_XLOG, debugXlogLogcat(ctx));
        reply.putExtra(KEY_DEBUG_VERBOSE, debugVerboseEnabled(ctx));
        reply.putExtra(KEY_DEBUG_INCLUDE_TEXT, debugIncludeTextEnabled(ctx));
        reply.putExtra("debug_xlog_active", DebugXlog.isActive(ctx));
        ctx.sendBroadcast(reply);
        android.util.Log.i("WeChatGlassCfg", "STATE sent");
    }

    static boolean glassEnabled(Context context) {
        // Liquid glass is no longer optional. Keep the old pref for compatibility,
        // but never let a previously disabled install fall back to a flat colour.
        return true;
    }

    static boolean messageTimeEnabled(Context context) {
        // The broadcast writes WeChat's own prefs first. Prefer that value so
        // an async GUI .apply() cannot leave a stale true in XSharedPreferences.
        android.content.SharedPreferences hook =
                context.getSharedPreferences(PREFS, 0);
        if (hook.contains(KEY_MESSAGE_TIME)) {
            return hook.getBoolean(KEY_MESSAGE_TIME, false);
        }
        try {
            de.robv.android.xposed.XSharedPreferences module =
                    new de.robv.android.xposed.XSharedPreferences(
                            "io.github.yingxingyswx_design.wechatglass", "settings");
            module.reload();
            if (module.contains(KEY_MESSAGE_TIME)) {
                return module.getBoolean(KEY_MESSAGE_TIME, false);
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static boolean nativeList(Context context) {
        return context == null || context.getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_NATIVE_LIST, true);
    }

    /** Media/sticker bubbles: on by default, independent of the list mode. */
    static boolean mediaBubbleEnabled(Context context) {
        return boolWithModuleFallback(context, KEY_MEDIA_BUBBLE, false);
    }

    /** Circular sender avatars: on by default, independent of the list mode. */
    static boolean balanceCardEnabled(Context context) {
        return boolWithModuleFallback(context, KEY_BALANCE_CARD, false);
    }

    static boolean roundAvatarEnabled(Context context) {
        return boolWithModuleFallback(context, KEY_ROUND_AVATAR, false);
    }

    /** True means a flat, ungrouped conversation list (the default). */
    static boolean unifiedList(Context context) {
        return !conversationGrouping(context);
    }

    /** True enables the friends/groups/Weixin category tabs. */
    static boolean conversationGrouping(Context context) {
        return boolWithModuleFallback(context, KEY_CONVERSATION_GROUPING, false);
    }

    /** Anti-revoke is opt-in and off by default. */
    static boolean antiRevokeEnabled(Context context) {
        return boolWithModuleFallback(context, KEY_ANTI_REVOKE, false);
    }

    /** Debug features are opt-in and off by default. */
    static boolean debugModeEnabled(Context context) {
        Boolean prop = DebugConfig.readDebugProp();
        if (prop != null) {
            return prop;
        }
        return boolModuleFirst(context, KEY_DEBUG_MODE, false);
    }

    static boolean debugXlogLogcat(Context context) {
        Boolean prop = DebugConfig.readDebugProp();
        if (prop != null) {
            return prop;
        }
        return boolModuleFirst(context, KEY_DEBUG_XLOG, false);
    }

    static boolean debugVerboseEnabled(Context context) {
        return boolModuleFirst(context, KEY_DEBUG_VERBOSE, false);
    }

    static boolean debugIncludeTextEnabled(Context context) {
        return boolModuleFirst(context, KEY_DEBUG_INCLUDE_TEXT, false);
    }

    /**
     * Debug switches are edited in the module App and must win over a stale
     * copy in WeChat's own prefs. Otherwise a WeChat cold start can force xlog
     * on in keep_setupXLog and then immediately turn it off again because the
     * last broadcast never reached the stopped process.
     */
    private static boolean boolModuleFirst(Context context, String key, boolean fallback) {
        try {
            de.robv.android.xposed.XSharedPreferences module =
                    new de.robv.android.xposed.XSharedPreferences(
                            "io.github.yingxingyswx_design.wechatglass", "settings");
            module.reload();
            if (module.contains(key)) {
                return module.getBoolean(key, fallback);
            }
        } catch (Throwable ignored) {
        }
        if (context == null) {
            return fallback;
        }
        return context.getSharedPreferences(PREFS, 0).getBoolean(key, fallback);
    }

    /**
     * Read at XLogSetup time, possibly before WeChat's Application context
     * exists. Reads the module App's own prefs through XSharedPreferences.
     */
    static boolean debugXlogStartupEnabled() {
        Boolean prop = DebugConfig.readDebugProp();
        if (prop != null) {
            return prop;
        }
        if (readModuleBool(KEY_DEBUG_MODE, false)
                && readModuleBool(KEY_DEBUG_XLOG, false)) {
            return true;
        }
        return readWechatPrefsBool(KEY_DEBUG_MODE)
                && readWechatPrefsBool(KEY_DEBUG_XLOG);
    }

    /**
     * Reads the prefs file that the module's own receiver maintains inside
     * WeChat's data directory. This runs before WeChat's Application context
     * is always available (xlog setup), so it cannot use SharedPreferences.
     */
    private static boolean readWechatPrefsBool(String key) {
        FileInputStream input = null;
        try {
            int user = android.os.Process.myUid() / 100000;
            File file = new File("/data/user/" + user
                    + "/com.tencent.mm/shared_prefs/wechatglass.xml");
            if (!file.exists()) {
                file = new File("/data/data/com.tencent.mm/shared_prefs/wechatglass.xml");
            }
            if (!file.exists() || file.length() <= 0 || file.length() > 1024 * 1024) {
                return false;
            }
            input = new FileInputStream(file);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
            String xml = new String(out.toByteArray(), StandardCharsets.UTF_8);
            Matcher matcher = Pattern.compile(
                    "<boolean\\s+name=\\\"" + Pattern.quote(key)
                            + "\\\"\\s+value=\\\"(true|false)\\\"").matcher(xml);
            return matcher.find() && "true".equals(matcher.group(1));
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean readModuleBool(String key, boolean fallback) {
        try {
            de.robv.android.xposed.XSharedPreferences module =
                    new de.robv.android.xposed.XSharedPreferences(
                            "io.github.yingxingyswx_design.wechatglass", "settings");
            module.reload();
            if (module.contains(key)) {
                return module.getBoolean(key, fallback);
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    /** Message bubble tail: off by default (plain rounded rectangle). */
    static boolean bubbleTail(Context context) {
        return boolWithModuleFallback(context, KEY_BUBBLE_TAIL, false);
    }

    /** Force chat message text white; default off (WeChat's native colour). */
    static boolean chatTextWhite(Context context) {
        return boolWithModuleFallback(context, KEY_CHAT_TEXT_WHITE, false);
    }

    /** Use the Material themed icon on red packet cards; default native. */
    static boolean redPacketIcon(Context context) {
        return boolWithModuleFallback(context, KEY_RED_PACKET_ICON, false);
    }

    /** Liquid glass message bubbles; experimental, off by default. */
    static boolean bubbleGlass(Context context) {
        return boolWithModuleFallback(context, KEY_BUBBLE_GLASS, false);
    }

    /** Theme-coloured tint on glass bubbles; on by default for readability. */
    static boolean bubbleGlassTint(Context context) {
        return boolWithModuleFallback(context, KEY_BUBBLE_GLASS_TINT, true);
    }

    /** Hide the 1dp rim around glass message bubbles; off keeps the rim. */
    static boolean bubbleNoRim(Context context) {
        return boolWithModuleFallback(context, KEY_BUBBLE_NO_RIM, false);
    }

    /** Tint colour for glass bubbles; default WeChat green. */
    static int bubbleGlassTintColor(Context context) {
        return intWithModuleFallback(context, KEY_BUBBLE_GLASS_TINT_COLOR,
                DEFAULT_GLASS_TINT_COLOR);
    }

    /** Rounded corners on stickers; off means plain square images. */
    static boolean stickerRound(Context context) {
        return boolWithModuleFallback(context, KEY_STICKER_ROUND, false);
    }

    /** Message-bubble styling master switch; off = WeChat's native bubbles. */
    static boolean bubbleStyle(Context context) {
        return boolWithModuleFallback(context, KEY_BUBBLE_STYLE, false);
    }

    /** Chosen message-bubble fill colour. */
    static int bubbleColor(Context context) {
        return intWithModuleFallback(context, KEY_BUBBLE_COLOR,
                DEFAULT_BUBBLE_COLOR);
    }

    public static int glassBlur(Context context) {
        return intWithModuleFallback(context, KEY_GLASS_BLUR, DEFAULT_GLASS_BLUR);
    }

    public static int glassRefraction(Context context) {
        return intWithModuleFallback(context, KEY_GLASS_REFRACTION, DEFAULT_GLASS_REFRACTION);
    }

    public static int glassAmount(Context context) {
        return intWithModuleFallback(context, KEY_GLASS_AMOUNT, DEFAULT_GLASS_AMOUNT);
    }

    public static int glassWash(Context context) {
        return intWithModuleFallback(context, KEY_GLASS_WASH, DEFAULT_GLASS_WASH);
    }

    public static int glassSaturation(Context context) {
        return intWithModuleFallback(context, KEY_GLASS_SATURATION, DEFAULT_GLASS_SATURATION);
    }

    /** Int counterpart of boolWithModuleFallback (hook prefs first, then app). */
    private static int intWithModuleFallback(Context context, String key, int fallback) {
        if (context == null) {
            return fallback;
        }
        android.content.SharedPreferences hook =
                context.getSharedPreferences(PREFS, 0);
        if (hook.contains(key)) {
            return hook.getInt(key, fallback);
        }
        try {
            de.robv.android.xposed.XSharedPreferences module =
                    new de.robv.android.xposed.XSharedPreferences(
                            "io.github.yingxingyswx_design.wechatglass", "settings");
            module.reload();
            if (module.contains(key)) {
                return module.getInt(key, fallback);
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    /**
     * Hook prefs first (the broadcast writes them synchronously), then the
     * module's own preferences for a cold start before any broadcast arrived.
     */
    private static boolean boolWithModuleFallback(Context context, String key,
                                                  boolean fallback) {
        if (context == null) {
            return fallback;
        }
        android.content.SharedPreferences hook =
                context.getSharedPreferences(PREFS, 0);
        if (hook.contains(key)) {
            return hook.getBoolean(key, fallback);
        }
        try {
            de.robv.android.xposed.XSharedPreferences module =
                    new de.robv.android.xposed.XSharedPreferences(
                            "io.github.yingxingyswx_design.wechatglass", "settings");
            module.reload();
            if (module.contains(key)) {
                return module.getBoolean(key, fallback);
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }
}
