package com.wechatglass;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import io.github.yingxingyswx_design.wechatglass.R;

/** Miuix-style 关于 page: app info plus the contributor list. */
final class AboutPageView extends ScrollView {

    private static final String ISSUES_URL =
            "https://github.com/Xposed-Modules-Repo/io.github.yingxingyswx_design.wechatglass/issues";
    private static final String TELEGRAM_URL = "https://t.me/+FFsi7Ust7Oc4MWQx";
    private static final String QQ_GROUP = "2154041285";
    private static final String DEV_QQ_GROUP = "1033099951";

    private final Activity activity;

    AboutPageView(Activity activity, String version) {
        super(activity);
        this.activity = activity;
        setBackgroundColor(Miuix.background(activity));
        setFillViewport(true);
        setClipToPadding(false);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        int top = statusBarHeight() + dp(10);
        root.setPadding(pad, top, pad, dp(132));

        // Centered top bar, matching Miuix's detail pages.
        FrameLayout bar = new FrameLayout(activity);
        TextView title = new TextView(activity);
        title.setText("关于");
        title.setTextSize(20f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(Miuix.text(activity));
        title.setGravity(Gravity.CENTER);
        bar.addView(title, new FrameLayout.LayoutParams(-1, dp(56), Gravity.CENTER));
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(56)));

        LinearLayout intro = card();
        TextView appName = new TextView(activity);
        appName.setText("微信NewUI");
        appName.setTextSize(24f);
        appName.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        appName.setTextColor(Miuix.text(activity));
        intro.addView(appName);
        TextView ver = new TextView(activity);
        ver.setText(version);
        ver.setTextSize(13f);
        ver.setTextColor(Miuix.secondary(activity));
        ver.setPadding(0, dp(4), 0, dp(10));
        intro.addView(ver);
        TextView desc = new TextView(activity);
        desc.setText("给微信换上 Material 3 Expressive 界面与液态玻璃的 LSPosed 模块。\n仅用于学习交流，修改微信界面存在封号风险。");
        desc.setTextSize(14f);
        desc.setLineSpacing(0, 1.25f);
        desc.setTextColor(Miuix.secondary(activity));
        intro.addView(desc);

        TextView warning = new TextView(activity);
        warning.setText("本模块造成的任何后果，本模块开发者概不负责。\n部分选项需要重启微信");
        warning.setTextSize(14f);
        warning.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        warning.setLineSpacing(0, 1.2f);
        warning.setTextColor(Miuix.danger(activity));
        warning.setPadding(0, dp(12), 0, dp(2));
        intro.addView(warning);
        root.addView(intro, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("外观"));
        LinearLayout styleCard = card();
        LinearLayout styleRow = new LinearLayout(activity);
        styleRow.setOrientation(LinearLayout.HORIZONTAL);
        styleRow.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(12);
        styleRow.setPadding(p, dp(10), p, dp(10));
        LinearLayout styleTexts = new LinearLayout(activity);
        styleTexts.setOrientation(LinearLayout.VERTICAL);
        TextView styleTitle = new TextView(activity);
        styleTitle.setText("使用 Miuix 设计");
        styleTitle.setTextSize(17f);
        styleTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        styleTitle.setTextColor(Miuix.text(activity));
        styleTexts.addView(styleTitle);
        TextView styleSub = new TextView(activity);
        styleSub.setText("关闭时使用 Material Design 设计");
        styleSub.setTextSize(13f);
        styleSub.setTextColor(Miuix.secondary(activity));
        styleSub.setPadding(0, dp(2), 0, 0);
        styleTexts.addView(styleSub);
        styleRow.addView(styleTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        final M3Switch styleSwitch = new M3Switch(activity);
        styleSwitch.setCheckedNoAnim(Miuix.enabled(activity));
        styleSwitch.setOnClickListener(v -> {
            boolean on = !styleSwitch.isChecked();
            styleSwitch.setChecked(on);
            activity.getSharedPreferences("settings", 0).edit()
                    .putBoolean(Miuix.KEY_STYLE, on).commit();
            activity.getIntent().putExtra("show_about", true);
            activity.recreate();
        });
        styleRow.addView(styleSwitch);
        styleCard.addView(styleRow, new LinearLayout.LayoutParams(-1, -2));
        root.addView(styleCard, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("调试"));
        LinearLayout debugCard = card();
        addLinkRow(debugCard, "调试功能", "复现bug，将日志交给开发者更容易修复",
                () -> activity.startActivity(new Intent(activity, DebugActivity.class)));
        root.addView(debugCard, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("更新"));
        LinearLayout updateCard = card();
        addLinkRow(updateCard, "检查更新", "检查 GitHub Release 是否有新版本",
                () -> UpdateChecker.checkNowToast(activity));
        addLinkRow(updateCard, "下载最新包", "从 GitHub Release 直接下载最新 APK",
                () -> UpdateChecker.downloadLatest(activity));
        root.addView(updateCard, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("社区"));
        LinearLayout community = card();
        addLinkRow(community, "提交 Bug", "GitHub Issues",
                () -> openUrl(ISSUES_URL));
        addLinkRow(community, "加入 QQ 讨论群", "群号：2154041285",
                () -> openQqGroup(QQ_GROUP));
        addLinkRow(community, "加入 Telegram 讨论群", "点击加入 Telegram 讨论群",
                () -> openUrl(TELEGRAM_URL));
        root.addView(community, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("加入我们\n纯AI编程也可以"));
        LinearLayout joinUs = card();
        addLinkRow(joinUs, "加入开发QQ群", "群号：1033099951",
                () -> openQqGroup(DEV_QQ_GROUP));
        root.addView(joinUs, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("主要维护者"));
        LinearLayout maintainers = card();
        addContributor(maintainers, "liHeng-kairu", "Paw", "@liHeng-kairu",
                R.drawable.avatar_paw, "https://github.com/liHeng-kairu");
        root.addView(maintainers, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("开发贡献者"));
        LinearLayout contributors = card();
        addContributor(contributors, "gunmu", "滚木", "开发贡献者",
                R.drawable.avatar_gunmu, null);
        addContributor(contributors, "gunfu", "滚服", "开发贡献者",
                R.drawable.avatar_gunfu, null);
        root.addView(contributors, new LinearLayout.LayoutParams(-1, -2));

        root.addView(section("组件贡献者"));
        LinearLayout components = card();
        addContributor(components, "Ujhhgtg/WeKit", "WeKit", "Ujhhgtg",
                R.drawable.avatar_wekit,
                "https://github.com/Ujhhgtg/WeKit");
        addContributor(components, "cwuom/WeKit", "WeKit", "cwuom",
                R.drawable.avatar_wekit_cwuom,
                "https://github.com/cwuom/WeKit");
        addContributor(components, "miuix", "miuix", "",
                R.drawable.avatar_miuix,
                "https://github.com/compose-miuix-ui/miuix?utm_source");
        addContributor(components, "material-components", "material-components", "",
                R.drawable.avatar_material_components,
                "https://github.com/material-components/material-components-android?utm_source");
        addContributor(components, "wechat-liquidglass", "baka", "WeChat-LiquidGlass",
                R.drawable.avatar_baka,
                "https://github.com/liuran001/WeChat-LiquidGlass");
        addContributor(components, "blur-engine", "MrSluffy", "blur-engine",
                R.drawable.avatar_mrsluffy,
                "https://github.com/MrSluffy/blur-engine");
        addContributor(components, "android-liquid-glass", "Kyant", "Android Liquid Glass",
                R.drawable.avatar_kyant,
                "https://github.com/Kyant0/AndroidLiquidGlass");
        root.addView(components, new LinearLayout.LayoutParams(-1, -2));

        TextView foot = new TextView(activity);
        foot.setText("感谢所有为项目提供帮助的人和默默付出的开发者们\n"
                + "由于一些原因未能列出部分项目与开发者");
        foot.setTextSize(12f);
        foot.setTextColor(Miuix.secondary(activity));
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(28), 0, dp(8));
        root.addView(foot);

