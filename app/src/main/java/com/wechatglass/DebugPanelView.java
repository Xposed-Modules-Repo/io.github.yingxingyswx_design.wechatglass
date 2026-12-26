package com.wechatglass;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.TimeUnit;

/** WeChat tab: debug switches that affect WeChat and the WeChat capture. */
final class DebugPanelView extends LinearLayout {

    private static final int[] DURATIONS = {20, 30, 60, 100};

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final M3Switch modeSwitch;
    private final M3Switch cliSwitch;
    private final M3Switch textSwitch;
    private final TextView[] durationChips = new TextView[DURATIONS.length];
    private final Button wechatButton;
    private final Button dumpButton;
    private final TextView stateView;
    private final TextView statusView;

    private BroadcastReceiver stateReceiver;
    private boolean receiverRegistered;
    private boolean captureRunning;
    private boolean debugEnabled;
    private int selectedSeconds;

    DebugPanelView(Context context) {
        super(context);
        activity = findActivity(context);
        prefs = DebugConfig.prefs(context);
        debugEnabled = DebugConfig.debugMode(context);
        if (!debugEnabled && DebugConfig.wechatCliEnabled(context)) {
            prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_WECHAT_CLI, false).commit();
        }
        setOrientation(VERTICAL);
        setBackground(null);

        LinearLayout card = addCard();

        card.addView(sectionLabel("微信调试日志"));
        card.addView(text(
                "点击采集会自动强制停止微信并跳转到微信。",
                12f, Miuix.secondary(context), false),
                lp(-1, -2, dp(2), dp(8)));

        modeSwitch = new M3Switch(context);
        modeSwitch.setCheckedNoAnim(DebugConfig.debugMode(context));
        addSwitchRow(card, "启用微信调试模式",
                "默认关闭；开启后自动启用微信内部全量日志，需重启微信才能完整生效。",
                modeSwitch);
        modeSwitch.setOnClickListener(v -> onModeClicked());

        cliSwitch = new M3Switch(context);
        cliSwitch.setCheckedNoAnim(DebugConfig.wechatCliEnabled(context));
        addSwitchRow(card, "微信调试CLI接口",
                "默认关闭；需先开启微信调试模式。开启后可通过 adb / PC 命令接口调用微信调试功能。",
                cliSwitch);
        cliSwitch.setOnClickListener(v -> onCliSwitchClicked());

        addDurationRow(card);
        card.addView(text(
                "文件保存到公共 Download：wechat_微信版本_年月日时分秒_时长s.log",
                12f, Miuix.secondary(context), false),
                lp(-1, -2, dp(6), dp(10)));

        wechatButton = makeButton(true);
        wechatButton.setText("微信调试模式采集日志");
        wechatButton.setOnClickListener(v -> beginCapture());
        card.addView(wechatButton, lp(-1, -2, 0, dp(6)));

        stateView = text("微信内部全量日志：等待微信回应…", 12f,
                Miuix.secondary(context), false);
        card.addView(stateView, lp(-1, -2, 0, dp(4)));

        statusView = text("尚未采集", 12f, Miuix.secondary(context), false);
        statusView.setTextIsSelectable(true);
        card.addView(statusView, lp(-1, -2, 0, dp(10)));

        textSwitch = new M3Switch(context);
        textSwitch.setCheckedNoAnim(DebugConfig.includeText(context));
        addSwitchRow(card, "界面/对象日志包含正文（高风险）",
                "界面/对象日志会写入聊天 / 联系人文本，开启前需要再次确认。", textSwitch);
        textSwitch.setOnClickListener(v -> onTextSwitchClicked());

        dumpButton = makeButton(false);
        dumpButton.setText("生成界面/对象日志");
        dumpButton.setOnClickListener(v -> onDumpClicked());
        card.addView(dumpButton, lp(-1, -2, dp(8), 0));

