package com.wechatglass;

import androidx.activity.ComponentActivity;

import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import android.widget.TextView;

import com.wechatglass.liquidnav.LiquidBottomNavView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.yingxingyswx_design.wechatglass.R;

public class SettingsActivity extends ComponentActivity {

    private static final String PREFS = "settings";
    private static final String KEY_NATIVE = "native_list";
    private static final String KEY_AUTO_CONFLICT = "auto_disable_original";
    private static final String KEY_MONET = "color_monet";
    private static final String KEY_SEED = "color_seed";
    private static final String KEY_MESSAGE_TIME = "message_time";
    private static final int DEFAULT_SEED = 0xFF07C160;
    private static final int[] SEED_COLORS = {
            0xFF07C160, 0xFF1A73E8, 0xFF6750A4, 0xFFFF7A00,
            0xFFE53935, 0xFF00A6A6, 0xFFE91E63, 0xFFF2B600,
            0xFF9E9E9E, 0xFF40E0D0
    };
    private static final String[] SEED_NAMES = {
            "微信绿", "蓝", "紫", "橙", "红", "青", "粉", "琥珀", "灰", "绿松石"
    };
    /** Glass-bubble tint: the theme palette plus gray and turquoise. */
    private static final int[] GLASS_TINT_COLORS = {
            0xFF07C160, 0xFF1A73E8, 0xFF6750A4, 0xFFFF7A00,
            0xFFE53935, 0xFF00A6A6, 0xFFE91E63, 0xFFF2B600,
            0xFF9E9E9E, 0xFF40E0D0, 0xFFE0E0E0, 0xFFFFFFFF
    };
    private static final String ACTION = "com.wechatglass.CONFIG";
    private static final String ACTION_QUERY = "com.wechatglass.QUERY";
    private static final String ACTION_STATE = "com.wechatglass.STATE";
    /** Full display name of the module the conflict guard watches. */
    private static final String NAV_BAR_MODULE =
            "液态玻璃导航栏模块（" + ConflictGuard.ORIGINAL + "）";

    private TextView wallpaperHint;
    private M3Switch nativeSwitchField;
    private TextView conflictStatus;
    private M3Switch autoConflictSwitch;
    private volatile boolean conflictCheckRunning;
    private TextView statusRootValue;
    private TextView statusInjectValue;
    private TextView statusConflictValue;
    private TextView statusScopeValue;
    private volatile boolean stateReceived;
    private int statusGeneration;
    private boolean hasResumed;
    private android.app.Dialog prerequisiteDialog;
    private volatile boolean prerequisiteChecking;
    private boolean prerequisitesBypassed;
    private boolean prerequisitesSatisfied;
    private M3Switch monetSwitch;
    private M3Switch messageTimeSwitch;
    private M3Switch balanceCardSwitch;
    private M3Switch roundAvatarSwitch;
    private M3Switch mediaBubbleSwitch;
    private M3Switch bubbleTailSwitch;
    private M3Switch chatTextWhiteSwitch;
    private M3Switch redPacketIconSwitch;
    private M3Switch bubbleGlassSwitch;
    private M3Switch unifiedListSwitch;
    private M3Switch antiRevokeSwitch;
    private M3Switch bubbleGlassTintSwitch;
    private M3Switch bubbleNoRimSwitch;
    private M3Switch stickerRoundSwitch;
    private LinearLayout tintSwatchRow;
    private android.widget.HorizontalScrollView tintScroll;
    private M3Switch bubbleStyleSwitch;
    private LinearLayout bubbleColorRow;
    private LinearLayout swatchRow;
    private int selectedSeed = DEFAULT_SEED;

    private static final String SECTION_TAG_PREFIX = "wechatglass-section:";
    private static final String PAGE_TAG_PREFIX = "wechatglass-page:";
    private static final int PAGE_GLASS = 0;
    private static final int PAGE_MATERIAL = 1;
    private static final int PAGE_OTHER = 2;
    private static final int PAGE_ABOUT = 3;

    private View[] pages;
    private LiquidBottomNavView navView;
    private int currentPage;

