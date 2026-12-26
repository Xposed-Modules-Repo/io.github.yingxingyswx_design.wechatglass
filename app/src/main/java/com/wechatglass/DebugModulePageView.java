package com.wechatglass;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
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

/** Module App tab: its own verbose switch, duration and full-log capture. */
final class DebugModulePageView extends LinearLayout {

    private static final int[] DURATIONS = {20, 30, 60, 100};

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final M3Switch modeSwitch;
    private final M3Switch cliSwitch;
    private final M3Switch verboseSwitch;
    private final TextView[] durationChips = new TextView[DURATIONS.length];
    private final Button captureButton;
    private final TextView statusView;

    private boolean captureRunning;
    private boolean debugEnabled;
    private int selectedSeconds;

    DebugModulePageView(Context context) {
        super(context);
        activity = findActivity(context);
        prefs = DebugConfig.prefs(context);
        debugEnabled = DebugConfig.moduleDebugMode(context);
        if (!debugEnabled && DebugConfig.moduleVerbose(context)) {
            prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_VERBOSE, false).commit();
        }
        if (!debugEnabled && DebugConfig.moduleCliEnabled(context)) {
            prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_MODULE_CLI, false).commit();
        }
        setOrientation(VERTICAL);
        setBackground(null);

        LinearLayout card = addCard();
        card.addView(sectionLabel("模块 App 日志"));
        card.addView(text(
                "调试模块 App 本身：采集当前 App 进程的全量 logcat。",
                12f, Miuix.secondary(context), false),
                lp(-1, -2, dp(2), dp(6)));

        modeSwitch = new M3Switch(context);
        modeSwitch.setCheckedNoAnim(debugEnabled);
        addSwitchRow(card, "启用模块调试模式",
                "默认关闭；开启后可采集模块 App 日志与模块详细日志。", modeSwitch);
        modeSwitch.setOnClickListener(v -> onModeClicked());

        cliSwitch = new M3Switch(context);
        cliSwitch.setCheckedNoAnim(DebugConfig.moduleCliEnabled(context));
        addSwitchRow(card, "模块CLI调试接口",
                "默认关闭；需先开启模块调试模式。开启后可通过 adb / PC 命令接口调用模块 App 调试功能。",
                cliSwitch);
        cliSwitch.setOnClickListener(v -> onCliSwitchClicked());

        verboseSwitch = new M3Switch(context);
        verboseSwitch.setCheckedNoAnim(DebugConfig.moduleVerbose(context));
        addSwitchRow(card, "模块详细日志", "模块自身的关键 / 详细日志；默认只保留必要日志。",
                verboseSwitch);
        verboseSwitch.setOnClickListener(v -> {
            boolean on = !verboseSwitch.isChecked();
            verboseSwitch.setCheckedNoAnim(on);
            prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_VERBOSE, on).commit();
            DebugConfig.sendDebugConfig(getContext());
            updateEnabled();
        });

        addDurationRow(card);
        card.addView(text(
                "文件保存到公共 Download：newUI_模块版本_年月日时分秒_时长s.log",
                12f, Miuix.secondary(context), false),
                lp(-1, -2, dp(6), dp(10)));

        captureButton = makeButton(true);
        captureButton.setText("采集模块 App 全量日志");
        captureButton.setOnClickListener(v -> beginCapture());
        card.addView(captureButton, lp(-1, -2, 0, dp(6)));

        statusView = text("尚未采集", 12f, Miuix.secondary(context), false);
        statusView.setTextIsSelectable(true);
        card.addView(statusView, lp(-1, -2, 0, 0));

        LinearLayout sendCard = addCard();
        addClickableRow(sendCard, "发送模块日志", "选择日志并发送给开发者",
                () -> FeedbackShare.showSourceMenu(activity, false));

        updateEnabled();
    }

    /** Module logging is enabled without the WeChat warning dialog. */
    private void onModeClicked() {
        if (modeSwitch.isChecked()) {
            modeSwitch.setCheckedNoAnim(false);
            debugEnabled = false;
            cliSwitch.setCheckedNoAnim(false);
            verboseSwitch.setCheckedNoAnim(false);
            prefs.edit()
                    .putBoolean(DebugConfig.KEY_DEBUG_MODULE_MODE, false)
                    .putBoolean(DebugConfig.KEY_DEBUG_VERBOSE, false)
                    .putBoolean(DebugConfig.KEY_DEBUG_MODULE_CLI, false)
                    .commit();
            DebugConfig.sendDebugConfig(getContext());
            updateEnabled();
            return;
        }
        modeSwitch.setCheckedNoAnim(true);
        debugEnabled = true;
        prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_MODULE_MODE, true).commit();
        DebugConfig.sendDebugConfig(getContext());
        updateEnabled();
    }

    private void onCliSwitchClicked() {
        if (!debugEnabled) {
            cliSwitch.setCheckedNoAnim(false);
            toast("请先开启模块调试模式");
            return;
        }
        boolean on = !cliSwitch.isChecked();
        cliSwitch.setCheckedNoAnim(on);
        prefs.edit().putBoolean(DebugConfig.KEY_DEBUG_MODULE_CLI, on).commit();
    }

    private void addDurationRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text("采集时长", 15f, Miuix.text(getContext()), true);
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        selectedSeconds = nearestDuration(DebugConfig.captureSecondsModule(getContext()));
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
                prefs.edit().putInt(DebugConfig.KEY_CAPTURE_SECONDS_MODULE, seconds)
                        .commit();
                updateDurationChips();
            });
            row.addView(chip, chipLp);
            durationChips[i] = chip;
        }
        parent.addView(row, lp(-1, -2, dp(8), dp(2)));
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
                startCaptureNow();
            });
        }, "wxglass-debug-root-check").start();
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
        statusView.setText("模块 App 日志采集中（" + seconds + " 秒）…");
        LogCapture.capture(activity, false, seconds, new LogCapture.Callback() {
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

    private void updateEnabled() {
        boolean enabled = debugEnabled;
        applyGated(cliSwitch, enabled);
        applyGated(verboseSwitch, enabled);
        for (TextView chip : durationChips) {
            if (chip != null) {
                chip.setEnabled(enabled && !captureRunning);
                chip.setAlpha(enabled && !captureRunning ? 1f : 0.35f);
                chip.setClickable(enabled && !captureRunning);
            }
        }
        applyGated(captureButton, enabled && !captureRunning);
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