        LinearLayout sendCard = addCard();
        addClickableRow(sendCard, "发送微信日志", "选择日志并发送给开发者",
                () -> FeedbackShare.showSourceMenu(activity, true));

        updateEnabled();
    }

    private void onModeClicked() {
        if (modeSwitch.isChecked()) {
            modeSwitch.setCheckedNoAnim(false);
            debugEnabled = false;
            cliSwitch.setCheckedNoAnim(false);
            prefs.edit()
                    .putBoolean(DebugConfig.KEY_DEBUG_MODE, false)
                    .putBoolean(DebugConfig.KEY_DEBUG_XLOG, false)
                    .putBoolean(DebugConfig.KEY_DEBUG_WECHAT_CLI, false)
                    .commit();
            DebugConfig.syncDebugProp(getContext());
            DebugConfig.sendDebugConfig(getContext());
            updateEnabled();
            return;
        }
        showWarning("开启微信调试模式",
                "调试模式会允许模块采集额外日志；日志可能包含聊天与联系人信息。\n"
                        + "开启后会同时启用微信内部全量日志，需要重启微信才能完整生效。",
                "仍然开启", () -> {
                    modeSwitch.setCheckedNoAnim(true);
                    debugEnabled = true;
                    prefs.edit()
                            .putBoolean(DebugConfig.KEY_DEBUG_MODE, true)
                            .putBoolean(DebugConfig.KEY_DEBUG_XLOG, true)
                            .commit();
                    DebugConfig.syncDebugProp(getContext());
                    DebugConfig.sendDebugConfig(getContext());
                    updateEnabled();
                    toast("已自动开启微信内部全量日志；重启微信后生效");
                });
    }

    private void onCliSwitchClicked() {
        if (!debugEnabled) {
            cliSwitch.setCheckedNoAnim(false);
            toast("请先开启微信调试模式");
            return;
        }
        boolean on = !cliSwitch.isChecked();
        cliSwitch.setCheckedNoAnim(on);
        prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_WECHAT_CLI, on).commit();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (receiverRegistered) {
            return;
        }
        stateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                boolean active = intent.getBooleanExtra("debug_xlog_active", false);
                boolean configured = intent.getBooleanExtra(
                        DebugConfig.KEY_DEBUG_MODE, false);
                String value = "微信内部全量日志：" + (active ? "已开启" : "未开启");
                if (configured && !active) {
                    value += "（重启微信后生效）";
                }
                stateView.setText(value);
            }
        };
        IntentFilter filter = new IntentFilter("com.wechatglass.STATE");
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            getContext().registerReceiver(stateReceiver, filter,
                    Context.RECEIVER_EXPORTED);
        } else {
            getContext().registerReceiver(stateReceiver, filter);
        }
        receiverRegistered = true;
        handler.postDelayed(() -> {
            try {
                Intent query = new Intent("com.wechatglass.QUERY");
                query.setPackage("com.tencent.mm");
                getContext().sendBroadcast(query);
            } catch (Throwable ignored) {
            }
        }, 350L);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (stateReceiver != null) {
            try {
                getContext().unregisterReceiver(stateReceiver);
            } catch (Throwable ignored) {
            }
            stateReceiver = null;
        }
        receiverRegistered = false;
        super.onDetachedFromWindow();
    }

    private void onTextSwitchClicked() {
        if (textSwitch.isChecked()) {
            textSwitch.setCheckedNoAnim(false);
            prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_INCLUDE_TEXT, false).commit();
            DebugConfig.sendDebugConfig(getContext());
            updateEnabled();
            return;
        }
        showWarning("界面/对象日志包含正文",
                "开启后生成的界面/对象日志会包含聊天 / 联系人文本，这是高风险操作。\n"
                        + "请仅在调试自己的设备时使用，并自行删除含正文的日志。",
                "仍然开启", () -> {
                    textSwitch.setCheckedNoAnim(true);
                    prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_INCLUDE_TEXT, true)
                            .commit();
                    DebugConfig.sendDebugConfig(getContext());
                    updateEnabled();
                });
    }

    private void addDurationRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("采集时长", 15f, Miuix.text(getContext()), true);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        selectedSeconds = nearestDuration(DebugConfig.captureSeconds(getContext()));
        for (int i = 0; i < DURATIONS.length; i++) {
            final int seconds = DURATIONS[i];
            TextView chip = new TextView(getContext());
            chip.setText(seconds + "s");
            chip.setTextSize(13f);
            chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setTag(seconds);
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.leftMargin = dp(6);
            chip.setOnClickListener(v -> {
                if (!debugEnabled) {
                    return;
                }
                selectedSeconds = seconds;
                prefs.edit().putInt(DebugConfig.KEY_CAPTURE_SECONDS, seconds).commit();
                updateDurationChips();
            });
            row.addView(chip, chipLp);
            durationChips[i] = chip;
        }
        parent.addView(row, lp(-1, -2, dp(2), dp(2)));
        updateDurationChips();
    }

    private int nearestDuration(int value) {
        int best = DURATIONS[0];
        int distance = Math.abs(value - best);
        for (int candidate : DURATIONS) {
            int d = Math.abs(value - candidate);
            if (d < distance) {
                best = candidate;
                distance = d;
            }
        }
        return best;
    }

    private void updateDurationChips() {
        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(getContext());
        for (TextView chip : durationChips) {
            if (chip == null) {
                continue;
            }
            boolean selected = chip.getTag() instanceof Integer
                    && ((Integer) chip.getTag()) == selectedSeconds;
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(16));
            bg.setColor(selected ? scheme.primary : scheme.surfaceContainerHighest);
            chip.setBackground(bg);
            chip.setTextColor(selected ? scheme.onPrimary : scheme.onSurfaceVariant);
        }
    }

    private void beginCapture() {
        if (captureRunning) {
            return;
        }
        if (!debugEnabled) {
            toast("请先开启调试模式");
            return;
        }
        statusView.setText("检测 Root 权限…");
        new Thread(() -> {
            final boolean root = ConflictGuard.hasRoot();
            handler.post(() -> {
                if (!root) {
                    showRootRequired();
                    return;
                }
                restartWeChatThenCapture();
            });
        }, "wxglass-debug-root-check").start();
    }

    /**
     * Always force-stops WeChat, brings it back to the foreground and starts
     * the capture a few seconds later. This guarantees the full xlog setup
     * runs in the fresh process before logcat is sampled.
     */
    private void restartWeChatThenCapture() {
        DebugConfig.sendDebugConfig(getContext());
        captureRunning = true;
        updateEnabled();
        statusView.setText("正在强制停止并跳转到微信…");
        new Thread(() -> {
            int user = android.os.Process.myUid() / 100000;
            try {
                Process process = new ProcessBuilder("su", "-c",
                        "setprop " + DebugConfig.debugPropName() + " 1; "
                                + "am force-stop --user " + user + " com.tencent.mm")
                        .redirectErrorStream(true).start();
                process.waitFor(6L, TimeUnit.SECONDS);
                if (process.isAlive()) {
                    process.destroy();
                }
            } catch (Throwable ignored) {
            }
            handler.post(() -> {
                try {
                    Intent launch = new Intent();
                    launch.setClassName("com.tencent.mm",
                            "com.tencent.mm.ui.LauncherUI");
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(launch);
                } catch (Throwable ignored) {
                }
                handler.postDelayed(this::startCaptureNow, 8000L);
            });
        }, "wxglass-debug-restart").start();
    }

    private void showRootRequired() {
        statusView.setText("需要先给本模块 App 授予 Root 权限");
        showTwoButton("需要 Root 权限",
                "采集日志必须使用 Root 权限。\n"
                        + "请在 Root 管理器中给「微信NewUI」授予 Root 权限，然后点击“重试”。",
                "重试", this::beginCapture, "取消", null);
    }

    private void startCaptureNow() {
        if (!debugEnabled) {
            captureRunning = false;
            updateEnabled();
            return;
        }
        captureRunning = true;
        updateEnabled();
        final int seconds = selectedSeconds;
        statusView.setText("微信日志采集中（" + seconds + " 秒）…");
        LogCapture.capture(activity, true, seconds, new LogCapture.Callback() {
            @Override
            public void onDone(final boolean ok, final String path, final String detail) {
                handler.post(() -> {
                    captureRunning = false;
                    updateEnabled();
                    if (ok) {
                        statusView.setText("已保存到 Download：\n" + path);
                        toast("日志已保存到 Download");
                    } else {
                        statusView.setText("采集失败：" + detail);
                        toast("采集失败：" + detail);
                    }
                });
            }
        });
    }

    private void onDumpClicked() {
        if (!debugEnabled) {
            toast("请先开启调试模式");
            return;
        }
        if (DebugConfig.includeText(getContext())) {
            showConfirm("界面/对象日志包含正文",
                    "当前已开启“界面/对象日志包含正文”。将要生成的界面/对象日志"
                            + "会包含聊天 / 联系人文本。\n确认只在调试自己的设备时继续。",
                    "仍然生成", "取消", () -> sendDump(true));
            return;
        }
        sendDump(false);
    }

    private void sendDump(boolean includeText) {
        try {
            Intent intent = new Intent(DebugConfig.ACTION_DUMP);
            intent.setPackage("com.tencent.mm");
            intent.putExtra(DebugConfig.KEY_DEBUG_INCLUDE_TEXT, includeText);
            activity.sendBroadcast(intent);
            statusView.setText("已发送界面/对象日志请求；输出标签 WeChatGlassDump，"
                    + "可用采集日志一并保存。");
            toast("已发送界面/对象日志请求");
        } catch (Throwable throwable) {
            statusView.setText("界面/对象日志请求失败：" + throwable);
        }
    }

    private void updateEnabled() {
        boolean enabled = debugEnabled;
        applyGated(cliSwitch, enabled);
        applyGated(textSwitch, enabled);
        for (TextView chip : durationChips) {
            if (chip != null) {
                chip.setEnabled(enabled && !captureRunning);
                chip.setAlpha(enabled && !captureRunning ? 1f : 0.35f);
                chip.setClickable(enabled && !captureRunning);
            }
        }
        applyGated(wechatButton, enabled && !captureRunning);
        applyGated(dumpButton, enabled && !captureRunning);
    }

    private void applyGated(View view, boolean enabled) {
        if (view == null) {
            return;
        }
        view.setEnabled(enabled);
        view.setAlpha(enabled ? 1f : 0.35f);
        if (view instanceof Button) {
            view.setClickable(enabled);
        }
    }

    private void showWarning(String title, String message, String positive,
                             Runnable action) {
        if (activity == null) {
            return;
        }
        if (Miuix.enabled(activity)) {
            MiuixDialogs.showWarningMessage(activity, title, message,
                    positive, action, "取消", null);
        } else {
            com.wechatglass.m3.M3EDialog.showWarningMessage(activity, title, message,
                    positive, action, "取消", null);
        }
    }

    private void showConfirm(String title, String message, String positive,
                             String negative, Runnable action) {
        if (activity == null) {
            return;
        }
        if (Miuix.enabled(activity)) {
            MiuixDialogs.showMessage(activity, title, message, positive, action,
                    negative, null, false, true, true);
        } else {
            com.wechatglass.m3.M3EDialog.showMessage(activity, title, message,
                    positive, action, null, null, negative, null, false, true);
        }
    }

    private void showTwoButton(String title, String message, String positive,
                               Runnable onPositive, String negative,
                               Runnable onNegative) {
        if (activity == null) {
            return;
        }
        if (Miuix.enabled(activity)) {
            MiuixDialogs.showMessage(activity, title, message, positive, onPositive,
                    negative, onNegative, false, true, true);
        } else {
            com.wechatglass.m3.M3EDialog.showMessage(activity, title, message,
                    positive, onPositive, null, null, negative, onNegative,
                    false, true);
        }
    }

    private LinearLayout addCard() {
        LinearLayout card = new LinearLayout(getContext());
        card.setOrientation(VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Miuix.card(getContext()));
        bg.setCornerRadius(dp(20));
        card.setBackground(bg);
        addView(card, lp(-1, -2, 0, dp(12)));
        return card;
    }

    private void addClickableRow(LinearLayout card, String label, String subtitle,
                                 Runnable action) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(10), dp(4), dp(10));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> action.run());
        LinearLayout texts = new LinearLayout(getContext());
        texts.setOrientation(VERTICAL);
        texts.addView(text(label, 16f, Miuix.text(getContext()), true));
        texts.addView(text(subtitle, 12f, Miuix.secondary(getContext()), false));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(text("›", 26f, Miuix.secondary(getContext()), false));
        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(getContext());
        row.setBackground(com.wechatglass.m3.M3Drawable.ripple(getContext(),
                scheme.primary,
                com.wechatglass.m3.M3Drawable.fill(getContext(), Color.TRANSPARENT,
                        com.wechatglass.m3.M3Shape.MEDIUM),
                com.wechatglass.m3.M3Shape.MEDIUM));
        card.addView(row, lp(-1, -2, 0, 0));
    }

    private void addSwitchRow(LinearLayout parent, String label, String hint, M3Switch sw) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(label, 16f, Miuix.text(getContext()), true);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(sw);
        parent.addView(row, lp(-1, -2, dp(10), 0));
        if (hint != null) {
            parent.addView(text(hint, 12f, Miuix.secondary(getContext()), false),
                    lp(-1, -2, dp(2), 0));
        }
    }

    private TextView sectionLabel(String value) {
        return text(value, 16f, Miuix.text(getContext()), true);
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        }
        return view;
    }

    private Button makeButton(boolean filled) {
        Button button;
        if (Miuix.enabled(getContext())) {
            button = new Button(getContext());
        } else {
            int style = filled
                    ? com.google.android.material.R.attr.materialButtonStyle
                    : com.google.android.material.R.attr.materialButtonTonalStyle;
            button = new com.google.android.material.button.MaterialButton(
                    getContext(), null, style);
        }
        button.setAllCaps(false);
        button.setTextSize(15f);
        if (!Miuix.enabled(getContext())
                && button instanceof com.google.android.material.button.MaterialButton) {
            com.wechatglass.m3.M3ColorScheme scheme =
                    com.wechatglass.m3.M3Theme.colors(getContext());
            com.google.android.material.button.MaterialButton materialButton =
                    (com.google.android.material.button.MaterialButton) button;
            materialButton.setBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(
                            filled ? scheme.primary : scheme.primaryContainer));
            button.setTextColor(filled ? scheme.onPrimary : scheme.onPrimaryContainer);
            return button;
        }
        boolean night = Miuix.dark(getContext());
        int accent = Miuix.accent(getContext());
        int soft = night ? 0xFF23324A : 0xFFE8F0FF;
        button.setTextColor(filled ? Color.WHITE : accent);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(filled ? accent : soft);
        bg.setCornerRadius(dp(16));
        button.setBackground(bg);
        button.setMinHeight(dp(56));
        button.setPadding(dp(16), dp(10), dp(16), dp(10));
        return button;
    }

    private void toast(String value) {
        if (activity != null) {
            Toast.makeText(activity, value, Toast.LENGTH_SHORT).show();
        }
    }

    private LinearLayout.LayoutParams lp(int w, int h, int top, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(w, h);
        params.topMargin = top;
        params.bottomMargin = bottom;
        return params;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static Activity findActivity(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return (Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return null;
    }
}