        addView(root, new ScrollView.LayoutParams(-1, -2));
    }

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Miuix.round(activity, Miuix.card(activity), 20f));
        int p = dp(14);
        card.setPadding(p, p, p, p);
        return card;
    }

    private TextView section(String text) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(15f);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        label.setTextColor(Miuix.section(activity));
        label.setPadding(dp(8), dp(22), dp(8), dp(8));
        return label;
    }

    private void addContributor(LinearLayout card, String id, String title, String handle,
                                int avatarRes, String url) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag(id); // stable identity; title below is display-only
        int p = dp(12);
        row.setPadding(p, dp(10), p, dp(10));
        if (url != null) {
            row.setClickable(true);
            row.setOnClickListener(v -> openUrl(url));
        }

        ImageView avatar = new ImageView(activity);
        Drawable avatarDrawable = activity.getDrawable(avatarRes);
        if (avatarDrawable != null) {
            avatar.setImageDrawable(new OvalClipDrawable(avatarDrawable));
        } else {
            avatar.setImageResource(avatarRes);
        }
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        int avatarSize = dp(48);
        LinearLayout.LayoutParams avatarLp = new LinearLayout.LayoutParams(
                avatarSize, avatarSize);
        avatarLp.rightMargin = dp(14);
        row.addView(avatar, avatarLp);

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView nameView = new TextView(activity);
        nameView.setText(title);
        nameView.setTextSize(19f);
        nameView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        nameView.setTextColor(Miuix.text(activity));
        texts.addView(nameView);
        if (handle != null && !handle.isEmpty()) {
            TextView handleView = new TextView(activity);
            handleView.setText(handle);
            handleView.setTextSize(13f);
            handleView.setTextColor(Miuix.secondary(activity));
            handleView.setPadding(0, dp(2), 0, 0);
            texts.addView(handleView);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        if (url != null) {
            TextView arrow = new TextView(activity);
            arrow.setText("›");
            arrow.setTextSize(28f);
            arrow.setTextColor(Miuix.secondary(activity));
            arrow.setGravity(Gravity.CENTER);
            row.addView(arrow, new LinearLayout.LayoutParams(dp(28), -2));
        }
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void addLinkRow(LinearLayout card, String title, String subtitle,
                            Runnable action) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int p = dp(12);
        row.setPadding(p, dp(10), p, dp(10));
        row.setClickable(true);
        row.setOnClickListener(v -> action.run());

        LinearLayout texts = new LinearLayout(activity);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = new TextView(activity);
        titleView.setText(title);
        titleView.setTextSize(17f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        titleView.setTextColor(Miuix.text(activity));
        texts.addView(titleView);
        TextView subtitleView = new TextView(activity);
        subtitleView.setText(subtitle);
        subtitleView.setTextSize(13f);
        subtitleView.setTextColor(Miuix.secondary(activity));
        subtitleView.setPadding(0, dp(2), 0, 0);
        texts.addView(subtitleView);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView arrow = new TextView(activity);
        arrow.setText("›");
        arrow.setTextSize(28f);
        arrow.setTextColor(Miuix.secondary(activity));
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(28), -2));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void openQqGroup(String group) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "mqqapi://card/show_pslcard?src_type=internal&version=1&uin="
                            + group + "&card_type=group&source=qrcode"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
            return;
        } catch (Throwable ignored) {
        }
        openUrl("https://qm.qq.com/cgi-bin/qm/qr?group_code=" + group);
    }

    private void openUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }
}