    // New keys live in the module's own prefs and are mirrored to WeChat's prefs
    // through the config broadcast (same channel as the rest of the settings).
    private static final String KEY_ROUND_AVATAR = "round_avatar";
    private static final String KEY_MEDIA_BUBBLE = "media_bubble";
    private static final String KEY_BUBBLE_TAIL = "bubble_tail";
    private static final String KEY_CHAT_TEXT_WHITE = "chat_text_white";
    private static final String KEY_RED_PACKET_ICON = "red_packet_icon";
    private static final String KEY_BUBBLE_GLASS = "bubble_glass";
    private static final String KEY_BUBBLE_GLASS_TINT = "bubble_glass_tint";
    private static final String KEY_BUBBLE_NO_RIM = "bubble_no_rim";
    private static final String KEY_BUBBLE_GLASS_TINT_COLOR = "bubble_glass_tint_color";
    private static final String KEY_STICKER_ROUND = "sticker_round";
    private static final String KEY_BUBBLE_STYLE = "bubble_style";
    private static final String KEY_BUBBLE_COLOR = "bubble_color";
    private static final String KEY_GLASS_BLUR = "glass_blur_dp";
    private static final String KEY_GLASS_REFRACTION = "glass_refraction_dp";
    private static final String KEY_GLASS_AMOUNT = "glass_amount_pct";
    private static final String KEY_GLASS_WASH = "glass_wash_alpha";
    private static final String KEY_GLASS_SATURATION = "glass_saturation_pct";
    private static final String KEY_BALANCE_CARD = "balance_card";
    /** True enables friend/group conversation grouping; default is flat. */
    static final String KEY_CONVERSATION_GROUPING = "conversation_grouping";
    static final String KEY_ANTI_REVOKE = "anti_revoke";
    private static final String KEY_PREREQ_SKIP = "prereq_skip";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Miuix.migrate(this);

        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3ColorScheme.forContext(this);
        boolean night = Miuix.dark(this);
        boolean miuix = Miuix.enabled(this);
        int bg = Miuix.background(this);
        int card = Miuix.card(this);
        int onBg = Miuix.text(this);
        int onVar = Miuix.secondary(this);
        int barColor = miuix ? bg : scheme.primary;
        // The window background shows through the transparent status bar; without
        // this the theme's light window background paints a white strip in dark
        // mode.
        getWindow().setBackgroundDrawable(
                new android.graphics.drawable.ColorDrawable(bg));
        // Transparent status bar: the page is laid out underneath it and the
        // content gets a matching top inset, so the system bar shows the page
        // background instead of an opaque block.
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(barColor);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            getWindow().setNavigationBarDividerColor(barColor);
        }
        int lightFlags = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            lightFlags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(night ? 0 : lightFlags);

        // Build all setting rows into a temporary root first. The section headers
        // carry a tag, so the finished blocks can be routed into the four pages
        // (液态玻璃 / Material Design / 其他 / 关于) without duplicating the
        // builder code below.
        LinearLayout root = miuix ? new MiuixSectionLayout(this) : new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        TextView versionLabel = new TextView(this);
        versionLabel.setText("WeChat-NewUI  " + moduleVersion());
        versionLabel.setTextSize(13f);
        versionLabel.setTypeface(android.graphics.Typeface.create(
                "monospace", android.graphics.Typeface.NORMAL));
        versionLabel.setTextColor(onVar);
        versionLabel.setPadding(dp(2), 0, dp(2), dp(8));
        versionLabel.setOnClickListener(v -> onVersionTap());
        versionLabel.setTag(PAGE_TAG_PREFIX + PAGE_OTHER);
        root.addView(versionLabel, lp(-1, -2, 0, 0));

        TextView title = new TextView(this);
        title.setText("液态玻璃");
        title.setTextSize(30f);
        title.setTextColor(onBg);
        title.setGravity(Gravity.START);
        title.setTag(PAGE_TAG_PREFIX + PAGE_GLASS);
        root.addView(title, lp(-1, -2, 0, dp(4)));

        TextView sub = new TextView(this);
        sub.setText("外观与效果");
        sub.setTextSize(14f);
        sub.setTextColor(onVar);
        sub.setTag(PAGE_TAG_PREFIX + PAGE_GLASS);
        root.addView(sub, lp(-1, -2, 0, dp(24)));

        buildStatusCard(root, card, onBg, onVar);

        // 2. 对微信强制停止 / 打开微信
        root.addView(section("操作", card, onBg, onVar));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        Button stopButton = newSettingsButton(true);
        stopButton.setText("强制停止微信");
        stopButton.setAllCaps(false);
        stopButton.setTextSize(15f);
        stopButton.setOnClickListener(v -> forceStopWeChat());
        styleButton(stopButton, true);
        Button openButton = newSettingsButton(false);
        openButton.setText("打开微信");
        openButton.setAllCaps(false);
        openButton.setTextSize(15f);
        openButton.setOnClickListener(v -> openWeChat());
        styleButton(openButton, false);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, dp(72), 1f);
        stopLp.rightMargin = dp(8);
        actions.addView(stopButton, stopLp);
        actions.addView(openButton, new LinearLayout.LayoutParams(0, dp(72), 1f));
        root.addView(actions, lp(-1, -2, 0, dp(8)));

        // 会话分类（放在「其他」页，原生与 Material Design 都可使用）
        root.addView(section("会话分类", card, onBg, onVar));

        LinearLayout unifiedRow = new LinearLayout(this);
        unifiedRow.setOrientation(LinearLayout.HORIZONTAL);
        unifiedRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView unifiedLabel = new TextView(this);
        unifiedLabel.setText("开启会话（好友、群聊）分组");
        unifiedLabel.setTextSize(16f);
        unifiedLabel.setTextColor(onBg);
        unifiedRow.addView(unifiedLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        unifiedListSwitch = new M3Switch(this);
        unifiedListSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_CONVERSATION_GROUPING, false));
        unifiedListSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !unifiedListSwitch.isChecked();
            unifiedListSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_CONVERSATION_GROUPING, on).commit();
            pushConfig();
        });
        unifiedRow.addView(unifiedListSwitch);
        root.addView(unifiedRow, lp(-1, -2, 0, dp(8)));

        TextView unifiedHint = new TextView(this);
        unifiedHint.setText("默认关闭，使用微信原生不分组列表；开启后按好友、群聊、微信分类。");
        unifiedHint.setTextSize(13f);
        unifiedHint.setTextColor(onVar);
        root.addView(unifiedHint, lp(-1, -2, 0, dp(4)));

        TextView unifiedRestartHint = new TextView(this);
        unifiedRestartHint.setText("需要重启微信");
        unifiedRestartHint.setTextSize(12f);
        unifiedRestartHint.setTextColor(onVar);
        root.addView(unifiedRestartHint, lp(-1, -2, 0, dp(4)));

        // 防撤回：默认关闭，开启前必须确认风险使用说明。
        root.addView(section("防撤回", card, onBg, onVar));
        LinearLayout antiRevokeRow = new LinearLayout(this);
        antiRevokeRow.setOrientation(LinearLayout.HORIZONTAL);
        antiRevokeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView antiRevokeLabel = new TextView(this);
        antiRevokeLabel.setText("启用防撤回");
        antiRevokeLabel.setTextSize(16f);
        antiRevokeLabel.setTextColor(onBg);
        antiRevokeRow.addView(antiRevokeLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        antiRevokeSwitch = new M3Switch(this);
        antiRevokeSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_ANTI_REVOKE, false));
        antiRevokeSwitch.setOnClickListener(v -> {
            if (antiRevokeSwitch.isChecked()) {
                antiRevokeSwitch.setCheckedNoAnim(false);
                getSharedPreferences(PREFS, 0).edit()
                        .putBoolean(KEY_ANTI_REVOKE, false).commit();
                pushConfig();
            } else {
                showAntiRevokeWarning();
            }
        });
        antiRevokeRow.addView(antiRevokeSwitch);
        root.addView(antiRevokeRow, lp(-1, -2, 0, dp(8)));

        TextView antiRevokeHint = new TextView(this);
        antiRevokeHint.setText("只读取微信本地消息并写入模块自建表；撤回前会先保存原文。");
        antiRevokeHint.setTextSize(13f);
        antiRevokeHint.setTextColor(onVar);
        root.addView(antiRevokeHint, lp(-1, -2, 0, dp(4)));

        // 3. 液态玻璃参数（实时生效，默认值 = 当前观感）
        root.addView(section("液态玻璃", card, onBg, onVar));
        TextView glassHint = new TextView(this);
        glassHint.setText("全局参数：顶栏、底部导航、输入栏与面板同时生效");
        glassHint.setTextSize(13f);
        glassHint.setTextColor(onVar);
        root.addView(glassHint, lp(-1, -2, 0, dp(4)));
        addGlassSlider(root, onBg, "模糊", KEY_GLASS_BLUR, 0, 24, 12);
        addGlassSlider(root, onBg, "折射半径", KEY_GLASS_REFRACTION, 10, 60, 38);
        addGlassSlider(root, onBg, "折射强度", KEY_GLASS_AMOUNT, 50, 200, 140);
        addGlassSlider(root, onBg, "玻璃染色浓度", KEY_GLASS_WASH, 0, 160, 51);
        Button resetGlass = newSettingsButton(false);
        resetGlass.setText("复原默认参数");
        resetGlass.setAllCaps(false);
        resetGlass.setTextSize(15f);
        resetGlass.setOnClickListener(v -> {
            getSharedPreferences(PREFS, 0).edit()
                    .putInt(KEY_GLASS_BLUR, 12)
                    .putInt(KEY_GLASS_REFRACTION, 38)
                    .putInt(KEY_GLASS_AMOUNT, 140)
                    .putInt(KEY_GLASS_WASH, 51)
                    .apply();
            pushConfig();
            recreate();
        });
        styleButton(resetGlass, false);
        root.addView(resetGlass, lp(-1, dp(52), 0, dp(8)));

        // 4. 聊天壁纸：已改为自动跟随微信自身的聊天背景，手动选择保留但禁用。
        root.addView(section("聊天页液态玻璃背景壁纸", card, onBg, onVar));

        wallpaperHint = new TextView(this);
        wallpaperHint.setTextSize(13f);
        wallpaperHint.setTextColor(onVar);
        wallpaperHint.setText("已自动跟随微信聊天背景，无需手动选择");
        root.addView(wallpaperHint, lp(-1, -2, 0, dp(8)));

        // 聊天文字颜色（默认关闭 = 微信原生黑色）
        root.addView(section("聊天文字", card, onBg, onVar));

        LinearLayout whiteTextRow = new LinearLayout(this);
        whiteTextRow.setOrientation(LinearLayout.HORIZONTAL);
        whiteTextRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView whiteTextLabel = new TextView(this);
        whiteTextLabel.setText("聊天文字强制白色");
        whiteTextLabel.setTextSize(16f);
        whiteTextLabel.setTextColor(onBg);
        whiteTextRow.addView(whiteTextLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        chatTextWhiteSwitch = new M3Switch(this);
        chatTextWhiteSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_CHAT_TEXT_WHITE, false));
        chatTextWhiteSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !chatTextWhiteSwitch.isChecked();
            chatTextWhiteSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_CHAT_TEXT_WHITE, on).commit();
            pushConfig();
        });
        whiteTextRow.addView(chatTextWhiteSwitch);
        root.addView(whiteTextRow, lp(-1, -2, 0, dp(8)));

        // 消息气泡：总开关 + 颜色色卡（与玻璃染色同一套调色板）
        root.addView(section("消息气泡", card, onBg, onVar));

        LinearLayout bubbleStyleRow = new LinearLayout(this);
        bubbleStyleRow.setOrientation(LinearLayout.HORIZONTAL);
        bubbleStyleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bubbleStyleLabel = new TextView(this);
        bubbleStyleLabel.setText("启用消息气泡样式");
        bubbleStyleLabel.setTextSize(16f);
        bubbleStyleLabel.setTextColor(onBg);
        bubbleStyleRow.addView(bubbleStyleLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bubbleStyleSwitch = new M3Switch(this);
        bubbleStyleSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_BUBBLE_STYLE, false));
        bubbleStyleSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !bubbleStyleSwitch.isChecked();
            bubbleStyleSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_BUBBLE_STYLE, on).commit();
            updateM3GatedSwitches();
            updateTintSwatchEnabled();
            pushConfig();
        });
        bubbleStyleRow.addView(bubbleStyleSwitch);
        root.addView(bubbleStyleRow, lp(-1, -2, 0, dp(8)));

        bubbleColorRow = new LinearLayout(this);
        bubbleColorRow.setOrientation(LinearLayout.HORIZONTAL);
        bubbleColorRow.setPadding(dp(2), dp(2), dp(2), dp(2));
        android.widget.HorizontalScrollView bubbleColorScroll =
                new android.widget.HorizontalScrollView(this);
        bubbleColorScroll.setHorizontalScrollBarEnabled(false);
        bubbleColorScroll.addView(bubbleColorRow);
        root.addView(bubbleColorScroll, lp(-1, dp(48), 0, dp(8)));
        refreshBubbleColorSwatches();

        // 7. 媒体和表情包使用消息气泡
        LinearLayout mediaBubbleRow = new LinearLayout(this);
        mediaBubbleRow.setOrientation(LinearLayout.HORIZONTAL);
        mediaBubbleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView mediaBubbleLabel = new TextView(this);
        mediaBubbleLabel.setText("媒体和表情包使用消息气泡");
        mediaBubbleLabel.setTextSize(16f);
        mediaBubbleLabel.setTextColor(onBg);
        mediaBubbleRow.addView(mediaBubbleLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mediaBubbleSwitch = new M3Switch(this);
        mediaBubbleSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_MEDIA_BUBBLE, false));
        mediaBubbleSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !mediaBubbleSwitch.isChecked();
            mediaBubbleSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_MEDIA_BUBBLE, on).commit();
            pushConfig();
        });
        mediaBubbleRow.addView(mediaBubbleSwitch);
        root.addView(mediaBubbleRow, lp(-1, -2, 0, dp(8)));

        // 7.5 消息气泡小尾巴（默认关闭：纯圆角矩形）
        LinearLayout bubbleTailRow = new LinearLayout(this);
        bubbleTailRow.setOrientation(LinearLayout.HORIZONTAL);
        bubbleTailRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bubbleTailLabel = new TextView(this);
        bubbleTailLabel.setText("消息气泡添加小尾巴");
        bubbleTailLabel.setTextSize(16f);
        bubbleTailLabel.setTextColor(onBg);
        bubbleTailRow.addView(bubbleTailLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bubbleTailSwitch = new M3Switch(this);
        bubbleTailSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_BUBBLE_TAIL, false));
        bubbleTailSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !bubbleTailSwitch.isChecked();
            bubbleTailSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_BUBBLE_TAIL, on).commit();
            pushConfig();
        });
        bubbleTailRow.addView(bubbleTailSwitch);
        root.addView(bubbleTailRow, lp(-1, -2, 0, dp(8)));

        // 7.7 液态玻璃消息气泡（实验，默认关闭）
        LinearLayout bubbleGlassRow = new LinearLayout(this);
        bubbleGlassRow.setOrientation(LinearLayout.HORIZONTAL);
        bubbleGlassRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bubbleGlassLabel = new TextView(this);
        bubbleGlassLabel.setText("液态玻璃消息气泡");
        bubbleGlassLabel.setTextSize(16f);
        bubbleGlassLabel.setTextColor(onBg);
        bubbleGlassRow.addView(bubbleGlassLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bubbleGlassSwitch = new M3Switch(this);
        bubbleGlassSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_BUBBLE_GLASS, false));
        bubbleGlassSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !bubbleGlassSwitch.isChecked();
            bubbleGlassSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_BUBBLE_GLASS, on).commit();
            updateM3GatedSwitches();
            updateTintSwatchEnabled();
            pushConfig();
        });
        bubbleGlassRow.addView(bubbleGlassSwitch);
        root.addView(bubbleGlassRow, lp(-1, -2, 0, dp(8)));

        LinearLayout bubbleGlassTintRow = new LinearLayout(this);
        bubbleGlassTintRow.setOrientation(LinearLayout.HORIZONTAL);
        bubbleGlassTintRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bubbleGlassTintLabel = new TextView(this);
        bubbleGlassTintLabel.setText("液态玻璃消息气泡玻璃染色");
        bubbleGlassTintLabel.setTextSize(16f);
        bubbleGlassTintLabel.setTextColor(onBg);
        bubbleGlassTintRow.addView(bubbleGlassTintLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bubbleGlassTintSwitch = new M3Switch(this);
        bubbleGlassTintSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_BUBBLE_GLASS_TINT, true));
        bubbleGlassTintSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !bubbleGlassTintSwitch.isChecked();
            bubbleGlassTintSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_BUBBLE_GLASS_TINT, on).commit();
            updateTintSwatchEnabled();
            pushConfig();
        });
        bubbleGlassTintRow.addView(bubbleGlassTintSwitch);
        root.addView(bubbleGlassTintRow, lp(-1, -2, 0, dp(8)));

        tintSwatchRow = new LinearLayout(this);
        tintSwatchRow.setOrientation(LinearLayout.HORIZONTAL);
        tintSwatchRow.setPadding(dp(2), dp(2), dp(2), dp(2));
        tintScroll = new android.widget.HorizontalScrollView(this);
        tintScroll.setHorizontalScrollBarEnabled(false);
        tintScroll.addView(tintSwatchRow);
        root.addView(tintScroll, lp(-1, dp(48), 0, dp(8)));
        refreshGlassTintSwatches();
        updateTintSwatchEnabled();

        LinearLayout bubbleNoRimRow = new LinearLayout(this);
        bubbleNoRimRow.setOrientation(LinearLayout.HORIZONTAL);
        bubbleNoRimRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bubbleNoRimLabel = new TextView(this);
        bubbleNoRimLabel.setText("去掉消息气泡描边");
        bubbleNoRimLabel.setTextSize(16f);
        bubbleNoRimLabel.setTextColor(onBg);
        bubbleNoRimRow.addView(bubbleNoRimLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bubbleNoRimSwitch = new M3Switch(this);
        bubbleNoRimSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_BUBBLE_NO_RIM, false));
        bubbleNoRimSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !bubbleNoRimSwitch.isChecked();
            bubbleNoRimSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_BUBBLE_NO_RIM, on).commit();
            pushConfig();
        });
        bubbleNoRimRow.addView(bubbleNoRimSwitch);
        root.addView(bubbleNoRimRow, lp(-1, -2, 0, dp(8)));

        TextView gatedHint = new TextView(this);
        gatedHint.setText("以上选项均可在原生微信列表下使用；仅「余额卡片」需要开启 Material Design。");
        gatedHint.setTextSize(13f);
        gatedHint.setTextColor(onVar);
        root.addView(gatedHint, lp(-1, -2, 0, dp(10)));

        // 8. 每条消息显示发送时间
        LinearLayout messageTimeRow = new LinearLayout(this);
        messageTimeRow.setOrientation(LinearLayout.HORIZONTAL);
        messageTimeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView messageTimeLabel = new TextView(this);
        messageTimeLabel.setText("每条消息显示发送时间（功耗增加）");
        messageTimeLabel.setTextSize(16f);
        messageTimeLabel.setTextColor(onBg);
        messageTimeRow.addView(messageTimeLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        messageTimeSwitch = new M3Switch(this);
        messageTimeSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_MESSAGE_TIME, false));
        messageTimeSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !messageTimeSwitch.isChecked();
            messageTimeSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_MESSAGE_TIME, on).commit();
            pushConfig();
        });
        messageTimeRow.addView(messageTimeSwitch);
        root.addView(messageTimeRow, lp(-1, -2, 0, dp(8)));

        TextView messageTimeHint = new TextView(this);
        messageTimeHint.setText("开启后会在每条消息上方显示时间，滚动时开销更高；默认关闭。");
        messageTimeHint.setTextSize(13f);
        messageTimeHint.setTextColor(onVar);
        root.addView(messageTimeHint, lp(-1, -2, 0, dp(16)));

        // 小功能：表情包与头像等
        root.addView(section("小功能", card, onBg, onVar));

        LinearLayout stickerRoundRow = new LinearLayout(this);
        stickerRoundRow.setOrientation(LinearLayout.HORIZONTAL);
        stickerRoundRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView stickerRoundLabel = new TextView(this);
        stickerRoundLabel.setText("表情包圆角");
        stickerRoundLabel.setTextSize(16f);
        stickerRoundLabel.setTextColor(onBg);
        stickerRoundRow.addView(stickerRoundLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        stickerRoundSwitch = new M3Switch(this);
        stickerRoundSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_STICKER_ROUND, false));
        stickerRoundSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !stickerRoundSwitch.isChecked();
            stickerRoundSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_STICKER_ROUND, on).commit();
            pushConfig();
        });
        stickerRoundRow.addView(stickerRoundSwitch);
        root.addView(stickerRoundRow, lp(-1, -2, 0, dp(8)));

        LinearLayout roundAvatarRow = new LinearLayout(this);
        roundAvatarRow.setOrientation(LinearLayout.HORIZONTAL);
        roundAvatarRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView roundAvatarLabel = new TextView(this);
        roundAvatarLabel.setText("开启圆形头像");
        roundAvatarLabel.setTextSize(16f);
        roundAvatarLabel.setTextColor(onBg);
        roundAvatarRow.addView(roundAvatarLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        roundAvatarSwitch = new M3Switch(this);
        roundAvatarSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_ROUND_AVATAR, false));
        roundAvatarSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !roundAvatarSwitch.isChecked();
            roundAvatarSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_ROUND_AVATAR, on).commit();
            pushConfig();
        });
        roundAvatarRow.addView(roundAvatarSwitch);
        root.addView(roundAvatarRow, lp(-1, -2, 0, dp(8)));

        LinearLayout redPacketRow = new LinearLayout(this);
        redPacketRow.setOrientation(LinearLayout.HORIZONTAL);
        redPacketRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView redPacketLabel = new TextView(this);
        redPacketLabel.setText("红包图标使用MD图标");
        redPacketLabel.setTextSize(16f);
        redPacketLabel.setTextColor(onBg);
        redPacketRow.addView(redPacketLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        redPacketIconSwitch = new M3Switch(this);
        redPacketIconSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_RED_PACKET_ICON, false));
        redPacketIconSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !redPacketIconSwitch.isChecked();
            redPacketIconSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_RED_PACKET_ICON, on).commit();
            pushConfig();
        });
        redPacketRow.addView(redPacketIconSwitch);
        root.addView(redPacketRow, lp(-1, -2, 0, dp(8)));

        // 开启余额卡片显示（被动采样，默认关闭，开启前二次确认）
        // Material Design 总开关（只影响余额卡片等 MD 页面功能）
        root.addView(section("Material Design", card, onBg, onVar));

        LinearLayout nativeRow = new LinearLayout(this);
        nativeRow.setOrientation(LinearLayout.HORIZONTAL);
        nativeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nativeLabel = new TextView(this);
        nativeLabel.setText("开启 Material Design（实验）");
        nativeLabel.setTextSize(16f);
        nativeLabel.setTextColor(onBg);
        nativeRow.addView(nativeLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        M3Switch nativeSwitch = new M3Switch(this);
        nativeSwitchField = nativeSwitch;
        // Checked = Material Design (custom list); unchecked = WeChat native.
        nativeSwitch.setCheckedNoAnim(!getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_NATIVE, true));
        nativeSwitch.setOnClickListener(v -> {
            userToggled = true;
            boolean on = !nativeSwitch.isChecked();
            nativeSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_NATIVE, !on).apply();
            updateM3GatedSwitches();
            pushConfig();
        });
        nativeRow.addView(nativeSwitch);
        root.addView(nativeRow, lp(-1, -2, 0, dp(8)));

        LinearLayout balanceRow = new LinearLayout(this);
        balanceRow.setOrientation(LinearLayout.HORIZONTAL);
        balanceRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView balanceLabel = new TextView(this);
        balanceLabel.setText("开启余额卡片显示");
        balanceLabel.setTextSize(16f);
        balanceLabel.setTextColor(onBg);
        balanceRow.addView(balanceLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        balanceCardSwitch = new M3Switch(this);
        balanceCardSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_BALANCE_CARD, false));
        balanceCardSwitch.setOnClickListener(v -> {
            if (balanceCardSwitch.isChecked()) {
                balanceCardSwitch.setCheckedNoAnim(false);
                getSharedPreferences(PREFS, 0).edit()
                        .putBoolean(KEY_BALANCE_CARD, false).commit();
                pushConfig();
            } else {
                showBalanceWarning();
            }
        });
        balanceRow.addView(balanceCardSwitch);
        root.addView(balanceRow, lp(-1, -2, 0, dp(8)));

        TextView balanceHint = new TextView(this);
        balanceHint.setText("仅对已获取的数据采样，需要手动刷新");
        balanceHint.setTextSize(13f);
        balanceHint.setTextColor(onVar);
        root.addView(balanceHint, lp(-1, -2, 0, dp(16)));

        // 动态色彩
        root.addView(section("动态色彩", card, onBg, onVar));

        LinearLayout monetRow = new LinearLayout(this);
        monetRow.setOrientation(LinearLayout.HORIZONTAL);
        monetRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView monetLabel = new TextView(this);
        monetLabel.setText("莫奈取色");
        monetLabel.setTextSize(16f);
        monetLabel.setTextColor(onBg);
        monetRow.addView(monetLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        monetSwitch = new M3Switch(this);
        monetSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_MONET, false));
        monetSwitch.setOnClickListener(v -> {
            boolean on = !monetSwitch.isChecked();
            monetSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_MONET, on).apply();
            refreshSwatches();
            pushConfig();
            recreate();
        });
        monetRow.addView(monetSwitch);
        root.addView(monetRow, lp(-1, -2, 0, dp(4)));

        TextView monetHint = new TextView(this);
        monetHint.setText("关闭后使用下方色卡；默认微信绿。");
        monetHint.setTextSize(13f);
        monetHint.setTextColor(onVar);
        root.addView(monetHint, lp(-1, -2, 0, dp(10)));

        android.widget.HorizontalScrollView swatchScroll =
                new android.widget.HorizontalScrollView(this);
        swatchScroll.setHorizontalScrollBarEnabled(false);
        swatchRow = new LinearLayout(this);
        swatchRow.setOrientation(LinearLayout.HORIZONTAL);
        swatchRow.setPadding(dp(2), dp(2), dp(2), dp(2));
        swatchScroll.addView(swatchRow);
        root.addView(swatchScroll, lp(-1, dp(56), 0, dp(16)));

        selectedSeed = getSharedPreferences(PREFS, 0).getInt(KEY_SEED, DEFAULT_SEED);
        refreshSwatches();

        // 冲突检测
        root.addView(section("冲突检测", card, onBg, onVar));

        conflictStatus = new TextView(this);
        conflictStatus.setText("正在检测 WeChat-LiquidGlass…");
        conflictStatus.setTextSize(14f);
        conflictStatus.setTextColor(onVar);
        root.addView(conflictStatus, lp(-1, -2, 0, dp(8)));

        LinearLayout autoConflictRow = new LinearLayout(this);
        autoConflictRow.setOrientation(LinearLayout.HORIZONTAL);
        autoConflictRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView autoConflictLabel = new TextView(this);
        autoConflictLabel.setText("检测到" + NAV_BAR_MODULE + "时自动停用");
        autoConflictLabel.setTextSize(16f);
        autoConflictLabel.setTextColor(onBg);
        autoConflictRow.addView(autoConflictLabel, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        autoConflictSwitch = new M3Switch(this);
        autoConflictSwitch.setCheckedNoAnim(getSharedPreferences(PREFS, 0)
                .getBoolean(KEY_AUTO_CONFLICT, true));
        autoConflictSwitch.setOnClickListener(v -> {
            boolean on = !autoConflictSwitch.isChecked();
            autoConflictSwitch.setChecked(on);
            getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_AUTO_CONFLICT, on).apply();
            if (on) {
                checkConflictAsync(false);
            }
        });
        autoConflictRow.addView(autoConflictSwitch);
        root.addView(autoConflictRow, lp(-1, -2, 0, dp(8)));

        Button conflictButton = newSettingsButton(false);
        conflictButton.setText("检测并停用" + NAV_BAR_MODULE);
        conflictButton.setAllCaps(false);
        conflictButton.setTextSize(15f);
        conflictButton.setOnClickListener(v -> checkConflictAsync(true));
        styleButton(conflictButton, false);
        root.addView(conflictButton, lp(-1, dp(72), 0, dp(8)));

        updateM3GatedSwitches();

        ScrollView glassScroll = createSettingsScroll(bg, miuix);
        ScrollView materialScroll = createSettingsScroll(bg, miuix);
        ScrollView otherScroll = createSettingsScroll(bg, miuix);
        LinearLayout glassRoot = (LinearLayout) glassScroll.getChildAt(0);
        LinearLayout materialRoot = (LinearLayout) materialScroll.getChildAt(0);
        LinearLayout otherRoot = (LinearLayout) otherScroll.getChildAt(0);

        addPageHeader(materialRoot, "Material Design", "界面与配色");
        addPageHeader(otherRoot, "其他", "聊天、表情与运行状态");
        routeSettingsRoot(root, glassRoot, materialRoot, otherRoot);

        View glassPage = miuix
                ? new MiuixGlassSettingsView(this, this::pushConfig)
                : glassScroll;
        View aboutPage = miuix
                ? new MiuixAboutView(this, moduleVersion())
                : new AboutPageView(this, moduleVersion());
        pages = new View[]{glassPage, materialScroll, otherScroll, aboutPage};

        FrameLayout shell = new FrameLayout(this);
        shell.setBackgroundColor(bg);
        shell.setClipChildren(false);
        FrameLayout contentHost = new FrameLayout(this);
        for (int i = 0; i < pages.length; i++) {
            View page = pages[i];
            contentHost.addView(page, new FrameLayout.LayoutParams(-1, -1));
            page.setVisibility(i == 0 ? View.VISIBLE : View.GONE);
        }
        shell.addView(contentHost, new FrameLayout.LayoutParams(-1, -1));

        int navActive = miuix ? Miuix.text(this) : scheme.primary;
        int navInactive = miuix ? Miuix.secondary(this) : scheme.onSurfaceVariant;
        int navAccent = miuix ? Miuix.accent(this) : scheme.primary;
        int navContainer = miuix
                ? (night ? 0x66121212 : 0x66FAFAFA)
                : withAlpha(scheme.surfaceContainer, 0x66);
        navView = new LiquidBottomNavView(this, contentHost, navActive, navInactive,
                navAccent, navContainer, !night);
        navView.setOnTabSelected(index -> switchPage(index));
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                dp(360), dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        navLp.bottomMargin = dp(16);
        shell.addView(navView, navLp);
        setContentView(shell);

        for (View page : pages) {
            if (page instanceof ScrollView) {
                ((ScrollView) page).setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
                    if (navView != null) {
                        navView.refreshBackdrop();
                    }
                });
            }
        }
        navView.post(() -> {
            if (navView != null) {
                navView.refreshBackdrop();
            }
        });

        if (getIntent().getBooleanExtra("show_about", false)) {
            getIntent().removeExtra("show_about");
            switchPage(PAGE_ABOUT);
        }

        registerStateReceiver();
        refreshStatus();
        checkConflictAsync(false);
        DebugConfig.syncDebugProp(this);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private ScrollView createSettingsScroll(int bg, boolean miuix) {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setClipToPadding(false);
        if (miuix) {
            scroll.setPadding(dp(12), statusBarHeight() + dp(12), dp(12), 0);
        }
        LinearLayout pageRoot = new LinearLayout(this);
        pageRoot.setOrientation(LinearLayout.VERTICAL);
        int pad = miuix ? dp(16) : dp(20);
        if (miuix) {
            pageRoot.setPadding(pad, dp(18), pad, dp(122));
        } else {
            pageRoot.setPadding(pad, dp(28) + statusBarHeight(), pad, dp(122));
        }
        scroll.addView(pageRoot);
        return scroll;
    }

    private void addPageHeader(LinearLayout root, String titleText, String subtitleText) {
        TextView title = new TextView(this);
        title.setText(titleText);
        title.setTextSize(30f);
        title.setTextColor(Miuix.text(this));
        title.setGravity(Gravity.START);
        root.addView(title, lp(-1, -2, 0, dp(4)));

        TextView sub = new TextView(this);
        sub.setText(subtitleText);
        sub.setTextSize(14f);
        sub.setTextColor(Miuix.secondary(this));
        root.addView(sub, lp(-1, -2, 0, dp(24)));
    }

    private void routeSettingsRoot(LinearLayout buildRoot, LinearLayout glassRoot,
                                   LinearLayout materialRoot, LinearLayout otherRoot) {
        List<View> children = new ArrayList<>();
        for (int i = 0; i < buildRoot.getChildCount(); i++) {
            children.add(buildRoot.getChildAt(i));
        }
        buildRoot.removeAllViews();
        int currentTarget = PAGE_OTHER;
        for (View child : children) {
            Object tag = child.getTag();
            if (tag instanceof String) {
                String value = (String) tag;
                if (value.startsWith(PAGE_TAG_PREFIX)) {
                    int page = parsePage(value.substring(PAGE_TAG_PREFIX.length()));
                    addToPage(child, page, glassRoot, materialRoot, otherRoot);
                    continue;
                }
                if (value.startsWith(SECTION_TAG_PREFIX)) {
                    currentTarget = pageForSection(
                            value.substring(SECTION_TAG_PREFIX.length()));
                }
            }
            addToPage(child, currentTarget, glassRoot, materialRoot, otherRoot);
        }
    }

    private void addToPage(View child, int page, LinearLayout glassRoot,
                           LinearLayout materialRoot, LinearLayout otherRoot) {
        LinearLayout target;
        if (page == PAGE_GLASS) {
            target = glassRoot;
        } else if (page == PAGE_MATERIAL) {
            target = materialRoot;
        } else {
            target = otherRoot;
        }
        target.addView(child);
    }

    private int parsePage(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Throwable ignored) {
            return PAGE_OTHER;
        }
    }

    private int pageForSection(String name) {
        if ("液态玻璃".equals(name)
                || "聊天页液态玻璃背景壁纸".equals(name)) {
            return PAGE_GLASS;
        }
        if ("Material Design".equals(name)
                || "动态色彩".equals(name)) {
            return PAGE_MATERIAL;
        }
        if ("会话分类".equals(name)) {
            return PAGE_OTHER;
        }
        return PAGE_OTHER;
    }

    private boolean userToggled;
    private android.content.BroadcastReceiver stateReceiver;

    private void sendQuery() {
        try {
            Intent intent = new Intent(ACTION_QUERY);
            intent.setPackage("com.tencent.mm");
            sendBroadcast(intent);
        } catch (Throwable ignored) {
        }
    }

    /** WeChat replies with its real state, so the switches never lie. */
    private int versionTapCount;
    private long versionTapLast;

    private void onVersionTap() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - versionTapLast > 1000L) {
            versionTapCount = 0;
        }
        versionTapLast = now;
        versionTapCount++;
        if (versionTapCount >= 2) {
            versionTapCount = 0;
            showEasterEgg();
        }
    }

    private void showEasterEgg() {
        android.graphics.drawable.Drawable image =
                getResources().getDrawable(R.drawable.easter_egg, getTheme());
        if (Miuix.enabled(this)) {
            MiuixDialogs.showEasterEgg(this, image);
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        ImageView imageView = new ImageView(this);
        imageView.setAdjustViewBounds(true);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setMaxHeight(dp(420));
        imageView.setImageDrawable(image);
        box.addView(imageView, new LinearLayout.LayoutParams(-1, -2));
        com.wechatglass.m3.M3EDialog.show(this, null, box, "好", null,
                null, null, null, null, false);
    }

    /** Reads the version from the package manager so no generated class is needed. */
    private String moduleVersion() {
        try {
            android.content.pm.PackageInfo info = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            long code = android.os.Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            return info.versionName + "  (" + code + ")";
        } catch (Throwable throwable) {
            return "?";
        }
    }

    private void registerStateReceiver() {
        stateReceiver = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(android.content.Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                stateReceived = true;
                android.util.Log.i("WeChatGlassGui", "STATE received");
                if (statusInjectValue != null) {
                    setStatusValue(statusInjectValue, "已注入微信", true);
                }
                if (!prerequisitesBypassed
                        && (!prerequisitesSatisfied || prerequisiteDialog != null)) {
                    ensurePrerequisites();
                }
                if (userToggled) {
                    return;
                }
                boolean glass = intent.getBooleanExtra("glass", true);
                boolean nativeList = intent.getBooleanExtra("native_list", true);
                if (nativeSwitchField != null) {
                    nativeSwitchField.setCheckedNoAnim(!nativeList);
                }
                if (intent.hasExtra("message_time")) {
                    boolean messageTime = intent.getBooleanExtra("message_time", false);
                    if (messageTimeSwitch != null) {
                        messageTimeSwitch.setCheckedNoAnim(messageTime);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_MESSAGE_TIME, messageTime).apply();
                }
                if (intent.hasExtra("round_avatar")) {
                    boolean roundAvatar = intent.getBooleanExtra("round_avatar", true);
                    if (roundAvatarSwitch != null) {
                        roundAvatarSwitch.setCheckedNoAnim(roundAvatar);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_ROUND_AVATAR, roundAvatar).apply();
                }
                if (intent.hasExtra("media_bubble")) {
                    boolean mediaBubble = intent.getBooleanExtra("media_bubble", true);
                    if (mediaBubbleSwitch != null) {
                        mediaBubbleSwitch.setCheckedNoAnim(mediaBubble);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_MEDIA_BUBBLE, mediaBubble).apply();
                }
                if (intent.hasExtra("bubble_tail")) {
                    boolean tail = intent.getBooleanExtra("bubble_tail", false);
                    if (bubbleTailSwitch != null) {
                        bubbleTailSwitch.setCheckedNoAnim(tail);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_BUBBLE_TAIL, tail).apply();
                }
                if (intent.hasExtra("chat_text_white")) {
                    boolean white = intent.getBooleanExtra("chat_text_white", false);
                    if (chatTextWhiteSwitch != null) {
                        chatTextWhiteSwitch.setCheckedNoAnim(white);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_CHAT_TEXT_WHITE, white).apply();
                }
                if (intent.hasExtra("red_packet_icon")) {
                    boolean md = intent.getBooleanExtra("red_packet_icon", false);
                    if (redPacketIconSwitch != null) {
                        redPacketIconSwitch.setCheckedNoAnim(md);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_RED_PACKET_ICON, md).apply();
                }
                if (intent.hasExtra("bubble_glass")) {
                    boolean on = intent.getBooleanExtra("bubble_glass", false);
                    if (bubbleGlassSwitch != null) {
                        bubbleGlassSwitch.setCheckedNoAnim(on);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_BUBBLE_GLASS, on).apply();
                    updateM3GatedSwitches();
                    updateTintSwatchEnabled();
                }
                if (intent.hasExtra("bubble_glass_tint")) {
                    boolean on = intent.getBooleanExtra("bubble_glass_tint", true);
                    if (bubbleGlassTintSwitch != null) {
                        bubbleGlassTintSwitch.setCheckedNoAnim(on);
                    }
                    updateTintSwatchEnabled();
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_BUBBLE_GLASS_TINT, on).apply();
                }
                if (intent.hasExtra("bubble_no_rim")) {
                    boolean on = intent.getBooleanExtra("bubble_no_rim", false);
                    if (bubbleNoRimSwitch != null) {
                        bubbleNoRimSwitch.setCheckedNoAnim(on);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_BUBBLE_NO_RIM, on).apply();
                }
                if (intent.hasExtra("bubble_style")) {
                    boolean on = intent.getBooleanExtra("bubble_style", false);
                    if (bubbleStyleSwitch != null) {
                        bubbleStyleSwitch.setCheckedNoAnim(on);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_BUBBLE_STYLE, on).apply();
                    updateM3GatedSwitches();
                    updateTintSwatchEnabled();
                }
                if (intent.hasExtra("bubble_color")) {
                    int color = intent.getIntExtra("bubble_color", 0xFF07C160);
                    getSharedPreferences(PREFS, 0).edit()
                            .putInt(KEY_BUBBLE_COLOR, color).apply();
                    refreshBubbleColorSwatches();
                }
                if (intent.hasExtra("sticker_round")) {
                    boolean on = intent.getBooleanExtra("sticker_round", false);
                    if (stickerRoundSwitch != null) {
                        stickerRoundSwitch.setCheckedNoAnim(on);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_STICKER_ROUND, on).apply();
                }
                if (intent.hasExtra(KEY_CONVERSATION_GROUPING)) {
                    boolean unified = intent.getBooleanExtra(
                            KEY_CONVERSATION_GROUPING, false);
                    if (unifiedListSwitch != null) {
                        unifiedListSwitch.setCheckedNoAnim(unified);
                    }
                    getSharedPreferences(PREFS, 0).edit()
                            .putBoolean(KEY_CONVERSATION_GROUPING, unified).apply();
                }
                updateM3GatedSwitches();
                if (!intent.hasExtra("color_monet") && !intent.hasExtra("color_seed")) {
                    return;
                }
                boolean monet = intent.getBooleanExtra("color_monet", false);
                int seed = intent.getIntExtra("color_seed", DEFAULT_SEED);
                boolean changed = selectedSeed != seed
                        || (monetSwitch != null && monetSwitch.isChecked() != monet);
                selectedSeed = seed;
                if (monetSwitch != null) {
                    monetSwitch.setCheckedNoAnim(monet);
                }
                getSharedPreferences(PREFS, 0).edit()
                        .putBoolean(KEY_MONET, monet)
                        .putInt(KEY_SEED, seed)
                        .apply();
                refreshSwatches();
                if (changed) {
                    recreate();
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_STATE);
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stateReceiver, filter,
                    android.content.Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(stateReceiver, filter);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (hasResumed) {
            refreshStatus();
        } else {
            hasResumed = true;
        }
        UpdateChecker.maybeAutoCheck(this);
    }

    @Override
    protected void onDestroy() {
        if (stateReceiver != null) {
            try {
                unregisterReceiver(stateReceiver);
            } catch (Throwable ignored) {
            }
            stateReceiver = null;
        }
        super.onDestroy();
    }

    /** Sends both switches to WeChat's process. */
    void pushConfig() {
        try {
            Intent intent = new Intent(ACTION);
            intent.setPackage("com.tencent.mm");
            intent.putExtra("glass", true);
            intent.putExtra("native_list",
                    !(nativeSwitchField != null && nativeSwitchField.isChecked()));
            intent.putExtra("color_monet",
                    monetSwitch == null || monetSwitch.isChecked());
            intent.putExtra("color_seed", selectedSeed);
            intent.putExtra("message_time",
                    messageTimeSwitch != null && messageTimeSwitch.isChecked());
            intent.putExtra("round_avatar",
                    roundAvatarSwitch != null && roundAvatarSwitch.isChecked());
            intent.putExtra("media_bubble",
                    mediaBubbleSwitch != null && mediaBubbleSwitch.isChecked());
            intent.putExtra("bubble_tail",
                    bubbleTailSwitch != null && bubbleTailSwitch.isChecked());
            intent.putExtra("chat_text_white",
                    chatTextWhiteSwitch != null && chatTextWhiteSwitch.isChecked());
            intent.putExtra("red_packet_icon",
                    redPacketIconSwitch != null && redPacketIconSwitch.isChecked());
            intent.putExtra("bubble_glass",
                    bubbleGlassSwitch != null && bubbleGlassSwitch.isChecked());
            intent.putExtra("bubble_glass_tint",
                    bubbleGlassTintSwitch != null && bubbleGlassTintSwitch.isChecked());
            intent.putExtra("bubble_no_rim",
                    bubbleNoRimSwitch != null && bubbleNoRimSwitch.isChecked());
            intent.putExtra("bubble_glass_tint_color",
                    getSharedPreferences(PREFS, 0)
                            .getInt(KEY_BUBBLE_GLASS_TINT_COLOR, 0xFF07C160));
            intent.putExtra("sticker_round",
                    stickerRoundSwitch != null && stickerRoundSwitch.isChecked());
            intent.putExtra("bubble_style",
                    bubbleStyleSwitch != null && bubbleStyleSwitch.isChecked());
            intent.putExtra("bubble_color",
                    getSharedPreferences(PREFS, 0)
                            .getInt(KEY_BUBBLE_COLOR, 0xFF07C160));
            android.content.SharedPreferences glassPrefs = getSharedPreferences(PREFS, 0);
            intent.putExtra("glass_blur_dp", glassPrefs.getInt(KEY_GLASS_BLUR, 12));
            intent.putExtra("glass_refraction_dp",
                    glassPrefs.getInt(KEY_GLASS_REFRACTION, 38));
            intent.putExtra("glass_amount_pct", glassPrefs.getInt(KEY_GLASS_AMOUNT, 140));
            intent.putExtra("glass_wash_alpha", glassPrefs.getInt(KEY_GLASS_WASH, 51));
            intent.putExtra("balance_card",
                    balanceCardSwitch != null && balanceCardSwitch.isChecked());
            intent.putExtra(KEY_CONVERSATION_GROUPING,
                    unifiedListSwitch != null && unifiedListSwitch.isChecked());
            intent.putExtra("anti_revoke",
                    antiRevokeSwitch != null && antiRevokeSwitch.isChecked());
            intent.putExtra(DebugConfig.KEY_DEBUG_MODE,
                    DebugConfig.debugMode(this));
            intent.putExtra(DebugConfig.KEY_DEBUG_XLOG,
                    DebugConfig.xlogLogcat(this));
            intent.putExtra(DebugConfig.KEY_DEBUG_VERBOSE,
                    DebugConfig.moduleDebugMode(this) && DebugConfig.moduleVerbose(this));
            intent.putExtra(DebugConfig.KEY_DEBUG_INCLUDE_TEXT,
                    DebugConfig.includeText(this));
            sendBroadcast(intent);
            // Verify against the actual WeChat-side prefs instead of trusting
            // the local switch forever. This also refreshes the injection
            // status after a configuration change.
            new android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            userToggled = false;
                            sendQuery();
                        }
                    }, 400L);
        } catch (Throwable ignored) {
        }
    }

    /** One labelled M3 Expressive slider row for the liquid-glass tuning. */
    private void addGlassSlider(LinearLayout root, int onBg, String label, String key,
                                int min, int max, int def) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setTextSize(15f);
        title.setTextColor(onBg);
        int value = getSharedPreferences(PREFS, 0).getInt(key, def);
        value = Math.max(min, Math.min(max, value));
        title.setText(label + "：" + value);
        com.google.android.material.slider.Slider slider =
                new com.google.android.material.slider.Slider(this);
        slider.setValueFrom(min);
        slider.setValueTo(max);
        slider.setStepSize(1f);
        slider.setValue(value);
        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(this);
        slider.setTrackActiveTintList(
                android.content.res.ColorStateList.valueOf(scheme.primary));
        slider.setThumbTintList(
                android.content.res.ColorStateList.valueOf(scheme.primary));
        slider.setTrackInactiveTintList(
                android.content.res.ColorStateList.valueOf(scheme.surfaceContainerHighest));
        slider.addOnChangeListener((s, v, fromUser) ->
                title.setText(label + "：" + Math.round(v)));
        slider.addOnSliderTouchListener(
                new com.google.android.material.slider.Slider.OnSliderTouchListener() {
                    @Override
                    public void onStartTrackingTouch(
                            com.google.android.material.slider.Slider s) {
                    }

                    @Override
                    public void onStopTrackingTouch(
                            com.google.android.material.slider.Slider s) {
                        int rounded = Math.round(s.getValue());
                        userToggled = true;
                        getSharedPreferences(PREFS, 0).edit()
                                .putInt(key, rounded).apply();
                        pushConfig();
                    }
                });
        box.addView(title, lp(-1, -2, 0, 0));
        box.addView(slider, lp(-1, -2, 0, 0));
        root.addView(box, lp(-1, -2, 0, dp(6)));
    }

    private Button newSettingsButton(boolean filled) {
        if (Miuix.enabled(this)) {
            return new Button(this);
        }
        int style = filled
                ? com.google.android.material.R.attr.materialButtonStyle
                : com.google.android.material.R.attr.materialButtonTonalStyle;
        return new com.google.android.material.button.MaterialButton(this, null, style);
    }

    private void styleButton(Button button, boolean filled) {
        button.setAllCaps(false);
        button.setTextSize(15f);
        if (!Miuix.enabled(this)) {
            com.wechatglass.m3.M3ColorScheme scheme =
                    com.wechatglass.m3.M3Theme.colors(this);
            if (button instanceof com.google.android.material.button.MaterialButton) {
                com.google.android.material.button.MaterialButton materialButton =
                        (com.google.android.material.button.MaterialButton) button;
                materialButton.setBackgroundTintList(
                        android.content.res.ColorStateList.valueOf(
                                filled ? scheme.primary : scheme.primaryContainer));
                materialButton.setTextColor(
                        filled ? scheme.onPrimary : scheme.onPrimaryContainer);
                return;
            }
            button.setTextColor(filled ? scheme.onPrimary : scheme.onPrimaryContainer);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(filled ? scheme.primary : scheme.primaryContainer);
            bg.setCornerRadius(dp(20));
            button.setBackground(bg);
            button.setMinHeight(dp(72));
            button.setPadding(dp(16), dp(10), dp(16), dp(10));
            return;
        }
        boolean night = Miuix.dark(this);
        int accent = Miuix.accent(this);
        int soft = night ? 0xFF23324A : 0xFFE8F0FF;
        button.setTextColor(filled ? Color.WHITE : accent);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(filled ? accent : soft);
        bg.setCornerRadius(dp(16));
        button.setBackground(bg);
        button.setMinHeight(dp(56));
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
    }

    private void refreshSwatches() {
        if (swatchRow == null) {
            return;
        }
        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(this);
        boolean monet = monetSwitch != null && monetSwitch.isChecked();
        swatchRow.removeAllViews();
        for (int i = 0; i < SEED_COLORS.length; i++) {
            final int seed = SEED_COLORS[i];
            View swatch = new View(this);
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(seed);
            boolean selected = !monet && (seed == selectedSeed);
            dot.setStroke(dp(selected ? 3 : 1),
                    selected ? scheme.onSurface : scheme.outlineVariant);
            swatch.setBackground(dot);
            swatch.setAlpha(monet ? 0.45f : 1f);
            swatch.setContentDescription(SEED_NAMES[i]);
            swatch.setOnClickListener(v -> selectSeed(seed));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(44), dp(44));
            p.setMargins(dp(6), dp(4), dp(6), dp(4));
            swatchRow.addView(swatch, p);
        }
    }

    private void selectSeed(int seed) {
        selectedSeed = seed;
        getSharedPreferences(PREFS, 0).edit().putInt(KEY_SEED, seed).apply();
        if (monetSwitch != null && monetSwitch.isChecked()) {
            monetSwitch.setChecked(false);
            getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_MONET, false).apply();
        }
        refreshSwatches();
        pushConfig();
        recreate();
    }

    private void buildStatusCard(LinearLayout root, int card, int onBg, int onVar) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(card);
        bg.setCornerRadius(dp(28));
        box.setBackground(bg);
        box.setPadding(dp(20), dp(16), dp(20), dp(10));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("运行状态");
        title.setTextSize(16f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setTextColor(onBg);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView refresh = new TextView(this);
        refresh.setText("刷新");
        refresh.setTextSize(13f);
        refresh.setTextColor(onVar);
        refresh.setPadding(dp(12), dp(6), dp(4), dp(6));
        refresh.setOnClickListener(v -> refreshStatus());
        header.addView(refresh);
        box.addView(header);

        statusRootValue = statusValueView(onBg);
        statusInjectValue = statusValueView(onBg);
        statusConflictValue = statusValueView(onBg);
        statusScopeValue = statusValueView(onBg);
        box.addView(statusRow("Root", statusRootValue, onVar));
        box.addView(statusRow("LSPosed 作用域", statusScopeValue, onVar));
        box.addView(statusRow("LSPosed 注入", statusInjectValue, onVar));
        box.addView(statusRow("导航栏模块冲突", statusConflictValue, onVar));

        root.addView(box, lp(-1, -2, 0, dp(16)));
    }

    private TextView statusValueView(int onBg) {
        TextView value = new TextView(this);
        value.setTextSize(13f);
        value.setTextColor(onBg);
        value.setGravity(Gravity.END);
        value.setMaxLines(2);
        return value;
    }

    private LinearLayout statusRow(String label, TextView value, int onVar) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));
        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(14f);
        name.setTextColor(onVar);
        row.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(value);
        return row;
    }

    private void refreshStatus() {
        if (statusRootValue == null) {
            return;
        }
        final int generation = ++statusGeneration;
        statusRootValue.setText("检测中…");
        if (statusScopeValue != null) {
            statusScopeValue.setText("检测中…");
        }
        statusInjectValue.setText("等待微信回应…");
        statusConflictValue.setText("检测中…");
        stateReceived = false;
        sendQuery();
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final ConflictGuard.Status status = ConflictGuard.detect(app);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (generation != statusGeneration) {
                            return;
                        }
                        setStatusValue(statusRootValue,
                                status.root ? "已授权" : "未授权", status.root);
                        if (!status.installed) {
                            setStatusValue(statusConflictValue, "未安装导航栏模块", true);
                        } else if (status.conflict()) {
                            setStatusValue(statusConflictValue, "导航栏模块仍勾选微信", false);
                        } else {
                            setStatusValue(statusConflictValue, "无冲突（未勾选微信）", true);
                        }
                    }
                });
            }
        }, "wxglass-status").start();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if (generation != statusGeneration) {
                    return;
                }
                if (!stateReceived) {
                    setStatusValue(statusInjectValue, "未注入 / 微信未运行", false);
                }
                ensurePrerequisites();
            }
        }, 1800);
    }

    /**
     * The App cannot be used without root and the LSPosed module/scope for
     * this user. The dialog has no cancel action, no back dismiss and no
     * outside-touch dismiss.
     */
    private void ensurePrerequisites() {
        if (!prerequisitesBypassed
                && getSharedPreferences(PREFS, 0).getBoolean(KEY_PREREQ_SKIP, false)) {
            prerequisitesBypassed = true;
        }
        if (prerequisiteChecking) {
            return;
        }
        prerequisiteChecking = true;
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final PrerequisiteGuard.Status status =
                        PrerequisiteGuard.check(app, stateReceived);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        prerequisiteChecking = false;
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        // The STATE broadcast may have arrived while the root
                        // check was running; re-evaluate before showing a block.
                        if (!status.ok() && status.root && !status.injected
                                && stateReceived) {
                            ensurePrerequisites();
                            return;
                        }
                        if (statusScopeValue != null) {
                            setStatusValue(statusScopeValue,
                                    PrerequisiteGuard.summary(status), status.ok());
                        }
                        if (statusInjectValue != null) {
                            if (status.injected || stateReceived) {
                                setStatusValue(statusInjectValue, "已注入微信", true);
                            } else if (status.scope) {
                                setStatusValue(statusInjectValue, "等待微信启动", true);
                            } else {
                                setStatusValue(statusInjectValue, "未检测到注入", false);
                            }
                        }
                        prerequisitesSatisfied = status.ok();
                        // Detection is informational only: never block the App
                        // with a prerequisite dialog.
                        dismissPrerequisiteDialog();
                    }
                });
            }
        }, "wxglass-prereq").start();
    }

    private void showPrerequisiteDialog(final PrerequisiteGuard.Status status) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        dismissPrerequisiteDialog();
        String title = status.root ? "需要 LSPosed 作用域" : "需要 Root 权限";
        String message = PrerequisiteGuard.blockingMessage(status);
        Runnable retry = new Runnable() {
            @Override
            public void run() {
                ensurePrerequisites();
            }
        };
        Runnable exit = new Runnable() {
            @Override
            public void run() {
                finish();
            }
        };
        final Runnable bypass = new Runnable() {
            @Override
            public void run() {
                prerequisitesBypassed = true;
                getSharedPreferences(PREFS, 0).edit()
                        .putBoolean(KEY_PREREQ_SKIP, true).commit();
                dismissPrerequisiteDialog();
                ensurePrerequisites();
            }
        };
        android.app.Dialog dialog;
        if (Miuix.enabled(this)) {
            dialog = MiuixDialogs.showMessageWithFooter(this, title, message,
                    "我已经给予", bypass, "重试", retry, "退出", exit,
                    true, false, false);
        } else {
            com.wechatglass.m3.M3ColorScheme scheme =
                    com.wechatglass.m3.M3Theme.colors(this);
            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            TextView body = new TextView(this);
            com.wechatglass.m3.M3Type.apply(body,
                    com.wechatglass.m3.M3Type.BODY_MEDIUM);
            body.setText(message);
            body.setTextColor(scheme.onSurfaceVariant);
            content.addView(body, new LinearLayout.LayoutParams(-1, -2));
            TextView footer = new TextView(this);
            com.wechatglass.m3.M3Type.apply(footer,
                    com.wechatglass.m3.M3Type.BODY_SMALL);
            footer.setText("我已经给予");
            footer.setTextColor(scheme.primary);
            footer.setPadding(0, dp(12), 0, 0);
            footer.setClickable(true);
            footer.setFocusable(true);
            footer.setOnClickListener(v -> bypass.run());
            content.addView(footer, new LinearLayout.LayoutParams(-1, -2));
            dialog = com.wechatglass.m3.M3EDialog.show(this, title, content,
                    "重试", retry, null, null, "退出", exit, true, false);
        }
        prerequisiteDialog = dialog;
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
    }

    private void dismissPrerequisiteDialog() {
        if (prerequisiteDialog == null) {
            return;
        }
        try {
            prerequisiteDialog.dismiss();
        } catch (Throwable ignored) {
        }
        prerequisiteDialog = null;
    }

    private void setStatusValue(TextView value, String text, boolean ok) {
        if (value == null) {
            return;
        }
        value.setText("● " + text);
        value.setTextColor(ok ? com.wechatglass.m3.M3Theme.colors(this).primary
                : com.wechatglass.m3.M3Theme.colors(this).error);
    }

    private void checkConflictAsync(boolean manual) {
        if (conflictCheckRunning) {
            return;
        }
        conflictCheckRunning = true;
        if (conflictStatus != null) {
            conflictStatus.setText(manual ? "正在检测并停用…" : "正在检测 WeChat-LiquidGlass…");
        }
        final boolean allowAuto = autoConflictSwitch == null || autoConflictSwitch.isChecked();
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                ConflictGuard.Status status = ConflictGuard.detect(app);
                boolean disabled = false;
                if (status.installed && status.conflict() && (manual || allowAuto)) {
                    disabled = ConflictGuard.disableWeChatScope(app);
                    if (disabled) {
                        status = ConflictGuard.detect(app);
                    }
                }
                final ConflictGuard.Status result = status;
                final boolean didDisable = disabled;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        conflictCheckRunning = false;
                        showConflictStatus(result, didDisable);
                    }
                });
            }
        }, "wxglass-conflict").start();
    }

    private void showConflictStatus(ConflictGuard.Status status, boolean disabled) {
        if (conflictStatus == null) {
            return;
        }
        if (!status.installed) {
            conflictStatus.setText("未检测到 " + NAV_BAR_MODULE + "，无冲突。");
            return;
        }
        if (disabled && !status.conflict()) {
            conflictStatus.setText("已移除" + NAV_BAR_MODULE + "的微信作用域；QQ 作用域保留。\n"
                    + "请点下方「强制停止微信」再重新打开，整合后的底栏才会接管。");
            return;
        }
        if (!status.root) {
            conflictStatus.setText("已安装" + NAV_BAR_MODULE + "；模块 App 没有 root 权限，无法自动检查。\n"
                    + "请在 LSPosed 里确认 " + ConflictGuard.ORIGINAL
                    + " 只勾选 QQ、不勾选微信。");
            return;
        }
        if (status.lspctl == null) {
            conflictStatus.setText("已安装" + NAV_BAR_MODULE + "，但有 root 也没找到 LSPosed 的 lspctl。\n"
                    + "请在 LSPosed 里只取消 " + ConflictGuard.ORIGINAL
                    + " 的微信作用域，保留 QQ。");
            return;
        }
        if (status.conflict()) {
            conflictStatus.setText("检测到" + NAV_BAR_MODULE + "勾选了微信。\n"
                    + "自动移除微信作用域失败（root 未授权？），请在 LSPosed 里只取消微信，保留 QQ。");
            return;
        }
        if (!status.wechatScope()) {
            conflictStatus.setText(NAV_BAR_MODULE + "没有勾选微信，不冲突；QQ 作用域保留。");
            return;
        }
        conflictStatus.setText(NAV_BAR_MODULE + "的微信作用域已移除，当前不会冲突。");
    }

    private void forceStopWeChat() {
        int user = android.os.Process.myUid() / 100000;
        try {
            Process process = new ProcessBuilder("su", "-c",
                    "am force-stop --user " + user + " com.tencent.mm")
                    .redirectErrorStream(true).start();
            // Do not block the UI thread forever if the su prompt is denied.
            process.waitFor(6, java.util.concurrent.TimeUnit.SECONDS);
            if (process.isAlive()) {
                process.destroy();
            }
        } catch (Throwable throwable) {
            try {
                android.app.ActivityManager manager = (android.app.ActivityManager)
                        getSystemService(ACTIVITY_SERVICE);
                if (manager != null) {
                    manager.killBackgroundProcesses("com.tencent.mm");
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void openWeChat() {
        try {
            Intent intent = new Intent();
            intent.setClassName("com.tencent.mm", "com.tencent.mm.ui.LauncherUI");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    private void refreshGlassTintSwatches() {
        refreshColorSwatches(tintSwatchRow, KEY_BUBBLE_GLASS_TINT_COLOR, 0xFF07C160);
        updateTintSwatchEnabled();
    }

    private void updateTintSwatchEnabled() {
        boolean bubbleOn = bubbleStyleSwitch != null && bubbleStyleSwitch.isChecked();
        boolean glassOn = bubbleOn
                && bubbleGlassSwitch != null && bubbleGlassSwitch.isChecked();
        boolean on = glassOn
                && (bubbleGlassTintSwitch == null || bubbleGlassTintSwitch.isChecked());
        if (tintSwatchRow != null) {
            tintSwatchRow.setAlpha(on ? 1f : 0.38f);
            for (int i = 0; i < tintSwatchRow.getChildCount(); i++) {
                tintSwatchRow.getChildAt(i).setEnabled(on);
            }
        }
        if (tintScroll != null) {
            tintScroll.setEnabled(on);
            tintScroll.setAlpha(on ? 1f : 0.85f);
        }
    }

    private void refreshBubbleColorSwatches() {
        refreshColorSwatches(bubbleColorRow, KEY_BUBBLE_COLOR, 0xFF07C160);
    }

    /** Shared palette picker: used by the glass tint and the bubble colour. */
    private void refreshColorSwatches(final LinearLayout row, final String key,
                                      int fallback) {
        if (row == null) {
            return;
        }
        row.removeAllViews();
        int selected = getSharedPreferences(PREFS, 0).getInt(key, fallback);
        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        for (final int color : GLASS_TINT_COLORS) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(color);
            g.setStroke(dp(2), color == selected
                    ? (night ? 0xFFFFFFFF : 0xFF1A1A1A) : 0x33000000);
            dot.setBackground(g);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(36), dp(36));
            p.rightMargin = dp(10);
            dot.setLayoutParams(p);
            dot.setOnClickListener(v -> {
                userToggled = true;
                getSharedPreferences(PREFS, 0).edit()
                        .putInt(key, color).commit();
                pushConfig();
                refreshColorSwatches(row, key, fallback);
            });
            row.addView(dot);
        }
    }

    private void switchPage(int page) {
        if (pages == null || page < 0 || page >= pages.length || page == currentPage) {
            return;
        }
        final int oldPage = currentPage;
        View old = pages[oldPage];
        View next = pages[page];
        currentPage = page;
        if (next != null) {
            next.animate().cancel();
            next.setVisibility(View.VISIBLE);
            next.setAlpha(0f);
            next.setTranslationY(dp(18));
            next.animate().alpha(1f).translationY(0f)
                    .setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator())
                    .start();
        }
        if (old != null && old != next) {
            old.animate().cancel();
            old.animate().alpha(0f).translationY(-dp(10))
                    .setDuration(150)
                    .withEndAction(() -> {
                        if (currentPage != oldPage) {
                            old.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
        if (navView != null) {
            navView.setSelected(page);
            navView.refreshBackdrop();
        }
    }

    private View section(String text, int color, int onBg, int onVar) {
        TextView t;
        if (Miuix.enabled(this)) {
            t = new MiuixSectionLayout.SectionHeader(this);
            t.setText(text);
            t.setTextSize(13f);
            t.setTypeface(android.graphics.Typeface.create(
                    "sans-serif-medium", android.graphics.Typeface.BOLD));
            t.setTextColor(Miuix.section(this));
            t.setBackground(null);
            t.setPadding(dp(8), dp(22), dp(8), dp(8));
        } else {
            t = new TextView(this);
            t.setText(text);
            t.setTextSize(20f);
            t.setTextColor(onBg);
            GradientDrawable g = new GradientDrawable();
            g.setColor(color);
            g.setCornerRadius(dp(28));
            t.setBackground(g);
            t.setPadding(dp(20), dp(18), dp(20), dp(18));
        }
        t.setTag(SECTION_TAG_PREFIX + text);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h, int top, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        p.bottomMargin = bottom;
        return p;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    /** Height of the system status bar, so the page can sit underneath it. */
    private int statusBarHeight() {
        int id = getResources().getIdentifier(
                "status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    /** Red warning shown before the balance card can be enabled. */
    private void showBalanceWarning() {
        Runnable enable = () -> {
            balanceCardSwitch.setCheckedNoAnim(true);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_BALANCE_CARD, true).commit();
            pushConfig();
        };
        if (Miuix.enabled(this)) {
            MiuixDialogs.showMessage(this, "警告",
                    "开启后会大幅度提高封号风险，如果账号封禁，本模块的开发者概不负责",
                    "仍然开启", enable, "取消", null, true, true, true);
            return;
        }
        com.wechatglass.m3.M3EDialog.showMessage(this, "警告",
                "开启后会大幅度提高封号风险，如果账号封禁，本模块的开发者概不负责",
                "仍然开启", enable,
                null, null, "取消", null, true);
    }

    /** Red warning shown before anti-revoke can be enabled. */
    private void showAntiRevokeWarning() {
        Runnable enable = () -> {
            antiRevokeSwitch.setCheckedNoAnim(true);
            getSharedPreferences(PREFS, 0).edit()
                    .putBoolean(KEY_ANTI_REVOKE, true).commit();
            pushConfig();
        };
        String warning = "防撤回会增加封号风险\n并且会有一些意想不到的结果和真相";
        if (Miuix.enabled(this)) {
            MiuixDialogs.showWarningMessage(this, "警告", warning,
                    "仍然开启", enable, "取消", null);
            return;
        }
        com.wechatglass.m3.M3EDialog.showWarningMessage(this, "警告", warning,
                "仍然开启", enable, "取消", null);
    }
    /** Keeps the Material Design dependent switches in sync with the mode. */
    private void updateM3GatedSwitches() {
        boolean m3 = nativeSwitchField != null && nativeSwitchField.isChecked();
        boolean bubbleOn = bubbleStyleSwitch != null && bubbleStyleSwitch.isChecked();
        boolean bubbleGlassOn = bubbleOn
                && bubbleGlassSwitch != null && bubbleGlassSwitch.isChecked();
        // The bubble switches belong to the "消息气泡" group and are unusable
        // until its master switch is on. Glass tint additionally requires the
        // glass bubble switch.
        applyGated(roundAvatarSwitch, true);
        applyGated(mediaBubbleSwitch, bubbleOn);
        applyGated(bubbleTailSwitch, bubbleOn);
        applyGated(messageTimeSwitch, bubbleOn);
        applyGated(redPacketIconSwitch, true);
        applyGated(bubbleGlassSwitch, bubbleOn);
        applyGated(bubbleGlassTintSwitch, bubbleGlassOn);
        applyGated(bubbleNoRimSwitch, bubbleOn);
        applyGated(balanceCardSwitch, m3);
        updateTintSwatchEnabled();
    }

    private void applyGated(M3Switch sw, boolean enabled) {
        if (sw == null) {
            return;
        }
        sw.setEnabled(enabled);
        sw.setAlpha(enabled ? 1f : 0.35f);
    }
}
