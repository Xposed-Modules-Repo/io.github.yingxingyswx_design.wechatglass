package com.wechatglass;

import androidx.activity.ComponentActivity;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.wechatglass.liquidnav.LiquidTabBarView;

import io.github.yingxingyswx_design.wechatglass.R;

/** Secondary debug menu reached from the About page. */
public class DebugActivity extends ComponentActivity {

    private DebugPanelView wechatPage;
    private DebugModulePageView modulePage;
    private ScrollView[] pageScrolls;
    private FrameLayout contentHost;
    private LiquidTabBarView tabBar;
    private int currentTab;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int bg = Miuix.background(this);
        int onBg = Miuix.text(this);
        boolean night = Miuix.dark(this);
        getWindow().setBackgroundDrawable(new ColorDrawable(bg));
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(bg);
        int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(night ? 0 : flags);

        int statusHeight = statusBarHeight();
        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setBackgroundColor(bg);

        FrameLayout bar = new FrameLayout(this);
        bar.setPadding(0, statusHeight, 0, 0);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(32f);
        back.setTextColor(onBg);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setFocusable(true);
        back.setContentDescription("返回");
        back.setPadding(dp(16), 0, dp(16), 0);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new FrameLayout.LayoutParams(
                dp(56), dp(56), Gravity.START | Gravity.TOP));

        TextView title = new TextView(this);
        title.setText("调试功能");
        title.setTextSize(20f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(onBg);
        title.setGravity(Gravity.CENTER);
        bar.addView(title, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        main.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56) + statusHeight));

        main.addView(buildSharedHeader(), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentHost = new FrameLayout(this);
        contentHost.setBackgroundColor(bg);

        wechatPage = new DebugPanelView(this);
        modulePage = new DebugModulePageView(this);
        ScrollView wechatScroll = makePage(wechatPage);
        ScrollView moduleScroll = makePage(modulePage);
        pageScrolls = new ScrollView[]{wechatScroll, moduleScroll};
        contentHost.addView(wechatScroll, new FrameLayout.LayoutParams(-1, -1));
        contentHost.addView(moduleScroll, new FrameLayout.LayoutParams(-1, -1));
        main.addView(contentHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView bugHint = new TextView(this);
        bugHint.setText("提交bug请填写手机系统是什么与安卓版本");
        bugHint.setTextSize(11f);
        bugHint.setTextColor(Miuix.secondary(this));
        bugHint.setGravity(Gravity.CENTER);
        bugHint.setPadding(0, dp(4), 0, dp(92));
        main.addView(bugHint, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout shell = new FrameLayout(this);
        shell.setBackgroundColor(bg);
        shell.setClipChildren(false);
        shell.addView(main, new FrameLayout.LayoutParams(-1, -1));

        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(this);
        boolean miuix = Miuix.enabled(this);
        int navActive = miuix ? Miuix.text(this) : scheme.primary;
        int navInactive = miuix ? Miuix.secondary(this) : scheme.onSurfaceVariant;
        int navAccent = miuix ? Miuix.accent(this) : scheme.primary;
        int navContainer = miuix
                ? (night ? 0x66121212 : 0x66FAFAFA)
                : withAlpha(scheme.surfaceContainer, 0x66);
        tabBar = new LiquidTabBarView(this, contentHost,
                new String[]{"微信调试", "模块App调试"},
                new int[]{R.drawable.ic_glass, R.drawable.ic_other},
                navActive, navInactive, navAccent, navContainer, !night);
        tabBar.setOnTabSelected(this::showTab);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                dp(360), dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        navLp.bottomMargin = dp(16);
        shell.addView(tabBar, navLp);
        setContentView(shell);

        if (DebugConfig.debugMode(this) && !DebugConfig.xlogLogcat(this)) {
            DebugConfig.prefs(this).edit()
                    .putBoolean(DebugConfig.KEY_DEBUG_XLOG, true).commit();
        }
        DebugConfig.sendDebugConfig(this);
        DebugConfig.syncDebugProp(this);
        showTab(0);
        tabBar.post(() -> tabBar.refreshBackdrop());
    }

    private View buildSharedHeader() {
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(16), dp(8), dp(16), dp(6));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Miuix.card(this));
        bg.setCornerRadius(dp(20));
        card.setBackground(bg);

        TextView warning = new TextView(this);
        warning.setText("必须给予Root权限\n"
                + "微信调试日志可能包含敏感信息，请提交给开发者本人"
                + "（开发者看敏感信息统一死全家）");
        warning.setTextSize(13f);
        warning.setTextColor(Miuix.danger(this));
        warning.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        warning.setLineSpacing(0, 1.2f);
        card.addView(warning, new LinearLayout.LayoutParams(-1, -2));

        wrap.addView(card, new FrameLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private ScrollView makePage(View content) {
        int bg = Miuix.background(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(4), dp(16), dp(24));
        page.addView(content, new LinearLayout.LayoutParams(-1, -2));
        scroll.addView(page);
        scroll.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            if (tabBar != null) {
                tabBar.refreshBackdrop();
            }
        });
        return scroll;
    }

    private void showTab(int index) {
        if (pageScrolls == null || index < 0 || index >= pageScrolls.length) {
            return;
        }
        currentTab = index;
        for (int i = 0; i < pageScrolls.length; i++) {
            pageScrolls[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        if (tabBar != null) {
            tabBar.setSelected(index);
            tabBar.refreshBackdrop();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        FeedbackShare.onActivityResult(this, requestCode, resultCode, data);
    }

    private void showWarning(String title, String message, String positive,
                             Runnable action) {
        if (Miuix.enabled(this)) {
            MiuixDialogs.showWarningMessage(this, title, message,
                    positive, action, "取消", null);
        } else {
            com.wechatglass.m3.M3EDialog.showWarningMessage(this, title, message,
                    positive, action, "取消", null);
        }
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }
}
