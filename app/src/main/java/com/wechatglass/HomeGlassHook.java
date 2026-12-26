package com.wechatglass;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import de.robv.android.xposed.XposedHelpers;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Home (LauncherUI) top bar: same three floating glass islands as the chat top
 * bar, plus transparent status bar. Only the home ActionBar and list padding are
 * touched.
 */
public final class HomeGlassHook {

    private static final String TAG = "WeChatGlassHome";
    private static final boolean DEBUG_HIDE_OVERLAY = false;
    private static final Map<Activity, HomeGlassHook> INSTANCES = new WeakHashMap<>();
    private static volatile boolean nativeBarAllowed;
    /** setTo(): 0 = Weixin, 1 = Discover, 2 = Contacts, 3 = Me; -1 until known. */
    private static volatile int bottomTab = -1;

    /**
     * Repaints WeChat's native tab icon/label with the current theme accent.
     * The native layout, ripple, red dots and click handling stay untouched.
     */
    static void applyBottomTabTheme(Object tabView, int index) {
        if (tabView != null) {
            bottomTabView = new java.lang.ref.WeakReference<>(tabView);
        }
        Object target = tabView != null ? tabView
                : (bottomTabView == null ? null : bottomTabView.get());
        if (!(target instanceof View)) {
            return;
        }
        try {
            com.wechatglass.m3.M3ColorScheme scheme =
                    com.wechatglass.m3.M3Theme.colors(((View) target).getContext());
            int selected = scheme.primary;
            int idle = scheme.onSurfaceVariant;
            // MainTabUI.onPageScrolled interpolates between these fields every
            // frame; changing only the TextViews would be overwritten as soon
            // as the user swipes. Replace the source colors + channel deltas.
            int sr = (selected >> 16) & 0xFF;
            int sg = (selected >> 8) & 0xFF;
            int sb = selected & 0xFF;
            int ir = (idle >> 16) & 0xFF;
            int ig = (idle >> 8) & 0xFF;
            int ib = idle & 0xFF;
            de.robv.android.xposed.XposedHelpers.setIntField(target, "m", selected);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "n", sr);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "o", sg);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "p", sb);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "q", idle);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "r", ir);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "s", ig);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "t", ib);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "u", sr - ir);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "v", sg - ig);
            de.robv.android.xposed.XposedHelpers.setIntField(target, "w", sb - ib);

            String[] fields = {"f", "h", "g", "i"};
            for (int i = 0; i < fields.length; i++) {
                Object tab = de.robv.android.xposed.XposedHelpers
                        .getObjectField(target, fields[i]);
                if (tab == null) {
                    continue;
                }
                android.widget.TextView label = (android.widget.TextView)
                        de.robv.android.xposed.XposedHelpers
                                .getObjectField(tab, "f");
                if (label != null) {
                    label.setTextColor(i == index ? selected : idle);
                }
                Object icon = de.robv.android.xposed.XposedHelpers
                        .getObjectField(tab, "e");
                if (icon != null) {
                    Object selectedPaint = de.robv.android.xposed.XposedHelpers
                            .getObjectField(icon, "m");
                    Object idlePaint = de.robv.android.xposed.XposedHelpers
                            .getObjectField(icon, "n");
                    if (selectedPaint instanceof android.graphics.Paint) {
                        ((android.graphics.Paint) selectedPaint).setColorFilter(
                                new android.graphics.PorterDuffColorFilter(
                                        i == index ? scheme.primary : scheme.onSurfaceVariant,
                                        android.graphics.PorterDuff.Mode.SRC_ATOP));
                    }
                    if (idlePaint instanceof android.graphics.Paint) {
                        ((android.graphics.Paint) idlePaint).setColorFilter(
                                new android.graphics.PorterDuffColorFilter(
                                        scheme.onSurfaceVariant,
                                        android.graphics.PorterDuff.Mode.SRC_ATOP));
                    }
                    if (icon instanceof View) {
                        ((View) icon).invalidate();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    static void onBottomTab(int tab) {
        Log.i(TAG, "setTo " + tab + " (prev bottomTab=" + bottomTab + ")");
        if (tab > 0) {
            lastTab = tab;
        }
        if (bottomTab == tab) {
            // Returning from 服务 makes WeChat call setTo(3) while the value is
            // already 3. Do not drop that call: MoreTabUI may rebuild its
            // container right after it and drop the MD page. Re-sync after the
            // rebuild instead of waiting for a tab value that never changes.
            if (tab > 0) {
                for (HomeGlassHook hook : INSTANCES.values()) {
                    try {
                        hook.scheduleMdResync();
                    } catch (Throwable ignored) {
                    }
                }
            }
            return;
        }
        bottomTab = tab;
        for (HomeGlassHook hook : INSTANCES.values()) {
            try {
                if (hook.currentTabIndex() == tab) {
                    hook.updateTabState();
                } else {
                    // The tab bar changed before the Pager did. Do not let
                    // updateTabState's strong Pager signal immediately undo the
                    // tab the host just selected; verify/correct the Pager first.
                    hook.scheduleMdResync();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Decides whether a programmatic {@code setTo(0)} should be redirected to
     * the tab the user was on. Called from the setTo hook before WeChat runs it:
     * a real tap happens while LauncherUI has window focus, a return from a
     * full-screen page does not.
     */
    static int tabToKeepOnProgrammaticZero(View tabView) {
        return programmaticReturnTab();
    }

    /**
     * Also protect the Pager itself. WeChat's return path can call
     * {@code ViewPager.setCurrentItem(0)} separately from the bottom-tab
     * {@code setTo(0)} call; swallowing only the latter still leaves the Pager
     * (and therefore the visible page) on tab 0. This is used by the existing
     * pager intercept in TabBarBridge.
     */
    public static int tabToKeepOnProgrammaticPager(int targetTab) {
        return targetTab == 0 ? programmaticReturnTab() : -1;
    }

    private static int programmaticReturnTab() {
        if (bottomTab <= 0) {
            return -1;
        }
        long leftAt = leftLauncherAt;
        if (leftAt == 0L) {
            // LauncherUI never paused: this is a real tab tap, not a return.
            return -1;
        }
        if (android.os.SystemClock.uptimeMillis() - leftAt > 30 * 60 * 1000L) {
            return -1;
        }
        return bottomTab;
    }

    /** Last tab the user actually selected, kept across a LauncherUI rebuild. */
    private static int lastTab = -1;
    /** Tab to return to after closing the 服务 page. */
    private static volatile int serviceReturnTab = -1;
    private static volatile long serviceReturnAt;

    static void onServiceOpening(int originTab) {
        if (originTab < 0 || originTab > 3) {
            return;
        }
        serviceReturnTab = originTab;
        serviceReturnAt = android.os.SystemClock.uptimeMillis();
    }

    private static void restoreServiceTabAfterResume(final Activity activity) {
        final int target = serviceReturnTab;
        final long at = serviceReturnAt;
        if (target < 0 || android.os.SystemClock.uptimeMillis() - at > 15000L) {
            return;
        }
        serviceReturnTab = -1;
        android.view.View decor = activity.getWindow() == null ? null
                : activity.getWindow().getDecorView();
        if (decor == null) {
            return;
        }
        decor.postDelayed(() -> switchHomeTab(activity, target), 180L);
        decor.postDelayed(() -> switchHomeTab(activity, target), 420L);
    }

    private static void switchHomeTab(Activity activity, int tab) {
        HomeGlassHook hook = INSTANCES.get(activity);
        if (hook == null) {
            return;
        }
        try {
            int current = bottomTab;
            if (hook.pagerView != null) {
                Object value = XposedHelpers.callMethod(hook.pagerView, "getCurrentItem");
                if (value instanceof Integer) {
                    current = (Integer) value;
                }
            }
            if (current == tab) {
                return;
            }
            // Only undo the tab WeChat's return path or our own 我-tab detour
            // introduced; a tab the user tapped in the meantime wins.
            if (tab == 3) {
                if (current != 0) return;
            } else if (tab == 0) {
                if (current != 3) return;
            } else if (current != 0 && current != 3) {
                return;
            }
            Object tabView = bottomTabView == null ? null : bottomTabView.get();
            if (tabView != null) {
                XposedHelpers.callMethod(tabView, "setTo", tab);
            } else if (hook.pagerView != null) {
                XposedHelpers.callMethod(hook.pagerView, "setCurrentItem", tab, false);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Uptime when LauncherUI last paused; 0 when it is in the foreground. */
    private static volatile long leftLauncherAt;
    /** Short window after resume where WeChat may still apply its own setTo(0). */
    private static volatile long resumeGraceUntil;

    /** Called from the LauncherUI.onPause hook (read-only lifecycle). */
    static void onLauncherPause() {
        onLauncherPause(null);
    }

    /** Also records the per-activity lifecycle signal for the state arbiter. */
    static void onLauncherPause(Activity activity) {
        leftLauncherAt = android.os.SystemClock.uptimeMillis();
        if (activity != null) {
            HomeGlassHook hook = INSTANCES.get(activity);
            if (hook != null) {
                hook.launcherResumed = false;
            }
        }
    }

    private static void onLauncherResume() {
        leftLauncherAt = 0L;
        // WeChat applies the return-to-home switch slightly after onResume;
        // keep a 2.5s grace window so that call is caught as well.
        resumeGraceUntil = android.os.SystemClock.uptimeMillis() + 2500L;
    }

    /**
     * Coming back from a full-screen WeChat page (for example 我 → 服务) can
     * recreate LauncherUI at tab 0. If this process has already seen a real tab
     * selection, put the user back where they were instead of dumping them on
     * the home page.
     */
    private void restoreLastTab() {
        if (pagerView == null || lastTab <= 0 || lastTab > 3) {
            return;
        }
        try {
            Object current = XposedHelpers.callMethod(pagerView, "getCurrentItem");
            int index = current instanceof Integer ? (Integer) current : 0;
            if (index != 0) {
                return;
            }
            XposedHelpers.callMethod(pagerView, "setCurrentItem", lastTab, false);
            Log.i(TAG, "restore last tab " + lastTab);
        } catch (Throwable ignored) {
        }
    }

    static boolean isNativeBarAllowed() {
        return nativeBarAllowed;
    }

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int tint;
    private final int border;

    private View decor;
    private View actionBar;
    private View pagerView;
    private View toolbar;
    private View titleView;
    private View leftView;
    private View rightView;
    private View searchView;
    private View plusView;

    private FrameLayout overlay;
    private GlassLayerView glassLayer;
    private View progressiveBlur;
    private View bottomProgressiveBlur;
    private boolean homeWallLoop;
    private int homeWallTicks;
    private int scrollLogCount;
    private GlassChipView leftChip;
    private GlassChipView titleChip;
    private GlassChipView searchChip;
    private GlassChipView plusChip;
    private GlassChipView scanChip;
    private HomeCategoryBar categoryBar;
    private int barAttempts;
    private HomeCategoryPage categoryPage;
    private M3PageHost pages;
    private android.widget.ListView homeListView;
    /** 8.0.81+ home list can be a RecyclerView instead of ConversationListView. */
    private ViewGroup homeListAnchor;
    private View taskBarContainer;
    /** Original chrome of TaskBarContainer's fake top bar (field o). */
    private int taskBarFakeHeight = Integer.MIN_VALUE;
    private int taskBarFakeVisibility = View.VISIBLE;
    private float taskBarFakeAlpha = 1f;
    private boolean miniProgramShown;
    private int miniHits;
    private long attachedAt;
    private View topMask;
    private int tabMode; // 0 = full, 1 = title only, 2 = no bar
    private int actionBarHeight;
    /** Native chrome saved before the home page turns the ActionBar invisible. */
    private Drawable actionBarOriginalBackground;
    private float actionBarOriginalElevation;
    private Drawable toolbarOriginalBackground;
    private float toolbarOriginalElevation;
    private Drawable leftViewOriginalBackground;
    private float leftViewOriginalElevation;
    private boolean nativeBarChromeActive;
    private boolean tabSignalMismatchLogged;

    /** Native bar visibility/alpha captured before the home hook hides it. */
    private final WeakHashMap<View, BarState> hiddenNativeBars = new WeakHashMap<>();

    private static final class BarState {
        final int visibility;
        final float alpha;

        BarState(int visibility, float alpha) {
            this.visibility = visibility;
            this.alpha = alpha;
        }
    }
    private int legacyTopInset;
    private boolean legacyRemoved;
    private View frostedContent;
    private int lastFrostTop = -1;
    private GlassRenderer renderer;
    private View list;
    private int listBaseTop;
    private int listBaseBottom;
    private boolean installed;
    private int attempts;
    private boolean overlaySet;
    /** True while WeChat shows an embedded chat over the launcher's tab container. */
    private boolean embeddedChatActive;
    private boolean launcherResumed;
    private final UiStateArbiter uiState = new UiStateArbiter();
    private boolean indexFallbackApplied;
    private long lastGeometrySignature = Long.MIN_VALUE;
    private String lastStatusLayerLog;
    private int lastWindowStatusBarColor = Integer.MIN_VALUE;

    private final Runnable mdResync = new Runnable() {
        @Override
        public void run() {
            if (activity == null || activity.isFinishing() || activity.isDestroyed()
                    || !launcherResumed || embeddedChatActive) {
                return;
            }
            refreshPagerReference();
            // A tab-bar callback can arrive before the Pager finishes moving.
            // If the Pager is still on the old page, correct it before the
            // strong Pager signal in updateTabState is allowed to win.
            final int desired = bottomTab;
            if (desired > 0 && pagerView != null && pagerView.isAttachedToWindow()) {
                int current = currentTabIndex();
                if (current >= 0 && current != desired) {
                    try {
                        XposedHelpers.callMethod(
                                pagerView, "setCurrentItem", desired, true);
                        if (HookConfig.debugModeEnabled(activity)) {
                            android.util.Log.i(TAG, "MD pager fix "
                                    + current + " -> " + desired);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            // The native tab (MoreTabUI) can rebuild its fragment/container while
            // the pager stays on tab 3. That rebuild detaches or covers the MD
            // page, so re-run show(3) after it settles instead of relying on a
            // tab-change callback that will never happen.
            updateTabState();
            // updateTabState() resolves the tab through several fallback
            // signals. The tab bar can already be on 3 while one of those
            // signals is briefly unavailable, so explicitly re-show the tab the
            // host was told to keep.
            if (pages != null && bottomTab > 0) {
                pages.show(bottomTab);
            }
            if (HookConfig.debugModeEnabled(activity)) {
                android.util.Log.i(TAG, "MD resync tab=" + bottomTab);
            }
        }
    };

    private void scheduleMdResync() {
        handler.removeCallbacks(mdResync);
        handler.postDelayed(mdResync, 250L);
        handler.postDelayed(mdResync, 700L);
        handler.postDelayed(mdResync, 1200L);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!installed) {
                return;
            }
            if (!launcherResumed) {
                // A full ChattingUI is on top: keep only a low-frequency
                // fallback instead of scanning the hidden home list every 600ms.
                handler.postDelayed(this, 3000L);
                return;
            }
            UiStateSnapshot snapshot = captureUiSnapshot();
            UiState state = uiState.update(snapshot);
            boolean embeddedVisible = state == UiState.EMBEDDED_CHAT;
            if (embeddedVisible != embeddedChatActive) {
                setEmbeddedChatActive(embeddedVisible);
                if (embeddedVisible) {
                    handler.postDelayed(this, 600L);
                    return;
                }
            } else if (embeddedVisible) {
                // LauncherUI's status-bar frame otherwise paints an opaque
                // strip over the embedded chat's top progressive blur.
                clearStatusBarScrim("embedded-tick");
                handler.postDelayed(this, 600L);
                return;
            }
            // WeChat re-shows its ActionBar on tab switches; keep ours on top
            // and the native one hidden without running the full geometry pass.
            keepNativeBarHidden();
            if (bottomProgressiveBlur == null) {
                View bg = categoryPage != null ? categoryPage : findVisibleList(decor);
                if (bg instanceof ViewGroup) {
                    ensureHomeBottomProgressiveBlur((ViewGroup) bg);
                }
            }
            suppressTaskBarHeader();
            if (allowNativeBars()) {
                applyNativeStatusBar();
                ensureNativeListTopInset();
            }
            clearStatusBarScrim("tick");
            if (tabMode == 0) {
                // WeChat repaints the status strip on resume/scroll; re-clear it
                // on the existing tick instead of hooking its setter.
                paintStatusStrip();
            }
            checkWindowStatusBarColor();
            applyMdStatusBarTransparent(bottomTab);
            if (homeListView != null) {
                // WeChat can replace the adapter again on resume; this is a
                // cheap identity check, not a re-wrap.
                HomeConversationFilter.attach(homeListView);
            } else if (homeListAnchor != null) {
                // 8.0.81's native home is a RecyclerView. Attach its adapter in
                // both modes: with MD on, the hidden native list still provides
                // the real long-click model; category switches must refresh it
                // too or some group chats disappear from the menu lookup.
                HomeConversationFilter.attachNative(homeListAnchor);
            }
            if (ConversationIndex.failed() && !indexFallbackApplied) {
                indexFallbackApplied = true;
                android.util.Log.w("WeChatGlass", "HL index unavailable; showing WeChat's own list");
                updateTabState();
            }
            if (ConversationIndex.loaded() && indexFallbackApplied) {
                indexFallbackApplied = false;
                Log.i(TAG, "HL index recovered; restoring the MD list");
                updateTabState();
            }
            if (categoryPage != null && ConversationIndex.loaded()) {
                // The index loads on a background thread; the first show() can
                // happen before it has any conversations. Show once per index
                // version (and after every explicit reload).
                int version = ConversationIndex.version();
                if (!categoryPageFilled || version != lastIndexVersion
                        || !categoryPage.hasRows()) {
                    categoryPageFilled = true;
                    lastIndexVersion = version;
                    categoryPage.show(HomeConversationFilter.mode());
                }
                // Keep the unread/read badges live: re-read rconversation on a
                // background thread every couple of seconds. The version bump on
                // completion makes the next tick re-render the list.
                long nowMs = android.os.SystemClock.uptimeMillis();
                if (nowMs - lastIndexRefresh > 2500L) {
                    lastIndexRefresh = nowMs;
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            ConversationIndex.refresh();
                        }
                    }, "wxglass-refresh").start();
                }
            }
            scanNativeRows();
            long now = android.os.SystemClock.uptimeMillis();
            long sinceAttach = now - attachedAt;
            if (isMiniProgramSurface()) {
                miniHits++;
            } else {
                miniHits = 0;
            }
            // Two consecutive hits (~1.2s) and never during the launch
            // transition, where the TaskBar container is briefly at the top.
            boolean miniStable = sinceAttach > 2500L && miniHits >= 2;
            if (miniStable != miniProgramShown) {
                miniProgramShown = miniStable;
                android.util.Log.i("WeChatGlass", "HL mini=" + miniStable
                        + " hits=" + miniHits
                        + " taskTop=" + taskBarTop()
                        + " first=" + (homeListView == null ? -1
                        : homeListView.getFirstVisiblePosition()));
                updateTabState();
            }
            refreshNativeBars();
            refreshTopBarIcons();
            if (decor != null && HookConfig.balanceCardEnabled(activity)) {
                long scanNow = android.os.SystemClock.uptimeMillis();
                if (scanNow - lastWalletScan > 2500L) {
                    lastWalletScan = scanNow;
                    // Passive: only reads text WeChat already rendered.
                    WalletBalanceCache.capture(activity, decor);
                }
            }
            // The TaskBar header is the list's first row. The adapter swap
            // pins the list to the first conversation synchronously, so no
            // periodic correction is needed here.
            maybeUpdateGeometry();
            handler.postDelayed(this, 600L);
        }
    };

    /** Captures the raw signals used by the per-activity state arbiter. */
    private UiStateSnapshot captureUiSnapshot() {
        boolean focused = activity != null && activity.hasWindowFocus();
        boolean pagerPresent = pagerView != null;
        boolean pagerShown = pagerPresent && pagerView.isShown();
        int tabIndex = currentTabIndex();
        boolean chatFragment = hasVisibleChatFragment();
        boolean chatHook = ChatGlassHook.isAttached(activity);
        boolean decorShown = decor != null && decor.isShown();
        boolean homeChrome = overlay != null && overlay.isShown();
        return new UiStateSnapshot(android.os.SystemClock.uptimeMillis(),
                focused, launcherResumed, pagerPresent, pagerShown, tabIndex,
                chatFragment, chatHook, decorShown, homeChrome);
    }

    private int currentTabIndex() {
        if (pagerView == null) {
            return -1;
        }
        try {
            Object current = XposedHelpers.callMethod(pagerView, "getCurrentItem");
            return current instanceof Integer ? (Integer) current : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * Finds a visible Fragment whose view is outside the tab pager and owns
     * both an input box and a message list. The embedded chat fragment added to
     * LauncherUI satisfies this; the tab fragments live inside the pager.
     */
    private boolean hasVisibleChatFragment() {
        if (activity == null || pagerView == null) {
            return false;
        }
        try {
            Object manager = activity.getClass()
                    .getMethod("getSupportFragmentManager").invoke(activity);
            if (manager == null) {
                return false;
            }
            Object value = manager.getClass().getMethod("getFragments").invoke(manager);
            if (!(value instanceof java.util.List)) {
                return false;
            }
            Class<?> recyclerViewType = null;
            try {
                // Load with WeChat's own class loader. This module's class
                // loader cannot link against WeChat's androidx classes directly.
                recyclerViewType = Class.forName(
                        "androidx.recyclerview.widget.RecyclerView", false,
                        activity.getClassLoader());
            } catch (Throwable ignored) {
            }
            for (Object fragment : (java.util.List<?>) value) {
                if (fragment == null) {
                    continue;
                }
                Object viewValue = fragment.getClass()
                        .getMethod("getView").invoke(fragment);
                if (!(viewValue instanceof View)) {
                    continue;
                }
                View view = (View) viewValue;
                if (!view.isShown()) {
                    continue;
                }
                if (isInside(view, pagerView) || isInside(pagerView, view)) {
                    continue;
                }
                if (recyclerViewType != null
                        && containsInstance(view, android.widget.EditText.class, 0)
                        && containsInstance(view, recyclerViewType, 0)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isInside(View candidate, View ancestor) {
        if (candidate == null || ancestor == null) {
            return false;
        }
        View current = candidate;
        int guard = 0;
        while (current != null && guard++ < 64) {
            if (current == ancestor) {
                return true;
            }
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return false;
    }

    private static boolean containsInstance(View view, Class<?> type, int depth) {
        if (view == null || depth > 20) {
            return false;
        }
        if (type.isInstance(view)) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsInstance(group.getChildAt(i), type, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void setEmbeddedChatActive(boolean active) {
        if (embeddedChatActive == active) {
            return;
        }
        embeddedChatActive = active;
        Log.i(TAG, "embedded chat " + (active ? "active" : "inactive")
                + " pagerShown=" + (pagerView != null && pagerView.isShown()));
        if (active) {
            clearStatusBarScrim("embedded");
            if (overlay != null) {
                overlay.setVisibility(View.GONE);
            }
            if (categoryBar != null) {
                categoryBar.setVisibility(View.GONE);
            }
            if (categoryPage != null) {
                categoryPage.setVisibility(View.GONE);
            }
            if (progressiveBlur != null) {
                progressiveBlur.setVisibility(View.GONE);
            }
            if (bottomProgressiveBlur != null) {
                bottomProgressiveBlur.setVisibility(View.GONE);
            }
            setChipVisible(leftChip, false);
            setChipVisible(titleChip, false);
            setChipVisible(searchChip, false);
            setChipVisible(plusChip, false);
            setChipVisible(scanChip, false);
            com.wechatglass.liquidtab.LiquidGlassInstaller.setHomeBarVisible(false);
            ChatGlassHook.attach(activity);
            ChatBubbleStyler.attach(activity);
        } else {
            ChatGlassHook.detach(activity);
            ChatBubbleStyler.detach(activity);
            com.wechatglass.liquidtab.LiquidGlassInstaller.setHomeBarVisible(true);
            updateTabState();
            applySystemBars();
            if (renderer != null) {
                renderer.requestUpdate();
            }
        }
    }

    static boolean isEmbeddedChatActive(android.content.Context context) {
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) {
                break;
            }
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof Activity)) {
            return false;
        }
        HomeGlassHook hook = INSTANCES.get(context);
        return hook != null && hook.embeddedChatActive;
    }

    /**
     * Context-aware interceptor state for the global ActionBar visibility hook.
     * The home tab and the Material-on pages keep the native bar hidden; the
     * native 通讯录 / 发现 pages must be allowed to show it again.
     */
    static boolean isNativeBarAllowed(android.content.Context context) {
        while (context instanceof android.content.ContextWrapper) {
            if (context instanceof Activity) {
                break;
            }
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof Activity)) {
            return false;
        }
        HomeGlassHook hook = INSTANCES.get(context);
        return hook != null && hook.allowNativeBars();
    }

    /**
     * The home page paints its own status-bar strip: a full-width child of the
     * page root, exactly status-bar height, with WeChat's #EDEDED fill. The
     * window colour is already transparent, so this view is what showed as a
     * grey band. Paint it with our page surface so the bar reads as transparent.
     */
    /**
     * WeChat paints a status-bar-height strip inside the home page in two
     * places: one view under {@code MainUIView} (TaskBar's own strip) and one
     * direct child of the page's {@code FrostedContentView} (MainUI.y0). Both
     * get {@code #EDEDED}. Clearing them lets our page surface show through the
     * status bar; the tick re-runs this because WeChat repaints on resume.
     */
    private void paintStatusStrip() {
        if (decor == null || !(pagerView instanceof ViewGroup)) {
            return;
        }
        try {
            ViewGroup pager = (ViewGroup) pagerView;
            if (pager.getChildCount() == 0) {
                return;
            }
            View page = pager.getChildAt(0);
            int status = Ui.statusBarHeight(decor);
            clearStrips(page, status, page.getWidth(), 0);
        } catch (Throwable ignored) {
        }
    }

    private void clearStrips(View view, int status, int pageWidth, int depth) {
        if (view == null || depth > 9) {
            return;
        }
        if (view.getWidth() > 0 && view.getHeight() > 0
                && Math.abs(view.getHeight() - status) <= 4
                && Math.abs(view.getWidth() - pageWidth) <= 4) {
            android.graphics.drawable.Drawable background = view.getBackground();
            if (background instanceof android.graphics.drawable.ColorDrawable
                    && ((android.graphics.drawable.ColorDrawable) background).getColor()
                    != Color.TRANSPARENT) {
                view.setBackgroundColor(Color.TRANSPARENT);
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearStrips(group.getChildAt(i), status, pageWidth, depth + 1);
            }
        }
    }

    /**
     * WeChat replaces the conversation page when returning from a native page
     * (e.g. 服务). The custom list is a child of that page, so it disappears
     * with it; put it back on the new instance instead of staying native.
     */
    private void keepNativeBarHidden() {
        if (embeddedChatActive) {
            return;
        }
        suppressNativeBars(decor);
        if (overlay != null && overlay.getParent() instanceof ViewGroup) {
            overlay.bringToFront();
        }
    }

    private void maybeUpdateGeometry() {
        long signature = geometrySignature();
        if (signature == lastGeometrySignature) {
            return;
        }
        lastGeometrySignature = signature;
        updateGeometry();
    }

    private long geometrySignature() {
        int decorWidth = decor == null ? 0 : decor.getWidth();
        int decorHeight = decor == null ? 0 : decor.getHeight();
        int barWidth = actionBar == null ? 0 : actionBar.getWidth();
        int barHeight = actionBar == null ? 0 : actionBar.getHeight();
        int barTop = actionBar == null ? 0 : actionBar.getTop();
        int listPadding = list == null ? 0 : list.getPaddingTop();
        long signature = decorWidth;
        signature = signature * 31 + decorHeight;
        signature = signature * 31 + barWidth;
        signature = signature * 31 + barHeight;
        signature = signature * 31 + barTop;
        signature = signature * 31 + listPadding;
        signature = signature * 31 + tabMode;
        signature = signature * 31 + (toolbar == null ? 0 : toolbar.getVisibility());
        signature = signature * 31 + (HomeConversationFilter.nativeActive() ? 1 : 0);
        signature = signature * 31 + (HookConfig.unifiedList(activity) ? 1 : 0);
        return signature;
    }

    private HomeGlassHook(Activity activity) {
        this.activity = activity;
        boolean night = Ui.isNight(activity);
        // Solid WeChat white / dark grey; see ChatGlassHook for rationale.
        this.tint = night ? 0xFF2C2C2C : 0xFFFFFFFF;
        this.border = night ? 0x1AFFFFFF : 0x1A000000;
    }

    static void attach(Activity activity) {
        if (activity == null) {
            return;
        }
        HomeGlassHook old = INSTANCES.get(activity);
        if (old != null) {
            // Returning to the home tab must not rebuild the switch: a fresh
            // bar starts its position spring at 0 and replays the selection
            // animation, which looked like an endless tab-switch loop.
            old.updateTabState();
            old.keepNativeBarHidden();
            return;
        }
        HomeGlassHook hook = new HomeGlassHook(activity);
        INSTANCES.put(activity, hook);
        hook.install();
    }

    static void detach(Activity activity) {
        HomeGlassHook hook = INSTANCES.remove(activity);
        if (hook != null) {
            hook.destroy();
        }
    }

    static void reapplyStatusBar(Activity activity) {
        onLauncherResume();
        restoreServiceTabAfterResume(activity);
        HomeGlassHook hook = INSTANCES.get(activity);
        if (hook != null) {
            hook.launcherResumed = true;
            hook.handler.removeCallbacks(hook.tick);
            hook.handler.postDelayed(hook.tick, 0L);
            if (hook.embeddedChatActive) {
                return;
            }
            hook.refreshPagerReference();
            // Returning from a full-screen page (service, album, etc.) can
            // rebuild MoreTabUI's container without changing the pager tab.
            // Re-apply the MD host after the rebuild has settled.
            hook.scheduleMdResync();
            // Home is transparent; MD pages must also stay transparent because
            // WeChat otherwise repaints their window status bar #EDEDED.
            if (bottomTab <= 0) {
                hook.applyStatusBar(false);
            }
            hook.applyMdStatusBarTransparent(bottomTab);
            hook.logResumeState();
        }
    }

    /**
     * Coming back from a full-screen page (我 → 服务 etc.) can leave the pager on
     * tab 0 while the bottom tab the user picked is still 1..3. Put the pager
     * back on that tab. An intentional switch to 微信 goes through setTo(0), so
     * bottomTab is 0 there and nothing is restored.
     */
    /** Temporary: lists every pager on screen with its current page. */
    private void logAllPagers() {
        if (decor == null) {
            return;
        }
        StringBuilder sb = new StringBuilder("pagers:");
        collectPagers(decor, 0, sb);
        Log.i(TAG, sb.toString());
    }

    private void collectPagers(View view, int depth, StringBuilder sb) {
        if (view == null || depth > 30) {
            return;
        }
        if (view.getClass().getName().contains("ViewPager")) {
            int current = -1;
            try {
                Object c = XposedHelpers.callMethod(view, "getCurrentItem");
                if (c instanceof Integer) {
                    current = (Integer) c;
                }
            } catch (Throwable ignored) {
            }
            int children = view instanceof ViewGroup ? ((ViewGroup) view).getChildCount() : -1;
            int[] loc = new int[2];
            view.getLocationOnScreen(loc);
            sb.append(' ').append(view.getClass().getSimpleName())
                    .append("#").append(Integer.toHexString(view.getId()))
                    .append("@").append(loc[0]).append(',').append(loc[1])
                    .append(" cur=").append(current)
                    .append(" n=").append(children)
                    .append(view == pagerView ? "*" : "");
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectPagers(group.getChildAt(i), depth + 1, sb);
            }
        }
    }

    /** Diagnostic: prints the intent WeChat uses to bring LauncherUI back. */
    static void logIntent(android.content.Intent intent, String where) {
        if (intent == null) {
            Log.i(TAG, where + " intent=null");
            return;
        }
        StringBuilder sb = new StringBuilder(where)
                .append(" action=").append(intent.getAction())
                .append(" flags=0x").append(Integer.toHexString(intent.getFlags()))
                .append(" data=").append(intent.getDataString());
        android.os.Bundle extras = intent.getExtras();
        if (extras != null) {
            for (String key : extras.keySet()) {
                sb.append(' ').append(key).append('=').append(extras.get(key));
            }
        }
        Log.i(TAG, sb.toString());
    }

    /** Diagnostic only: where the pager is when LauncherUI resumes. */
    private void logResumeState() {
        logAllPagers();
        int index = -1;
        if (pagerView != null) {
            try {
                Object current = XposedHelpers.callMethod(pagerView, "getCurrentItem");
                if (current instanceof Integer) {
                    index = (Integer) current;
                }
            } catch (Throwable ignored) {
            }
        }
        Log.i(TAG, "resume tab=" + index + " bottomTab=" + bottomTab + " (wechat-managed)");
    }

    private void restoreTabOnResume() {
        if (pagerView == null) {
            return;
        }
        logAllPagers();
        try {
            Object current = XposedHelpers.callMethod(pagerView, "getCurrentItem");
            int index = current instanceof Integer ? (Integer) current : 0;
            Log.i(TAG, "resume tab=" + index + " bottomTab=" + bottomTab);
            if (bottomTab <= 0) {
                return;
            }
            if (index == bottomTab) {
                return;
            }
            if (index == 0) {
                // Drive WeChat's own tab switch: setting the pager alone leaves
                // the tab bar and the visible page out of sync.
                Object tabView = bottomTabView == null ? null : bottomTabView.get();
                if (tabView != null) {
                    XposedHelpers.callMethod(tabView, "setTo", bottomTab);
                } else {
                    XposedHelpers.callMethod(pagerView, "setCurrentItem", bottomTab, false);
                }
                Log.i(TAG, "resume restore tab " + bottomTab
                        + " via=" + (tabView != null ? "tabView" : "pager"));
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * WeChat re-shows its ActionBar on some tab switches and rebuilds it with a
     * new page, which is why 通讯录/发现 occasionally showed the native bar. Runs
     * every tick: re-resolve the bar when the old instance detached, then force
     * it gone before it can paint.
     */
    private static final int BAR_GUARD_TAG_KEY = 0x7F0A7778;

    /**
     * Strong signal: the live pager's current item. A detached pager can keep
     * reporting the tab it had before the Activity rebuilt its view tree, so
     * attachment is part of the signal.
     */
    private int strongTabSignal() {
        if (pagerView == null || !pagerView.isAttachedToWindow()) {
            return -1;
        }
        try {
            Object item = XposedHelpers.callMethod(pagerView, "getCurrentItem");
            if (item instanceof Integer) {
                int tab = (Integer) item;
                if (tab >= 0 && tab <= 3) {
                    return tab;
                }
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** Weak signal: the last tab updateTabState observed. */
    private int weakTabSignal() {
        return (bottomTab >= 0 && bottomTab <= 3) ? bottomTab : -1;
    }

    /** Weakest signal: the title WeChat is painting in the shared ActionBar. */
    private int titleTabSignal() {
        String text = titleView instanceof TextView
                ? String.valueOf(((TextView) titleView).getText()) : "";
        String t = text.trim();
        if (t.contains("通讯录") || t.contains("通訊錄") || t.contains("連絡先")
                || t.equalsIgnoreCase("Contacts")) {
            return 1;
        }
        if (t.contains("发现") || t.contains("發現") || t.contains("発見")
                || t.equalsIgnoreCase("Discover")) {
            return 2;
        }
        if (t.equals("我") || t.equals("自分")
                || t.equalsIgnoreCase("Me") || t.equalsIgnoreCase("Mine")) {
            return 3;
        }
        if (t.equals("微信") || t.equalsIgnoreCase("WeChat")
                || t.equalsIgnoreCase("Weixin")) {
            return 0;
        }
        return -1;
    }

    /**
     * Combines strong/weak tab evidence. The live pager wins; bottomTab and the
     * painted title only cover the window before the pager is attached.
     */
    private int resolveTabSignal() {
        int strong = strongTabSignal();
        int weak = weakTabSignal();
        if (strong >= 0) {
            if (weak >= 0 && weak != strong && !tabSignalMismatchLogged) {
                tabSignalMismatchLogged = true;
                Log.i(TAG, "tab signal mismatch strong=" + strong + " weak=" + weak);
            }
            return strong;
        }
        if (weak >= 0) {
            return weak;
        }
        return titleTabSignal();
    }

    /**
     * Interceptor policy. With Material Design off, 通讯录/发现 must be
     * WeChat's original pages, including the native ActionBar. The home tab
     * stays hooked, and with Material Design on the custom pages own their
     * headers so the native bar remains hidden.
     */
    private boolean allowNativeBars() {
        if (embeddedChatActive) {
            return false;
        }
        if (!HookConfig.nativeList(activity)) {
            return false;
        }
        int tab = resolveTabSignal();
        return tab == 1 || tab == 2;
    }

    /** Swaps the shared ActionBar between home glass chrome and native chrome. */
    private void applyNativeBarChrome(boolean nativeChrome) {
        if (nativeBarChromeActive == nativeChrome) {
            return;
        }
        nativeBarChromeActive = nativeChrome;
        if (nativeChrome) {
            // Give every bar the home hook hid back exactly the visibility and
            // alpha WeChat had before the hide. Per-view state is essential:
            // ActionMenuViews and page-owned Toolbars are not all meant to be
            // visible on every tab.
            for (Map.Entry<View, BarState> entry : hiddenNativeBars.entrySet()) {
                View bar = entry.getKey();
                BarState state = entry.getValue();
                if (bar == null || state == null) {
                    continue;
                }
                if (bar.getVisibility() != state.visibility) {
                    bar.setVisibility(state.visibility);
                }
                if (bar.getAlpha() != state.alpha) {
                    bar.setAlpha(state.alpha);
                }
            }
            hiddenNativeBars.clear();
            Ui.restoreActionBarBackground(actionBar, actionBarOriginalBackground,
                    actionBarOriginalElevation);
            restoreChrome(toolbar, toolbarOriginalBackground, toolbarOriginalElevation);
            restoreChrome(leftView, leftViewOriginalBackground, leftViewOriginalElevation);
        } else {
            Ui.clearActionBarBackground(actionBar);
            Ui.transparent(toolbar);
            Ui.transparent(leftView);
        }
    }

    private static void restoreChrome(View view, Drawable background, float elevation) {
        if (view == null) {
            return;
        }
        view.setBackground(background);
        if (Build.VERSION.SDK_INT >= 21) {
            view.setElevation(elevation);
        }
        view.invalidate();
    }

    /**
     * Interceptor for every native bar visibility path (layout listeners,
     * pre-draw refresh and updateTabState). It either restores WeChat's bar or
     * applies the home/M3 hide policy.
     */
    private void interceptNativeBar(View view) {
        if (view == null || embeddedChatActive) {
            return;
        }
        boolean allow = allowNativeBars();
        if (allow) {
            // applyNativeBarChrome restores every bar this hook hid to the
            // exact state WeChat had before we touched it.
            applyNativeBarChrome(true);
            if (view == actionBar || view == toolbar) {
                if (view.getVisibility() != View.VISIBLE) {
                    view.setVisibility(View.VISIBLE);
                }
                if (view.getAlpha() != 1f) {
                    view.setAlpha(1f);
                }
            }
        } else {
            if (view.getVisibility() != View.GONE || view.getAlpha() != 0f) {
                logStatusLayers("bar-intercept "
                        + view.getClass().getSimpleName());
            }
            if (!hiddenNativeBars.containsKey(view)) {
                hiddenNativeBars.put(view,
                        new BarState(view.getVisibility(), view.getAlpha()));
            }
            applyNativeBarChrome(false);
            if (view.getVisibility() != View.GONE) {
                view.setVisibility(View.GONE);
            }
            if (view.getAlpha() != 0f) {
                view.setAlpha(0f);
            }
        }
    }

    private final View.OnLayoutChangeListener barGuardListener = new View.OnLayoutChangeListener() {
        @Override
        public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                   int oldLeft, int oldTop, int oldRight, int oldBottom) {
            if (embeddedChatActive) {
                return;
            }
            interceptNativeBar(v);
        }
    };

    private void refreshNativeBars() {
        if (embeddedChatActive) {
            return;
        }
        try {
            suppressNativeBars(decor);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Walks only the top shell of the view tree (skipping ViewPager/lists) so it
     * is safe to run in OnPreDrawListener and catches newly inflated or
     * re-shown ActionBarContainer/Toolbar instances on 通讯录/发现.
     */
    private void suppressNativeBars(View view) {
        if (embeddedChatActive) {
            return;
        }
        if (view == null) {
            return;
        }
        String name = view.getClass().getName();
        if (name.contains("ActionBarContainer")
                || name.endsWith(".Toolbar")
                || name.contains("ActionMenuView")) {
            if (name.contains("ActionBarContainer")
                    && (actionBar == null || !actionBar.isAttachedToWindow())) {
                actionBar = view;
            }
            interceptNativeBar(view);
            if (!Boolean.TRUE.equals(view.getTag(BAR_GUARD_TAG_KEY))) {
                view.setTag(BAR_GUARD_TAG_KEY, Boolean.TRUE);
                view.addOnLayoutChangeListener(barGuardListener);
            }
        }
        // Skip heavy list/self-built subtrees, but allow descending through
        // ViewPager / FrostedContentView in case a tab hosts its own ActionBar.
        if (name.contains("ListView")
                || name.contains("RecyclerView")
                || name.contains("M3ContactsPage")
                || name.contains("M3GridPage")
                || name.contains("HomeCategoryPage")
                || name.contains("LiquidGlassHostLayout")) {
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                suppressNativeBars(group.getChildAt(i));
            }
        }
    }
    private void install() {
        decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        if (decor == null) {
            return;
        }
        decor.post(new Runnable() {
            @Override
            public void run() {
                if (!tryInstall()) {
                    attempts++;
                    if (attempts < 20) {
                        decor.postDelayed(this, 150L);
                    }
                }
            }
        });
    }

    /**
     * The WeChat storage kernel can initialize later than the first 2.5s on
     * some ROMs. Retry with bounded exponential backoff instead of turning one
     * early failure into a permanent native-list fallback.
     */
    private void startIndexLoad(final ClassLoader cl, final int attempt) {
        if (!installed || activity == null || ConversationIndex.loaded()) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                ConversationIndex.load(cl);
                if (ConversationIndex.loaded() || attempt >= 8) {
                    return;
                }
                final int next = attempt + 1;
                long delay = Math.min(30000L, 2000L << Math.min(attempt, 4));
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        startIndexLoad(cl, next);
                    }
                }, delay);
            }
        }, "wxglass-index-" + attempt).start();
    }

    private boolean tryInstall() {
        if (installed) {
            return true;
        }
        View ab = Ui.findByClass(decor, "androidx.appcompat.widget.ActionBarContainer");
        if (ab == null) {
            return false;
        }
        actionBar = ab;
        // WeChat re-shows its ActionBar on tab switches and when the TaskBar
        // opens; the 600ms tick left a visible flash. Re-hide it the moment it
        // is laid out again.
        actionBar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (embeddedChatActive) {
                    return;
                }
                interceptNativeBar(actionBar);
            }
        });
        // The layout listener still lets one frame through on a freshly created
        // tab page, which showed up as WeChat's ActionBar flashing on 通讯录 /
        // 发现. Re-hide before the frame is drawn instead.
        final View decorView = decor;
        decorView.getViewTreeObserver().addOnPreDrawListener(
                new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        // WeChat sometimes attaches the bar for a freshly built
                        // tab page only after the switch, so re-resolve it and
                        // hide it before this frame is drawn.
                        refreshNativeBars();
                        return true;
                    }
                });
        if (pagerView == null) {
            pagerView = findViewPager(decor);
        }
        toolbar = Ui.findByClass(ab, "androidx.appcompat.widget.Toolbar");
        if (toolbar == null) {
            toolbar = ab;
        }

        applyStatusBar();
        
        actionBarOriginalBackground = actionBar.getBackground();
        actionBarOriginalElevation = actionBar.getElevation();
        if (toolbar != null) {
            toolbarOriginalBackground = toolbar.getBackground();
            toolbarOriginalElevation = toolbar.getElevation();
        }
        Ui.clearActionBarBackground(actionBar);
        Ui.transparent(toolbar);

        titleView = findTitleView();
        leftView = findLeftView();
        rightView = findRightView();
        if (leftView != null) {
            leftViewOriginalBackground = leftView.getBackground();
            leftViewOriginalElevation = leftView.getElevation();
        }
        Ui.transparent(leftView);

        View rightGroup = toolbar.findViewById(Ui.wechatId(activity, "cor", 0x7f0a183e));
        if (!isActionButtonGroup(rightGroup)) {
            rightGroup = findActionButtonGroup(toolbar);
        }
        if (rightGroup instanceof ViewGroup) {
            ViewGroup rg = (ViewGroup) rightGroup;
            if (rg.getChildCount() > 0) {
                searchView = rg.getChildAt(0);
            }
            if (rg.getChildCount() > 1) {
                plusView = rg.getChildAt(1);
            }
        }
        // Resource ids (and even obfuscated names) are reshuffled between
        // WeChat releases. If the id-based lookup missed, derive the two right
        // buttons from the toolbar's own children: for the home top bar they
        // are the rightmost two image buttons (search, then plus).
        if (searchView == null || plusView == null) {
            java.util.List<View> rightIcons = new java.util.ArrayList<>();
            collectRightToolbarButtons(toolbar, rightIcons);
            if (rightIcons.size() < 2) {
                collectRightToolbarIcons(toolbar, rightIcons);
            }
            java.util.Collections.sort(rightIcons, new java.util.Comparator<View>() {
                @Override
                public int compare(View a, View b) {
                    int[] la = new int[2];
                    int[] lb = new int[2];
                    a.getLocationOnScreen(la);
                    b.getLocationOnScreen(lb);
                    return Integer.compare(la[0], lb[0]);
                }
            });
            if (rightIcons.size() >= 1) {
                plusView = rightIcons.get(rightIcons.size() - 1);
            }
            if (rightIcons.size() >= 2) {
                searchView = rightIcons.get(rightIcons.size() - 2);
            }
        }
        frostedContent = Ui.findByClass(decor, "com.tencent.mm.ui.FrostedContentView");
        Log.i("WeChatGlassFrost", "find frost=" + (frostedContent == null ? "null"
                : frostedContent.getClass().getName()));

        HookConfig.installReceiver(activity);
        HookConfig.setOnChange(new Runnable() {
            @Override
            public void run() {
                for (HomeGlassHook hook : INSTANCES.values()) {
                    try {
                        hook.applyConfig();
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
        renderer = new GlassRenderer(decor);
        renderer.setGlassEnabled(HookConfig.glassEnabled(activity));

        actionBarHeight = actionBar.getHeight() > 0 ? actionBar.getHeight()
                : Ui.dp(activity, 56f) + Ui.statusBarHeight(decor);
        legacyTopInset = actionBar.getTop() + actionBar.getHeight();
        if (legacyTopInset < actionBarHeight) {
            legacyTopInset = Ui.statusBarHeight(decor) + actionBarHeight;
        }
        if (legacyTopInset <= 0) {
            legacyTopInset = Ui.dp(activity, 80f);
        }
        // Remove the old ActionBar visuals but keep its layout height.
        actionBar.setAlpha(0f);
        disableWindowContentOverlay();

        int chipHeight = Ui.dp(activity, 40f);
        overlay = new FrameLayout(activity);
        overlay.setClipChildren(false);
        FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, actionBarHeight);
        overlayParams.gravity = Gravity.TOP;
        // The list scrolls under the floating bar. Without a scrim the rows ran
        // straight through the switcher, the chips and the status bar.
        int surface = com.wechatglass.m3.M3Theme.colors(activity).surface & 0x00FFFFFF;
        overlay.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF000000 | surface, 0xEB000000 | surface, surface}));
        ((ViewGroup) decor).addView(overlay, overlayParams);

        leftChip = new GlassChipView(activity, renderer, chipHeight / 2f, tint, border);
        searchChip = new GlassChipView(activity, renderer, chipHeight / 2f, tint, border);
        plusChip = new GlassChipView(activity, renderer, chipHeight / 2f, tint, border);
        scanChip = new GlassChipView(activity, renderer, chipHeight / 2f, tint, border);

        leftChip.setIcon(copyIcon(leftView, Ui.isNight(activity)), Ui.dp(activity, 22f));
        searchChip.setIcon(copyIcon(searchView, Ui.isNight(activity)), Ui.dp(activity, 22f));
        plusChip.setIcon(copyIcon(plusView, Ui.isNight(activity)), Ui.dp(activity, 22f));
        scanChip.setIcon(scanIcon(Ui.isNight(activity)), Ui.dp(activity, 22f));
        clickThrough(leftChip, leftView);
        clickThrough(searchChip, searchView);
        clickThrough(plusChip, plusView);
        scanChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openScan();
            }
        });
        renderer.setHiddenViews(overlay);


        addChip(overlay, searchChip, chipHeight);
        addChip(overlay, plusChip, chipHeight);
        addChip(overlay, scanChip, chipHeight);
        // Title capsule ("微信 N") for the unified list; hidden unless unified.
        titleChip = new GlassChipView(activity, renderer, chipHeight / 2f, tint, border);
        addChip(overlay, titleChip, chipHeight);
        renderer.addSkipTarget(titleChip);
        renderer.addClient(titleChip);
        renderer.addSkipTarget(searchChip);
        renderer.addSkipTarget(plusChip);
        renderer.addSkipTarget(scanChip);
        renderer.addClient(searchChip);
        renderer.addClient(plusChip);
        renderer.addClient(scanChip);

        actionBar.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                maybeUpdateGeometry();
            }
        });

        if (!homeWallLoop) {
            homeWallLoop = true;
            decor.postDelayed(new Runnable() {
                @Override public void run() {
                    // The 8.0.81 chat can be embedded in LauncherUI, so this
                    // home activity still has focus while chat is open. Do not
                    // fight ChatGlassHook over the wallpaper capture scope;
                    // otherwise the bottom blur flips to the default wallpaper.
                    if (activity != null && activity.hasWindowFocus()
                            && !ChatGlassHook.isChatActive(activity)) {
                        com.wechatglass.liquid.LiquidPanelFactory.enableCaptureWallpaper(false);
                        if (decor instanceof ViewGroup) {
                            ViewGroup g = (ViewGroup) decor;
                            for (int i = 0; i < g.getChildCount(); i++) {
                                com.wechatglass.liquid.LiquidPanelFactory
                                        .forceRecapture(g.getChildAt(i));
                            }
                        }
                        if (homeWallTicks++ % 8 == 0) {
                            
                        }
                    }
                    if (decor != null) decor.postDelayed(this, 120);
                }
            }, 500);
        }
        if (!ChatGlassHook.isChatActive(activity)) {
            com.wechatglass.liquid.LiquidPanelFactory.enableCaptureWallpaper(false);
            android.util.Log.i("WeChatGlass", "CB scope home page OFF");
        }
        enableOverlay();
        final android.app.Activity act = activity;
        final ViewGroup ov = overlay;
        if (ov != null) {
            ov.post(new Runnable() {
                @Override public void run() {
                    View[] chips = {titleChip, searchChip, plusChip, scanChip};
                    View bg = categoryPage != null ? categoryPage : findVisibleList(decor);
                    if (bg == null) {
                        return;
                    }
                    for (View ch : chips) {
                        if (ch == null || ch.getWidth() <= 0 || ch.getHeight() <= 0) continue;
                        try {
                            if (bg instanceof ViewGroup) {
                                com.wechatglass.liquid.LiquidPanelFactory
                                        .setWallpaperEnabled((ViewGroup) bg, false);
                                android.util.Log.i("WeChatGlass", "CB scope home OFF "
                                        + bg.getClass().getSimpleName() + "@" + System.identityHashCode(bg));
                            }
                            View lp = com.wechatglass.liquid.LiquidPanelFactory.create(act,
                                    (ViewGroup) bg,
                                    act.getResources().getDisplayMetrics().density,
                                    Ui.isNight(act));
                            if (lp == null) continue;
                            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                                    ch.getWidth(), ch.getHeight());
                            flp.leftMargin = ch.getLeft();
                            flp.topMargin = ch.getTop();
                            ov.addView(lp, 0, flp);
                            android.util.Log.i("WeChatGlass", "HL liquid pill " + ch.getWidth() + "x" + ch.getHeight());
                        } catch (Throwable t) {
                            android.util.Log.e("WeChatGlass", "HL liquid pill fail", t);
                        }
                    }
                }
            });
        }
        forceContentBehindTop();
        setupList();
        // Resolve WeChat's list before anything that needs it: the custom page
        // anchors to that list, and the switch samples the page it sits on.
        resolveHomeList();
        if (!HookConfig.nativeList(activity)) {
            installCategoryPage();
        }
        installCategoryBar();
        // Self-built M3E pages for 通讯录 / 发现 / 我. They mount into each tab's
        // own page object and read the native list as their data source.
        pages = new M3PageHost(activity, pagerView);
        // The storage objects only work after MMApplication's kernel is up, so
        // the read-only category index is built a moment after the page shows.
        final ClassLoader indexLoader = activity.getClassLoader();
        decor.postDelayed(new Runnable() {
            @Override
            public void run() {
                startIndexLoad(indexLoader, 0);
            }
        }, 2500L);
        if (list != null && list.getParent() instanceof ViewGroup) {
            renderer.setBackdrop((ViewGroup) list.getParent());
        }
        if (list instanceof ViewGroup && overlay != null
                && HookConfig.glassEnabled(activity)) {
            renderer.setLayerMode(true);
            boolean darkTheme = Ui.isNight(activity);
            if (titleView instanceof android.widget.TextView) {
                int tc = ((android.widget.TextView) titleView).getCurrentTextColor();
                darkTheme = (tc & 0xFFFFFF) > 0x999999;
            }
            final int tintColor = darkTheme ? 0x33000000 : 0x33FFFFFF;
            android.util.Log.i("WeChatGlass", "HL theme dark=" + darkTheme + " tint=" + Integer.toHexString(tintColor));
            final View[] blurChips = {titleChip, searchChip, plusChip, scanChip};
            overlay.post(new Runnable() {
                @Override public void run() {
                    boolean any = false;
                    for (View ch : blurChips) {
                        if (ch == null || ch.getWidth() <= 0 || ch.getHeight() <= 0) {
                            continue;
                        }
                        View bv = WeChatBlurBar.create(activity, (ViewGroup) decor,
                                ch.getWidth(), ch.getHeight(), tintColor);
                        if (bv == null) {
                            continue;
                        }
                        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                                ch.getWidth(), ch.getHeight());
                        lp.leftMargin = ch.getLeft();
                        lp.topMargin = ch.getTop();
                        overlay.addView(bv, 0, lp);
                        any = true;
                    }
                    overlay.bringChildToFront(titleChip);
                    overlay.bringChildToFront(searchChip);
                    overlay.bringChildToFront(plusChip);
                    overlay.bringChildToFront(scanChip);
                    android.util.Log.i("WeChatGlass", "HL blur chips any=" + any);
                }
            });
        }

        decor.getViewTreeObserver().addOnGlobalLayoutListener(
                new ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        if (renderer != null) {
                            renderer.requestUpdate();
                        }
                    }
                });

        installed = true;
        attachedAt = android.os.SystemClock.uptimeMillis();
        updateGeometry();
        // restoreLastTab(); // disabled: let WeChat decide where to return
        lastGeometrySignature = geometrySignature();
        handler.postDelayed(tick, 600L);
        if (renderer != null) {
            renderer.requestUpdate();
        }
        applySystemBars();
        Log.i(TAG, "home glass attached");
        return true;
    }

    private void disableWindowContentOverlay() {
        try {
            View overlayLayout = Ui.findByClass(decor,
                    "androidx.appcompat.widget.ActionBarOverlayLayout");
            if (overlayLayout == null) return;
            java.lang.reflect.Field field = overlayLayout.getClass().getDeclaredField("i");
            field.setAccessible(true);
            field.set(overlayLayout, null);
            overlayLayout.setWillNotDraw(true);
            overlayLayout.invalidate();
        } catch (Throwable ignored) {
        }
    }

    /**
     * Hide the 1px divider instead of detaching it. A GONE child contributes
     * nothing to LinearLayout measurement, so the visual result is identical
     * while WeChat keeps a valid view tree.
     */
    private void removeTaskBarLine() {
        try {
            View taskBar = Ui.findByClass(decor,
                    "com.tencent.mm.plugin.taskbar.ui.TaskBarContainer");
            hideOnePixelLine(taskBar);
        } catch (Throwable ignored) {
        }
    }

    private boolean hideOnePixelLine(View view) {
        if (view == null) return false;
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (view.getClass() == View.class && lp != null && lp.height <= 1
                && lp.width == ViewGroup.LayoutParams.MATCH_PARENT) {
            if (view.getVisibility() != View.GONE) {
                view.setVisibility(View.GONE);
            }
            if (lp.height != 0) {
                lp.height = 0;
                view.setLayoutParams(lp);
            }
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hideOnePixelLine(group.getChildAt(i))) return true;
            }
        }
        return false;
    }

    /**
     * Hide TaskBarContainer's fake top bar (cxw.xml) instead of removing it.
     * Its parent is a FrameLayout, which ignores GONE children, so the layout
     * is unchanged while TaskBarContainer.o keeps pointing at a live view.
     */
    /** Current pager page, falling back to the last setTo index. */
    private int currentTab() {
        if (pagerView != null) {
            try {
                Object current = XposedHelpers.callMethod(pagerView, "getCurrentItem");
                if (current instanceof Integer) {
                    return (Integer) current;
                }
            } catch (Throwable ignored) {
            }
        }
        return bottomTab;
    }

    private static int propInt(String key, int def) {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            if (value instanceof String && !((String) value).isEmpty()) {
                return Integer.parseInt((String) value);
            }
        } catch (Throwable ignored) {
        }
        return def;
    }

    /** Probe target by index; painted magenta to identify the layer on screen. */
    private View probeTarget(int probe) {
        switch (probe) {
            case 2:
                return actionBar;
            case 3:
                return decor == null ? null : decor.findViewById(android.R.id.content);
            case 4:
                return decor == null ? null
                        : Ui.findByClassContains(decor, "FirstScreenFrameLayout");
            case 5:
                if (pagerView instanceof ViewGroup) {
                    ViewGroup pager = (ViewGroup) pagerView;
                    int tab = currentTab();
                    if (tab >= 0 && tab < pager.getChildCount()) {
                        return pager.getChildAt(tab);
                    }
                }
                return null;
            case 6:
                return pagerView;
            case 7:
                return decor;
            case 8:
                return decor == null ? null
                        : Ui.findByClassContains(decor, "DrawStatusBarFrameLayout");
            case 9:
                return decor == null ? null
                        : Ui.findByClassContains(decor, "EdgeToEdgeWrapperLayout");
            default:
                return null;
        }
    }

    private static boolean prop(String key) {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            return value instanceof String && "1".equals(value);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * DrawStatusBarFrameLayout paints a 0..h rect with its own colour in
     * dispatchDraw — that is the grey strip on 发现. It is a canvas draw, not a
     * background, so zeroing the colour is the only way to hide it without a
     * draw hook.
     */
    private void clearStatusBarScrim(String source) {
        if (decor == null) {
            return;
        }
        View scrim = Ui.findByClassContains(decor, "DrawStatusBarFrameLayout");
        if (scrim == null) {
            logStatusLayers("scrim-missing " + source);
            return;
        }
        try {
            int color = readIntField(scrim, "i");
            int foreground = readIntField(scrim, "m");
            boolean changed = color != 0 || foreground != 0
                    || scrim.getBackground() != null
                    || scrim.getPaddingTop() != 0 || scrim.getPaddingBottom() != 0;
            if (changed) {
                // Log the native strip's own colour before clearing it. This is
                // what tells us whether WeChat repainted the top after a tab
                // switch or an ActionBar restore.
                logStatusLayers("scrim-before " + source);
            }
            if (color != 0) {
                setField(scrim, "i", 0);
            }
            if (foreground != 0) {
                setField(scrim, "m", 0);
            }
            if (scrim.getBackground() != null) {
                scrim.setBackground(null);
            }
            // The frame pads its content down by the status-bar height; that
            // strip is where the grey band shows once the colour is cleared.
            if (scrim.getPaddingTop() != 0 || scrim.getPaddingBottom() != 0) {
                scrim.setPadding(0, 0, 0, 0);
            }
            if (changed) {
                logStatusLayers("scrim-after " + source);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Debug-only snapshot of everything that can paint the top band: the
     * window colour, WeChat's DrawStatusBarFrameLayout scrim (i/m paint colours
     * and background), the native ActionBar/Toolbar and the TaskBar container.
     * The state part is deduplicated; different call sources still log so the
     * last writer and its timing can be reconstructed from one logcat capture.
     */
    private void logStatusLayers(String source) {
        if (activity == null || decor == null
                || !HookConfig.debugModeEnabled(activity)) {
            return;
        }
        try {
            Window window = activity.getWindow();
            View scrim = Ui.findByClassContains(decor, "DrawStatusBarFrameLayout");
            View taskBar = Ui.findByClassContains(decor, "TaskBarContainer");
            String signature = "statuslayer source=" + source
                    + " tab=" + bottomTab
                    + " nativeList=" + HookConfig.nativeList(activity)
                    + " embedded=" + embeddedChatActive
                    + " window=0x" + Integer.toHexString(window.getStatusBarColor())
                    + " nav=0x" + Integer.toHexString(window.getNavigationBarColor())
                    + " ui=0x" + Integer.toHexString(decor.getSystemUiVisibility())
                    + " scrim=" + describeStatusLayer(scrim, true)
                    + " actionBar=" + describeStatusLayer(actionBar, false)
                    + " toolbar=" + (toolbar == actionBar
                            ? "same" : describeStatusLayer(toolbar, false))
                    + " taskBar=" + describeStatusLayer(taskBar, false);
            if (signature.equals(lastStatusLayerLog)) {
                return;
            }
            lastStatusLayerLog = signature;
            Log.i("WeChatGlassStatusBar", signature);
        } catch (Throwable ignored) {
        }
    }

    private String describeStatusLayer(View view, boolean scrim) {
        if (view == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder();
        out.append(view.getClass().getSimpleName())
                .append('@').append(Integer.toHexString(System.identityHashCode(view)))
                .append(" vis=").append(view.getVisibility())
                .append(" a=").append(view.getAlpha())
                .append(" h=").append(view.getHeight())
                .append(" ty=").append(view.getTranslationY())
                .append(" attached=").append(view.isAttachedToWindow())
                .append(" bg=").append(describeBg(view.getBackground()));
        if (scrim) {
            out.append(" i=0x").append(Integer.toHexString(readIntField(view, "i")))
                    .append(" m=0x").append(Integer.toHexString(readIntField(view, "m")))
                    .append(" padT=").append(view.getPaddingTop())
                    .append(" padB=").append(view.getPaddingBottom());
        }
        return out.toString();
    }

    /** Called from the ActionBarContainer.setVisibility hook when WeChat tries to show it. */
    static void logBarReviveState(View bar) {
        if (bar == null) {
            return;
        }
        android.content.Context context = bar.getContext();
        int guard = 0;
        while (context instanceof android.content.ContextWrapper
                && !(context instanceof Activity) && guard++ < 8) {
            context = ((android.content.ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof Activity)) {
            return;
        }
        HomeGlassHook hook = INSTANCES.get(context);
        if (hook != null) {
            hook.logStatusLayers("bar-revive " + bar.getClass().getSimpleName());
        }
    }

    /** Logs the window status-bar colour when a 600ms tick observes a change. */
    private void checkWindowStatusBarColor() {
        if (activity == null || decor == null
                || !HookConfig.debugModeEnabled(activity)) {
            return;
        }
        try {
            int color = activity.getWindow().getStatusBarColor();
            if (color != lastWindowStatusBarColor) {
                lastWindowStatusBarColor = color;
                logStatusLayers("window-color 0x" + Integer.toHexString(color));
            }
        } catch (Throwable ignored) {
        }
    }

    private int readIntField(Object target, String name) {
        try {
            Object value = getField(target, name);
            if (value instanceof Number) {
                return ((Number) value).intValue();
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /**
     * The TaskBar container is a header of the conversation list. It stays in
     * the pager and gets drawn above 通讯录/发现/我, which looked like the native
     * top bar "reviving". Hide the whole container while those tabs are shown.
     */
    private void suppressTaskBarHeader() {
        if (decor == null) {
            return;
        }
        View taskBar = Ui.findByClassContains(decor, "TaskBarContainer");
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastTaskBarLog > 3000L) {
            lastTaskBarLog = now;
            if (taskBar == null) {
                Log.i("WeChatGlassTaskBar", "not found on tab " + bottomTab);
            } else {
                int[] loc = new int[2];
                taskBar.getLocationOnScreen(loc);
                Log.i("WeChatGlassTaskBar", "tab=" + bottomTab
                        + " cls=" + taskBar.getClass().getName()
                        + " vis=" + taskBar.getVisibility()
                        + " a=" + taskBar.getAlpha()
                        + " y=" + loc[1] + " h=" + taskBar.getHeight()
                        + " parent=" + (taskBar.getParent() == null ? "null"
                        : taskBar.getParent().getClass().getSimpleName()));
            }
        }
        if (taskBar == null) {
            return;
        }
        if (allowNativeBars()) {
            // 通讯录 / 发现 in native mode use WeChat's own TaskBar header.
            restoreTaskBarHeader(taskBar);
            ensureNativeListTopInset();
            return;
        }
        boolean otherTab = currentTab() > 0;
        if (otherTab) {
            if (taskBar.getVisibility() != View.GONE
                    || taskBar.getAlpha() != 0f
                    || taskBar.getTranslationY() != -taskBar.getHeight()) {
                logStatusLayers("taskbar-revive tab=" + bottomTab);
            }
            // WeChat re-shows this header from its own scroll/animation code, so
            // GONE alone is not enough: also fade it out and push it off-screen.
            if (taskBar.getVisibility() != View.GONE) {
                taskBar.setVisibility(View.GONE);
            }
            if (taskBar.getAlpha() != 0f) {
                taskBar.setAlpha(0f);
            }
            if (taskBar.getTranslationY() != -taskBar.getHeight()) {
                taskBar.setTranslationY(-taskBar.getHeight());
            }
            taskBarSuppressed = true;
        } else if (taskBarSuppressed) {
            taskBarSuppressed = false;
            taskBar.setVisibility(View.VISIBLE);
            taskBar.setAlpha(1f);
            taskBar.setTranslationY(0f);
        }
    }

    /** Restore the native TaskBar header that the home hook previously killed. */
    private void restoreTaskBarHeader(View taskBar) {
        if (taskBar == null) {
            return;
        }
        if (taskBar.getVisibility() != View.VISIBLE) {
            taskBar.setVisibility(View.VISIBLE);
        }
        if (taskBar.getAlpha() != 1f) {
            taskBar.setAlpha(1f);
        }
        if (taskBar.getTranslationY() != 0f) {
            taskBar.setTranslationY(0f);
        }
        taskBarSuppressed = false;
        if (taskBarFakeHeight == Integer.MIN_VALUE) {
            return;
        }
        Object fake = getField(taskBar, "o");
        if (!(fake instanceof View)) {
            return;
        }
        View fakeBar = (View) fake;
        if (fakeBar.getVisibility() != taskBarFakeVisibility) {
            fakeBar.setVisibility(taskBarFakeVisibility);
        }
        if (fakeBar.getAlpha() != taskBarFakeAlpha) {
            fakeBar.setAlpha(taskBarFakeAlpha);
        }
        ViewGroup.LayoutParams lp = fakeBar.getLayoutParams();
        if (lp != null && lp.height != taskBarFakeHeight) {
            lp.height = taskBarFakeHeight;
            fakeBar.setLayoutParams(lp);
        }
    }

    /**
     * WeChat's floating TaskBar/ActionBar only draws on top of the native
     * 通讯录 / 发现 pages; it does not push the list down. Restore the missing
     * top inset so the first rows do not sit under the status bar and title.
     */
    private void ensureNativeListTopInset() {
        if (decor == null || actionBar == null) {
            return;
        }
        if (actionBar.getVisibility() != View.VISIBLE || actionBar.getHeight() <= 0) {
            return;
        }
        int tab = resolveTabSignal();
        View list;
        if (tab == 1) {
            list = Ui.findByClassContains(decor, "WxRecyclerView");
        } else if (tab == 2) {
            list = Ui.findByClassContains(decor, "PullDownListView");
        } else {
            return;
        }
        if (list == null || !list.isShown() || list.getWidth() <= 0
                || list.getHeight() <= 0) {
            return;
        }
        int[] al = new int[2];
        int[] ll = new int[2];
        actionBar.getLocationOnScreen(al);
        list.getLocationOnScreen(ll);
        int statusHeight = Ui.statusBarHeight(decor);
        // Some ROMs lay the ActionBar out at y=0 while the status strip is
        // transparent; the native top inset is still status + ActionBar.
        int barBottom = Math.max(al[1] + actionBar.getHeight(),
                statusHeight + actionBar.getHeight());
        // Keep the native list below the floating top bar even if WeChat
        // re-applies its own padding while switching tabs. This must not depend
        // on scroll position: a recycled page may come back scrolled.
        int required = Math.max(0, barBottom - ll[1]);
        if (list.getPaddingTop() < required) {
            list.setPadding(list.getPaddingLeft(), required,
                    list.getPaddingRight(), list.getPaddingBottom());
            android.util.Log.i(TAG, "native inset " + list.getClass().getSimpleName()
                    + " pt=" + required + " barBottom=" + barBottom);
        }
    }

    private void removeTaskBarHeader() {
        try {
            View content = decor.findViewById(android.R.id.content);
            View taskBar = Ui.findByClass(decor,
                    "com.tencent.mm.plugin.taskbar.ui.TaskBarContainer");
            if (taskBar == null && content != null) {
                View list = Ui.findByClassContains(content, "ConversationListView");
                if (list != null) {
                    Object value = getField(list, "i");
                    if (value instanceof View) {
                        taskBar = (View) value;
                    }
                }
            }
            if (taskBar == null) {
                return;
            }
            Object fake = getField(taskBar, "o");
            if (fake instanceof View) {
                View fakeBar = (View) fake;
                if (taskBarFakeHeight == Integer.MIN_VALUE) {
                    taskBarFakeVisibility = fakeBar.getVisibility();
                    taskBarFakeAlpha = fakeBar.getAlpha();
                    ViewGroup.LayoutParams original = fakeBar.getLayoutParams();
                    taskBarFakeHeight = original != null
                            ? original.height : ViewGroup.LayoutParams.WRAP_CONTENT;
                }
                if (fakeBar.getVisibility() != View.GONE) {
                    fakeBar.setVisibility(View.GONE);
                }
                if (fakeBar.getAlpha() != 0f) {
                    fakeBar.setAlpha(0f);
                }
                ViewGroup.LayoutParams lp = fakeBar.getLayoutParams();
                if (lp != null && lp.height != 0) {
                    lp.height = 0;
                    fakeBar.setLayoutParams(lp);
                }
            }
        } catch (Throwable throwable) {
            Log.w("WeChatGlassTaskBar", "hide header failed", throwable);
        }
    }

    private Object getField(Object target, String name) {
        Class<?> cls = target.getClass();
        while (cls != null) {
            try {
                java.lang.reflect.Field field = cls.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private void forceWrapperEtE() {
        EdgeForce.apply(activity);
    }

    private void setField(Object target, String name, Object value) {
        Class<?> cls = target.getClass();
        while (cls != null) {
            try {
                java.lang.reflect.Field field = cls.getDeclaredField(name);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            } catch (Throwable ignored) {
                return;
            }
        }
    }

    private void applyStatusBar() {
        applyStatusBar(true);
    }

    /**
     * @param resetBackgrounds true on install, where the page has to become
     *     full-bleed. On a later onResume this must stay false: WeChat repaints
     *     its own page background when the app comes back, and clearing it
     *     again exposes the window's dark background — which reads as the
     *     contacts page "switching to dark mode".
     */
    private void applyStatusBar(boolean resetBackgrounds) {
        try {
            Window window = activity.getWindow();
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            // Gesture navigation bar: transparent so the page draws underneath.
            window.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                window.setNavigationBarContrastEnforced(false);
            }
            if (resetBackgrounds) {
                decor.setBackgroundColor(Color.TRANSPARENT);
            }
            View overlayLayout = Ui.findByClass(decor,
                    "androidx.appcompat.widget.ActionBarOverlayLayout");
            if (overlayLayout != null) {
                overlayLayout.setBackground(null);
            }
            if (resetBackgrounds) {
                View content = decor.findViewById(android.R.id.content);
                if (content != null) {
                    content.setBackgroundColor(Color.TRANSPARENT);
                }
                if (frostedContent != null) {
                    frostedContent.setBackgroundColor(Color.TRANSPARENT);
                }
                if (list != null) {
                    list.setBackgroundColor(Color.TRANSPARENT);
                }
            }
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    controller.setSystemBarsAppearance(
                            Ui.isNight(activity) ? 0 : mask, mask);
                }
            } else {
                decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "status bar failed", throwable);
        }
    }

    /**
     * Contacts / Discover use the native WeChat chrome. Its status bar is
     * opaque (the same surface as the native ActionBar), unlike the home tab's
     * transparent strip. This is only applied when the strong/weak tab policy
     * confirms a native tab.
     */
    private void applyNativeStatusBar() {
        if (activity == null || decor == null) {
            return;
        }
        try {
            int color = Ui.isNight(activity) ? 0xFF191919 : 0xFFEDEDED;
            android.graphics.drawable.Drawable background =
                    actionBar != null ? actionBar.getBackground() : null;
            if (background instanceof android.graphics.drawable.ColorDrawable) {
                int candidate = ((android.graphics.drawable.ColorDrawable) background)
                        .getColor();
                if (android.graphics.Color.alpha(candidate) == 255) {
                    color = candidate;
                }
            }
            Window window = activity.getWindow();
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
            window.setStatusBarColor(color);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
                    controller.setSystemBarsAppearance(
                            Ui.isNight(activity) ? 0 : mask, mask);
                }
            } else {
                int flags = decor.getSystemUiVisibility();
                if (Ui.isNight(activity)) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
        }
    }

    private View findTitleView() {
        View text = toolbar.findViewById(android.R.id.title);
        if (text == null) {
            text = toolbar.findViewById(android.R.id.text1);
        }
        if (text != null) {
            return text;
        }
        return findText(toolbar, 0);
    }

    private View findText(View root, int depth) {
        if (root == null || depth > 4) {
            return null;
        }
        if (root instanceof TextView) {
            CharSequence text = ((TextView) root).getText();
            if (text != null && text.length() > 0 && root.getVisibility() == View.VISIBLE) {
                return root;
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private View findLeftView() {
        if (!(toolbar instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) toolbar;
        View best = null;
        int width = toolbar.getWidth();
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getWidth() <= 0) {
                continue;
            }
            if (width <= 0 || child.getLeft() < width / 3) {
                if (best == null || child.getLeft() < best.getLeft()) {
                    best = child;
                }
            }
        }
        return best;
    }

    private boolean searchIconSet;
    private boolean plusIconSet;

    /**
     * On 8.0.81 the right-hand buttons' icons are bound after the first layout.
     * Copy them as soon as they appear instead of leaving an empty glass chip.
     */
    private void refreshTopBarIcons() {
        if (activity == null || toolbar == null) {
            return;
        }
        boolean night = Ui.isNight(activity);
        if (!searchIconSet && searchChip != null && searchView != null) {
            Drawable d = copyIcon(searchView, night);
            if (d != null) {
                searchChip.setIcon(d, Ui.dp(activity, 22f));
                clickThrough(searchChip, searchView);
                searchIconSet = true;
            }
        }
        if (!plusIconSet && plusChip != null && plusView != null) {
            Drawable d = copyIcon(plusView, night);
            if (d != null) {
                plusChip.setIcon(d, Ui.dp(activity, 22f));
                clickThrough(plusChip, plusView);
                plusIconSet = true;
            }
        }
    }

    /**
     * Finds the two right-hand toolbar buttons by structure. In WeChat 8.0.81
     * each one is a clickable ViewGroup wrapping an icon (search / more), with
     * no layout size yet at install time, so this must not depend on width or
     * coordinates. The title container is excluded because it holds TextViews.
     */
    private void collectRightToolbarButtons(View view, java.util.List<View> out) {
        if (view == null) {
            return;
        }
        // Do not stop at a GONE ancestor: the module has already hidden the
        // native Toolbar at this point, while its children still hold the
        // search / more icons we need to copy.
        if (view instanceof ViewGroup && view.isClickable()) {
            String backId = "";
            try {
                if (leftView != null && (view == leftView
                        || (leftView.getParent() instanceof View
                        && view == leftView.getParent()))) {
                    backId = "back";
                }
            } catch (Throwable ignored) {
            }
            if (backId.isEmpty() && containsImage(view, 0) && !containsText(view, 0)) {
                out.add(view);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectRightToolbarButtons(group.getChildAt(i), out);
            }
        }
    }

    private static boolean containsImage(View view, int depth) {
        if (view == null || depth > 6) {
            return false;
        }
        if (view instanceof ImageView) {
            return view.getVisibility() != View.GONE;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsImage(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean containsText(View view, int depth) {
        if (view == null || depth > 6) {
            return false;
        }
        if (view instanceof TextView) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsText(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Right-hand toolbar image buttons, sorted left to right. WeChat shuffles
     * resource ids/names between releases, so the top-bar search/plus buttons
     * are located by their position and type instead of a hard-coded id.
     */
    private void collectRightToolbarIcons(View view, java.util.List<View> out) {
        if (view == null || view.getWidth() <= 0 || view.getVisibility() != View.VISIBLE) {
            return;
        }
        String name = view.getClass().getName();
        boolean image = name.contains("WeImageView") || name.contains("ImageView");
        if (image) {
            int[] loc = new int[2];
            int[] tl = new int[2];
            view.getLocationOnScreen(loc);
            if (toolbar != null) {
                toolbar.getLocationOnScreen(tl);
                if (loc[0] + view.getWidth() / 2 > tl[0] + toolbar.getWidth() / 2) {
                    out.add(view);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectRightToolbarIcons(group.getChildAt(i), out);
            }
        }
    }

    /** The toolbar group that holds the search and "+" buttons, found by shape. */
    private View findActionButtonGroup(View root) {
        if (isActionButtonGroup(root)) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findActionButtonGroup(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** At least two direct children, the first two clickable and holding an image. */
    private boolean isActionButtonGroup(View view) {
        if (!(view instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) view;
        if (group.getChildCount() < 2) {
            return false;
        }
        for (int i = 0; i < 2; i++) {
            View child = group.getChildAt(i);
            if (!child.isClickable() || child instanceof ImageView
                    || !(findImage(child) instanceof ImageView)) {
                return false;
            }
        }
        return true;
    }

    private View findRightView() {
        View menu = Ui.findByClass(toolbar, "androidx.appcompat.widget.ActionMenuView");
        if (menu != null && menu.getWidth() > 0) {
            return menu;
        }
        if (!(toolbar instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) toolbar;
        View best = null;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || child.getWidth() <= 0) {
                continue;
            }
            if (best == null || child.getRight() > best.getRight()) {
                best = child;
            }
        }
        return best;
    }

    /**
     * WeChat's home list is ConversationListView (not a plain RecyclerView) and
     * the page is wrapped in a NestedScrollView. Both carry a 180px top padding
     * even when the window itself is already full-bleed.
     */
    private void clearTopPaddings(View view) {
        if (view == null) {
            return;
        }
        String name = view.getClass().getName();
        if (name.contains("ConversationListView")
                || name.contains("NestedScrollView")
                || name.contains("RecyclerView")
                || name.contains("ListView")) {
            if (view.getPaddingTop() != 0) {
                view.setPadding(view.getPaddingLeft(), 0,
                        view.getPaddingRight(), view.getPaddingBottom());
            }
            if (view instanceof ViewGroup) {
                ((ViewGroup) view).setClipToPadding(false);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearTopPaddings(group.getChildAt(i));
            }
        }
    }

    /**
     * Hide legacy ActionBar/Toolbar/ActionMenuView in place. GONE contributes
     * zero height to both FrameLayout and ActionBarOverlayLayout, so the layout
     * is identical to detaching them, but WeChat keeps a valid view tree.
     */
    private void hideLegacyBars(View view) {
        if (view == null) {
            return;
        }
        String name = view.getClass().getName();
        if (name.contains("ActionBarContainer")
                || name.endsWith(".Toolbar")
                || name.contains("ActionMenuView")) {
            // Go through the stateful interceptor so a page-owned bar hidden
            // here can be restored when switching to a native tab.
            interceptNativeBar(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                hideLegacyBars(group.getChildAt(i));
            }
        }
    }

    private void applyListTopInset(View contentRoot) {
        int inset = listTopInset();
        // Locale-independent: the discover page owns a PullDownListView. The
        // old code keyed this off the Chinese title "发现", which never matched
        // on Japanese/English builds.
        View discover = Ui.findByClassContains(contentRoot, "PullDownListView");
        if (discover != null && discover.isShown()) {
            int top = Ui.statusBarHeight(decor) + Ui.dp(activity, 8f);
            if (discover.getPaddingTop() != top) {
                discover.setPadding(discover.getPaddingLeft(), top,
                        discover.getPaddingRight(), discover.getPaddingBottom());
            }
            return;
        }
        if (tabMode != 0) {
            return;
        }
        String[] classes = {"ConversationListView", "ConversationRecyclerView"};
        for (String name : classes) {
            View list = Ui.findByClassContains(contentRoot, name);
            if (list != null && list.getPaddingTop() != inset) {
                list.setPadding(list.getPaddingLeft(), inset,
                        list.getPaddingRight(), list.getPaddingBottom());
                if (list instanceof ViewGroup) {
                    ((ViewGroup) list).setClipToPadding(false);
                }
            }
        }
    }

    private void clearAncestorPaddingForLists(View contentRoot) {
        if (contentRoot == null) {
            return;
        }
        String[] classes = {
                "ConversationListView",
                "PullDownListView",
                "WxRecyclerView",
                "RecyclerView"
        };
        for (String className : classes) {
            View list = Ui.findByClassContains(contentRoot, className);
            if (list == null) {
                continue;
            }
            View current = list;
            while (current != null && current != contentRoot) {
                if (current.getPaddingTop() != 0) {
                    current.setPadding(current.getPaddingLeft(), 0,
                            current.getPaddingRight(), current.getPaddingBottom());
                }
                if (current instanceof ViewGroup) {
                    ((ViewGroup) current).setClipToPadding(false);
                }
                android.view.ViewParent parent = current.getParent();
                current = parent instanceof View ? (View) parent : null;
            }
        }
    }

    private void addChip(ViewGroup parent, GlassChipView chip, int height) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(height, height);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        parent.addView(chip, 0, params);
    }

    private Drawable copyIcon(View root, boolean night) {
        View image = findImage(root);
        if (!(image instanceof ImageView)) {
            return null;
        }
        Drawable drawable = ((ImageView) image).getDrawable();
        if (drawable == null) {
            return null;
        }
        // Copy before recolouring: the drawable is shared with WeChat's own
        // (hidden) button. A colour filter wins over WeChat's icon tinting,
        // which kept the search / + icons black on the dark theme.
        Drawable.ConstantState state = drawable.getConstantState();
        drawable = state != null ? state.newDrawable().mutate() : drawable.mutate();
        drawable.setColorFilter(new android.graphics.PorterDuffColorFilter(
                night ? Color.WHITE : 0xFF1A1A1A, android.graphics.PorterDuff.Mode.SRC_IN));
        return drawable;
    }

    private View findImage(View root) {
        if (root == null) {
            return null;
        }
        if (root instanceof ImageView) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findImage(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void clickThrough(GlassChipView chip, final View target) {
        if (target == null) {
            return;
        }
        chip.setClickable(true);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                target.performClick();
            }
        });
    }

    /** Drawable of the native home top-right plus, copied with the current tint. */
    static Drawable plusIcon(Activity activity) {
        HomeGlassHook hook = INSTANCES.get(activity);
        if (hook == null || hook.plusView == null) {
            return null;
        }
        return hook.copyIcon(hook.plusView, Ui.isNight(activity));
    }

    /**
     * The liquid bottom bar's plus button opens WeChat's 服务 page via the
     * native 我-page list (the same path M3GridPage uses for its 服务 card).
     * The top-right native plus keeps its original popup menu.
     */
    static void performHomePlus(final Activity activity) {
        final HomeGlassHook hook = INSTANCES.get(activity);
        if (hook == null) {
            return;
        }
        int origin = bottomTab;
        if (origin < 0 && hook.pagerView != null) {
            try {
                Object current = XposedHelpers.callMethod(hook.pagerView, "getCurrentItem");
                origin = current instanceof Integer ? (Integer) current : 0;
            } catch (Throwable ignored) {
                origin = 0;
            }
        }
        if (origin < 0) {
            origin = 0;
        }
        final int returnTab = origin;
        if (bottomTab != 3) {
            Object tabView = bottomTabView == null ? null : bottomTabView.get();
            if (tabView != null) {
                try {
                    XposedHelpers.callMethod(tabView, "setTo", 3);
                    if (hook.decor != null) {
                        hook.decor.postDelayed(() -> openMeService(hook, 8, returnTab), 220L);
                    }
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
        openMeService(hook, 8, returnTab);
    }

    private static void openMeService(final HomeGlassHook hook, final int attempts,
                                      final int returnTab) {
        if (hook == null || hook.activity == null) {
            return;
        }
        if (hook.pages != null && hook.pages.openMeService(returnTab)) {
            return;
        }
        if (attempts > 0 && hook.decor != null) {
            hook.decor.postDelayed(() -> openMeService(hook, attempts - 1, returnTab), 120L);
            return;
        }
        // Fallback if the native 我 list is not ready yet.
        try {
            onServiceOpening(returnTab);
            android.content.Intent intent = new android.content.Intent();
            intent.setClassName(hook.activity,
                    "com.tencent.mm.plugin.mall.ui.MallIndexUIv2");
            hook.activity.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    /** Applies a live GUI change (native list / glass / wallpaper). */
    private void applyConfig() {
        boolean nativeList = HookConfig.nativeList(activity) || ConversationIndex.failed();
        boolean unified = HookConfig.unifiedList(activity);
        HomeConversationFilter.setUnified(unified);
        // A colour change replaces the M3 scheme; rebuild the page so every
        // row picks up the new surface/primary tokens immediately.
        if (categoryPage != null && categoryPage.getParent() instanceof ViewGroup) {
            ((ViewGroup) categoryPage.getParent()).removeView(categoryPage);
            categoryPage = null;
            categoryPageFilled = false;
            lastIndexVersion = -1;
        }
        if (!nativeList) {
            installCategoryPage();
        }
        // The glass backdrop differs between native and custom list, so the
        // switch is rebuilt to sample whichever list is on screen.
        if (categoryBar != null && overlay != null) {
            overlay.removeView(categoryBar);
            categoryBar = null;
        }
        installCategoryBar();
        if (categoryPage != null && ConversationIndex.loaded()) {
            categoryPage.show(HomeConversationFilter.mode());
        }
        if (pages != null) {
            pages.show(bottomTab);
        }
        // Visibility alone does not move the unified title capsule; recompute
        // the full top-bar geometry immediately after the setting changes.
        updateGeometry();
        if (renderer != null) {
            renderer.requestUpdate();
        }
        applySystemBars();
        applyBottomTabTheme(null, Math.max(0, bottomTab));
    }

    /** Status/navigation bars follow the same theme as the switcher pill. */
    private void applySystemBars() {
        if (activity == null) {
            return;
        }
        // The home tab paints under a transparent status strip. Applying the
        // coloured bar here (e.g. when an embedded chat detaches) made it
        // opaque and MD-primary after returning to 首页.
        if (bottomTab <= 0) {
            applyStatusBar(false);
            paintStatusStrip();
            logStatusLayers("system");
            return;
        }
        if (!HookConfig.nativeList(activity)) {
            // Self-built MD pages extend behind the status bar. WeChat writes
            // #EDEDED to the window on 通讯录/发现 after the tab switch; clear
            // it here instead of letting it paint over the MD surface.
            applyMdStatusBarTransparent(bottomTab);
            logStatusLayers("system");
            return;
        }
        try {
            com.wechatglass.m3.M3ColorScheme scheme =
                    com.wechatglass.m3.M3Theme.colors(activity);
            int color = scheme.primary;
            android.view.Window window = activity.getWindow();
            window.addFlags(android.view.WindowManager.LayoutParams
                    .FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.clearFlags(android.view.WindowManager.LayoutParams
                    .FLAG_TRANSLUCENT_STATUS);
            window.setStatusBarColor(color);
            window.setNavigationBarColor(color);
            int flags = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                flags |= android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            window.getDecorView().setSystemUiVisibility(scheme.dark ? 0 : flags);
        } catch (Throwable ignored) {
        }
        logStatusLayers("system");
    }

    /**
     * MD self-built pages (通讯录/发现/我) draw their own full-bleed surface.
     * WeChat's HomeUI/MMActivityController writes #EDEDED to the window status
     * bar shortly after those tabs appear; that colour is now visible above the
     * MD page and looks like an opaque strip. Re-assert transparency only for
     * the MD tabs, leaving native-list mode and the home tab untouched.
     */
    private void applyMdStatusBarTransparent(int tab) {
        if (activity == null || tab <= 0 || embeddedChatActive
                || HookConfig.nativeList(activity)) {
            return;
        }
        try {
            Window window = activity.getWindow();
            int before = window.getStatusBarColor();
            if (before == Color.TRANSPARENT) {
                return;
            }
            logStatusLayers("md-statusbar-before 0x"
                    + Integer.toHexString(before));
            applyStatusBar(false);
            logStatusLayers("md-statusbar-after");
        } catch (Throwable ignored) {
        }
    }

    /** Native-language title for the unified list: 微信 / うぇいしん. */
    private String wechatLabel() {
        String base = "微信";
        if (activity != null) {
            android.content.res.Configuration config =
                    activity.getResources().getConfiguration();
            String language = config.getLocales().isEmpty() ? ""
                    : config.getLocales().get(0).getLanguage();
            if ("ja".equals(language)) {
                base = "うぇいしん";
            }
        }
        return base;
    }

    private void updateTabState() {
        if (embeddedChatActive) {
            return;
        }
        refreshPagerReference();
        int tab = resolveTabSignal();
        bottomTab = tab;
        suppressTaskBarHeader();
        if (allowNativeBars()) {
            applyNativeStatusBar();
            ensureNativeListTopInset();
        }
        int mode;
        if (tab >= 0) {
            // 0 = Weixin, 1 = Contacts, 2 = Discover, 3 = Me. Only the Weixin
            // page keeps a floating bar.
            mode = tab == 0 ? 0 : 1;
        } else {
            String text = titleView instanceof TextView
                    ? String.valueOf(((TextView) titleView).getText()) : "";
            String t = text.trim();
            if (t.equals("我") || t.equals("自分")
                    || t.equalsIgnoreCase("Me") || t.equalsIgnoreCase("Mine")) {
                mode = 1;
            } else if (t.contains("通讯录") || t.contains("通訊錄") || t.contains("連絡先")
                    || t.equalsIgnoreCase("Contacts")
                    || t.contains("发现") || t.contains("發現") || t.contains("発見")
                    || t.equalsIgnoreCase("Discover")) {
                mode = 1;
            } else {
                mode = 0;
            }
        }

        tabMode = mode;
        if (pages != null) {
            pages.show(tab);
        }
        // Status bar: transparent on the home tab and on the MD self-built
        // pages. The guard also rewrites WeChat's own repaint calls (HomeUI.z /
        // pa.W0) so the strip cannot snap back to #EDEDED.
        if (tab <= 0) {
            applyStatusBar(false);
            // MainUI keeps a status-bar-height mask at the page top; clearing
            // its fill is what actually makes the bar read as transparent.
            paintStatusStrip();
        }
        applyMdStatusBarTransparent(tab);
        if (actionBar != null) {
            interceptNativeBar(actionBar);
        }
        if (toolbar != null && toolbar != actionBar) {
            interceptNativeBar(toolbar);
        }
        suppressNativeBars(decor);
        if (tab >= 1 && decor != null) {
            decor.post(new Runnable() {
                @Override
                public void run() {
                    suppressNativeBars(decor);
                }
            });
            decor.postDelayed(new Runnable() {
                @Override
                public void run() {
                    suppressNativeBars(decor);
                }
            }, 80L);
        }
        boolean full = mode == 0;
        boolean unified = HookConfig.unifiedList(activity);
        boolean nativeList = HookConfig.nativeList(activity) || ConversationIndex.failed();
        // Native 8.0.81 uses a RecyclerView adapter with its own filtered data
        // source; keep the switcher visible when that adapter is attached.
        boolean groupingAvailable = HomeConversationFilter.active()
                || HomeConversationFilter.nativeActive()
                || (!nativeList && categoryPage != null);
        if (categoryBar != null) {
            categoryBar.setVisibility(
                    full && !unified && groupingAvailable
                            ? View.VISIBLE : View.GONE);
        }
        if (categoryPage != null) {
            boolean showPage = full && !nativeList;
            categoryPage.setVisibility(showPage ? View.VISIBLE : View.GONE);
            if (showPage) {
                categoryPage.bringToFront();
            }
        }
        if (homeListView != null) {
            // Keep WeChat's list laid out and visible: hiding it made the
            // ViewPager recycle pages and glitch. Alpha 0 keeps that layout
            // alive while letting our page (which sits above it) show through.
            homeListView.setVisibility(View.VISIBLE);
            homeListView.setAlpha(full && !nativeList ? 0f : 1f);
        }
        if (homeListAnchor != null) {
            homeListAnchor.setVisibility(View.VISIBLE);
            homeListAnchor.setAlpha(full && !nativeList ? 0f : 1f);
        }
        setChipVisible(leftChip, false);
        setChipVisible(searchChip, full);
        setChipVisible(plusChip, full);
        setChipVisible(scanChip, full);
        setChipVisible(titleChip, full && unified);
        if (full && unified && titleChip != null) {
            titleChip.setLabel(wechatLabel(),
                    Ui.isNight(activity) ? 0xFFF2F2F2 : 0xFF1A1A1A,
                    Ui.dp(activity, 17f));
        }
        if (overlay != null) {
            overlay.setVisibility(full && !miniProgramShown ? View.VISIBLE : View.GONE);
        }
        if (bottomProgressiveBlur != null) {
            bottomProgressiveBlur.setVisibility(
                    full && !miniProgramShown ? View.VISIBLE : View.GONE);
        }
        if (!full) {
            setFrostEnabled(false, 0);
        }
        if (list != null) {
            list.setPadding(list.getPaddingLeft(), listTopInset(),
                    list.getPaddingRight(), listBaseBottom);
        }
        logStatusLayers("tab " + tab);
    }

    /**
     * WeChat's own frosted layer is kept disabled: the bars are solid now, so
     * enabling it would reintroduce the blur we are removing.
     */
    private void configureNativeFrost(int actionBarBottomOnScreen) {
        setFrostEnabled(false, 0);
    }

    private void setFrostEnabled(boolean enabled, int topHeight) {
        if (frostedContent == null) {
            return;
        }
        try {
            // Only toggle WeChat's frosted layer; no blur radius/area config.
            frostedContent.getClass().getMethod("setFrostedEnabled", boolean.class)
                    .invoke(frostedContent, enabled);
            frostedContent.invalidate();
        } catch (Throwable throwable) {
            Log.w("WeChatGlassFrost", "frost toggle failed", throwable);
        }
    }

    private String localizeTitle(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        try {
            java.util.Locale locale = activity.getResources()
                    .getConfiguration().getLocales().get(0);
            if ("ja".equals(locale.getLanguage())
                    && ("Weixin".equalsIgnoreCase(text) || "WeChat".equalsIgnoreCase(text))) {
                return "ウィーシン";
            }
        } catch (Throwable ignored) {
        }
        return text;
    }

    private void setChipVisible(View chip, boolean visible) {
        if (chip != null) {
            chip.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void enableOverlay() {
        if (overlaySet || actionBar == null) {
            return;
        }
        ViewParent parent = actionBar.getParent();
        while (parent instanceof View) {
            if (parent.getClass().getName().contains("ActionBarOverlayLayout")) {
                try {
                    Method method = parent.getClass().getMethod("setOverlayMode", boolean.class);
                    method.invoke(parent, true);
                    View overlay = (View) parent;
                    overlay.requestLayout();
                    overlay.requestApplyInsets();
                    overlaySet = true;
                } catch (Throwable ignored) {
                }
                break;
            }
            parent = parent.getParent();
        }
        View content = decor.findViewById(android.R.id.content);
        if (content != null) {
            content.setPadding(content.getPaddingLeft(), 0,
                    content.getPaddingRight(), content.getPaddingBottom());
        }
    }

    /** EtE content, while the list keeps a top height limit via padding. */
    private void forceContentBehindTop() {
        View content = decor.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) content;
        if (group.getChildCount() == 0) {
            return;
        }
        View root = group.getChildAt(0);
        if (root.getClass().getName().contains("ActionBarOverlayLayout")) {
            return;
        }
        int top = root.getTop();
        if (top > 0 && group.getHeight() > 0) {
            ViewGroup.LayoutParams params = root.getLayoutParams();
            if (params != null && params.height != group.getHeight()) {
                params.height = group.getHeight();
                root.setLayoutParams(params);
            }
            if (root.getTranslationY() != -top) {
                root.setTranslationY(-top);
            }
        } else if (top == 0 && root.getTranslationY() != 0f) {
            root.setTranslationY(0f);
        }
    }

    private int listTopInset() {
        if (tabMode == 1) {
            return Ui.statusBarHeight(decor) + actionBarHeight;
        }
        if (tabMode != 0) {
            return 0;
        }
        // In native 8.0.81 design the RecyclerView already starts below the
        // native header; adding status+8dp here made the whole conversation
        // list drop by one top-bar height when the floating switcher appeared.
        if (HookConfig.nativeList(activity) && homeListAnchor != null) {
            return 0;
        }
        if (legacyTopInset > 0) {
            return Ui.statusBarHeight(decor) + Ui.dp(activity, 8f);
        }
        int status = Ui.statusBarHeight(decor);
        int bar = actionBar == null ? 0 : actionBar.getHeight();
        if (bar <= 0) {
            bar = actionBarHeight;
        }
        return status + bar;
    }

    private void resolveHomeList() {
        if (homeListView != null || homeListAnchor != null || decor == null) {
            return;
        }
        View found = findVisibleList(decor);
        if (found instanceof android.widget.ListView) {
            homeListView = (android.widget.ListView) found;
            HomeConversationFilter.attach(homeListView);
        } else if (found instanceof ViewGroup) {
            homeListAnchor = (ViewGroup) found;
        }
    }

    private static ViewGroup findVisibleList(View root) {
        java.util.ArrayList<View> found = new java.util.ArrayList<>();
        collectLists(root, found);
        ViewGroup best = null;
        int bestX = Integer.MAX_VALUE;
        int[] loc = new int[2];
        for (int i = 0; i < found.size(); i++) {
            View view = found.get(i);
            // Do not require isShown(): when the custom page is mounted the
            // native list is INVISIBLE, but it is still the view that paints
            // the screen underneath and the one the glass must sample.
            if (!(view instanceof ViewGroup) || view.getWidth() <= 0
                    || view.getHeight() <= 0) {
                continue;
            }
            view.getLocationOnScreen(loc);
            if (Math.abs(loc[0]) < bestX) {
                bestX = Math.abs(loc[0]);
                best = (ViewGroup) view;
            }
        }
        return best;
    }

    private static void collectLists(View view, java.util.List<View> out) {
        if (view == null) {
            return;
        }
        String name = view.getClass().getName();
        if (name.contains("ConversationListView")
                || name.contains("ConversationRecyclerView")
                || name.contains("WxRecyclerView")) {
            out.add(view);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectLists(group.getChildAt(i), out);
            }
        }
    }

    private void setupList() {
        View content = decor.findViewById(android.R.id.content);
        if (content == null) {
            content = decor;
        }
        list = Ui.findByClassContains(content, "RecyclerView");
        if (list == null) {
            return;
        }
        // Force a true full-bleed list: WeChat's fragments often set a top
        // padding equal to the ActionBar height.
        listBaseTop = 0;
        listBaseBottom = list.getPaddingBottom();
        if (list instanceof ViewGroup) {
            ((ViewGroup) list).setClipToPadding(false);
        }
        if (list != null) {
            int[] ll = new int[2];
            list.getLocationOnScreen(ll);
            android.util.Log.i("WeChatGlass", "HL geom listTop=" + ll[1]
                    + " listH=" + list.getHeight()
                    + " padTop=" + list.getPaddingTop()
                    + " clipPad=" + ((ViewGroup) list).getClipToPadding()
                    + " overlayTop=" + (overlay == null ? -1 : overlay.getTop()));
        }
        list.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX,
                                       int oldScrollY) {
                if (renderer != null) {
                    renderer.requestUpdate();
                }
                if (glassLayer != null) {
                    glassLayer.invalidate();
                    if (++scrollLogCount % 30 == 0) {
                        android.util.Log.i("WeChatGlass", "HL scroll invalidate n=" + scrollLogCount);
                    }
                }
            }
        });
    }

    /**
     * Adds the 好友 / 群聊 / 微信 switch at the left end of the top bar. It is
     * created after setupList() so the liquid-glass capsule can sample the
     * conversation list that actually sits behind it.
     */
    private void installCategoryBar() {
        if (overlay == null || activity == null) {
            return;
        }
        if (categoryBar != null && categoryBar.getParent() == overlay) {
            return;
        }
        // The native list is hidden behind our page, so sampling it yields a
        // blank surface. When the custom page exists, the glass must sample it.
        View nativeList = findVisibleList(decor);
        if (!(nativeList instanceof android.widget.ListView) && homeListView != null) {
            nativeList = homeListView;
        }
        if (nativeList instanceof android.widget.ListView) {
            homeListView = (android.widget.ListView) nativeList;
            HomeConversationFilter.attach(homeListView);
        } else if (nativeList instanceof ViewGroup) {
            homeListAnchor = (ViewGroup) nativeList;
        }
        resolveHomeList();
        if (categoryPage == null && !HookConfig.nativeList(activity)) {
            // The conversation list can arrive after tryInstall on 8.0.81's
            // RecyclerView path; retry the page here instead of leaving the
            // home page native forever.
            installCategoryPage();
        }
        if (nativeList == null) {
            nativeList = homeListView != null ? homeListView : homeListAnchor;
        }
        boolean nativeMode = HookConfig.nativeList(activity);
        // Sample the container that actually paints the list (the list's
        // parent); sampling a bare ListView sometimes yields an empty capture,
        // which looked like the switch had lost its glass.
        ViewGroup backdrop = null;
        if (nativeMode) {
            if (nativeList != null && nativeList.getParent() instanceof ViewGroup) {
                backdrop = (ViewGroup) nativeList.getParent();
            } else if (nativeList instanceof ViewGroup) {
                backdrop = (ViewGroup) nativeList;
            }
        } else {
            backdrop = categoryPage;
        }
        android.util.Log.i("WeChatGlass", "HL bar backdrop="
                + (backdrop == null ? "null" : backdrop.getClass().getSimpleName()));
        if (backdrop == null) {
            // The list is not laid out yet; retry instead of building a bar
            // without glass (that is what made the switch look glass-less).
            if (barAttempts++ < 15) {
                overlay.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        installCategoryBar();
                    }
                }, 150L);
            }
            return;
        }
        categoryBar = new HomeCategoryBar(activity, backdrop, Ui.isNight(activity),
                categoryLabels(), HomeConversationFilter.mode());
        categoryBar.setOnSelect(new HomeCategoryBar.OnSelect() {
            @Override
            public void onSelect(int mode) {
                HomeConversationFilter.setMode(mode);
            }
        });
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Ui.dp(activity, HomeCategoryBar.HEIGHT_DP));
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.leftMargin = Ui.dp(activity, 16f);
        // Same top as the search / plus chips so the capsule is exactly level
        // with them even before the first layout pass.
        params.topMargin = Math.max(Ui.dp(activity, 4f),
                Ui.statusBarHeight(decor) + Ui.dp(activity, 4f));
        overlay.addView(categoryBar, params);
        android.util.Log.i("WeChatGlass", "HL category bar installed");
        HomeConversationFilter.refresh();
    }

    private boolean categoryPageFilled;
    private int lastIndexVersion = -1;
    private long lastIndexRefresh;
    private long lastWalletScan;
    private int tickCount;
    private static java.lang.ref.WeakReference<Object> bottomTabView;

    /**
     * Places our own conversation list on top of WeChat's list, at the same
     * bounds. WeChat's list is only made invisible, never detached, so its
     * adapter, scroll state and pull-down panel stay intact.
     */
    private void installCategoryPage() {
        View anchor = homeListView != null ? homeListView : homeListAnchor;
        if (anchor == null || !(anchor.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup parent = (ViewGroup) anchor.getParent();
        int index = parent.indexOfChild(anchor);
        int status = Math.max(Ui.statusBarHeight(decor), Ui.statusBarHeight(activity));
        // Blank strip at the top of the custom list, sized for the floating
        // top bar (status bar + 40dp bar + 8dp breathing room).
        int top = status + Ui.dp(activity, 52f);
        int bottom = Ui.dp(activity, 92f);
        categoryPage = new HomeCategoryPage(activity, Ui.isNight(activity), top, bottom,
                new HomeCategoryPage.OpenChat() {
                    @Override
                    public void open(String username) {
                        openChat(username);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        triggerNativePullDown();
                    }
                },
                new HomeCategoryPage.OpenAction() {
                    @Override
                    public void open(String action) {
                        openEntry(action);
                    }
                },
                new HomeCategoryPage.LongPress() {
                    @Override
                    public boolean open(String username, View row) {
                        return openNativeConversationMenu(username, row);
                    }
                });
        parent.addView(categoryPage, index + 1,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));
        if (homeListView != null) {
            homeListView.setVisibility(View.INVISIBLE);
        }
        anchor.setVisibility(View.INVISIBLE);
        android.util.Log.i("WeChatGlass", "HL category page installed top=" + top
                + " status=" + status + " bottom=" + bottom);
    }

    private void clickNativeNoteRow() {
        if (nativeNoteRow == null) {
            return;
        }
        Log.i(TAG, "HL note click row=" + nativeNoteRow.getClass().getName()
                + " clickable=" + nativeNoteRow.isClickable());
        boolean handled = nativeNoteRow.callOnClick();
        if (!handled) {
            nativeNoteRow.performClick();
        }
    }

    private void retryOpenNote(final int attempts) {
        if (nativeNoteRow != null) {
            clickNativeNoteRow();
            return;
        }
        if (attempts <= 0 || decor == null) {
            Log.i(TAG, "HL note row not resolved after native pull-down");
            return;
        }
        decor.postDelayed(new Runnable() {
            @Override
            public void run() {
                lastNativeRowScan = 0L;
                scanNativeRows();
                retryOpenNote(attempts - 1);
            }
        }, 160L);
    }

    /** Opens the WeChat page behind one of the top entry rows. */
    private void openEntry(String action) {
        if ("note".equals(action)) {
            if (nativeNoteRow != null) {
                clickNativeNoteRow();
                return;
            }
            // 8.0.81's TaskBar rows are created lazily only while its panel is
            // open. Pull it down, then click the native pinned-note row.
            lastNativeRowScan = 0L;
            scanNativeRows();
            if (nativeNoteRow != null) {
                clickNativeNoteRow();
                return;
            }
            triggerNativePullDown();
            retryOpenNote(8);
            return;
        }
        String className;
        if ("weapp".equals(action)) {
            className = "com.tencent.mm.plugin.appbrand.ui.AppBrandLauncherUI";
        } else {
            className = "com.tencent.mm.plugin.webwx.ui.WebWXLogoutUI";
        }
        try {
            android.content.Intent intent = new android.content.Intent();
            intent.setClassName(activity, className);
            if ("weapp".equals(action)) {
                // Same scene the app itself uses when opening the launcher.
                intent.putExtra("extra_enter_scene", 11);
            }
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable throwable) {
            Log.e(TAG, "open entry failed: " + action, throwable);
        }
    }

    private View nativeDeviceRow;
    private View nativeNoteRow;
    private String nativeDeviceText;
    private String nativeNoteText;
    private int nativeRowTries;
    private long lastNativeRowScan;

    /**
     * Reuses WeChat's own header rows: {@code xq4.q} is the logged-in-device
     * line, and the pinned-note line is the other xq4 row that carries a text.
     * We only read their text and forward clicks, so behaviour stays native.
     */
    private void scanNativeRows() {
        if (decor == null) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastNativeRowScan < 1000L) {
            return;
        }
        lastNativeRowScan = now;
        nativeRowTries++;
        if (nativeRowTries == 1) {
            logXq4Rows(decor);
        }
        View taskBar = Ui.findByClassContains(decor, "TaskBarContainer");
        View device = findXq4(decor, "xq4.q");
        if (device == null && taskBar != null) {
            device = findXq4(taskBar, "xq4.q");
        }        if (device != null) {
            nativeDeviceRow = device;
            String text = firstText(device);
            if (text != null && text.length() > 0) {
                nativeDeviceText = text;
            }
        }
        View note = findXq4Note(decor);
        if (note == null && taskBar != null) {
            note = findXq4Note(taskBar);
        }
        if (note == null && taskBar != null) {
            note = findClickableByDesc(taskBar, "メモ", "ノート", "笔记");
        }
        if (note == null && taskBar != null) {
            note = findClickableByText(taskBar, "笔记");
        }
        if (note == null) {
            note = findClickableByDesc(decor, "メモ", "ノート", "笔记");
        }
        if (note == null) {
            note = findClickableByText(decor, "置顶笔记");
        }
        if (note != null) {
            nativeNoteRow = note;
            String text = firstText(note);
            if (text != null && text.length() > 0 && !"置顶笔记".equals(text)) {
                nativeNoteText = text;
            }
            // The note row exposes "メモ,<first line>" as its content
            // description; prefer that so the row shows the actual note.
            CharSequence desc = note.getContentDescription();
            if (desc != null) {
                String d = desc.toString();
                int comma = d.indexOf(',');
                if (comma >= 0 && comma + 1 < d.length()) {
                    nativeNoteText = d.substring(comma + 1).trim();
                } else if (d.length() > 2 && !d.contains("ピン留め")) {
                    nativeNoteText = d;
                }
            }
        }
        android.util.Log.i("WeChatGlass", "HL native rows device=" + nativeDeviceText
                + " note=" + nativeNoteText);
        if (categoryPage != null) {
            categoryPage.setHeaderTexts(nativeDeviceText, nativeNoteText);
        }
    }

    /** LauncherUI can replace its pager during a native tab rebuild. */
    private void refreshPagerReference() {
        if (decor == null) {
            return;
        }
        if (pagerView != null && pagerView.isAttachedToWindow()) {
            return;
        }
        View current = findViewPager(decor);
        if (current == null || current == pagerView) {
            return;
        }
        View old = pagerView;
        pagerView = current;
        if (pages != null) {
            pages.setPager(current);
        }
        if (HookConfig.debugModeEnabled(activity)) {
            android.util.Log.i(TAG, "MD pager rebind old="
                    + Integer.toHexString(System.identityHashCode(old))
                    + " new=" + Integer.toHexString(System.identityHashCode(current)));
        }
    }

    private static View findViewPager(View root) {
        if (root == null) {
            return null;
        }
        if (root.getClass().getName().contains("ViewPager")) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findViewPager(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void logXq4Rows(View root) {
        if (root == null) {
            return;
        }
        String name = root.getClass().getName();
        if (name.startsWith("xq4.")) {
            android.util.Log.i("WeChatGlass", "HL xq4 " + name + " => " + firstText(root));
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                logXq4Rows(group.getChildAt(i));
            }
        }
    }

    private View findXq4(View root, String exact) {
        if (root == null) {
            return null;
        }
        if (exact.equals(root.getClass().getName())) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findXq4(group.getChildAt(i), exact);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private View findXq4Note(View root) {
        if (root == null) {
            return null;
        }
        String name = root.getClass().getName();
        if (name.startsWith("xq4.") && !"xq4.q".equals(name)
                && !"xq4.n0".equals(name) && !"xq4.m".equals(name)) {
            String text = firstText(root);
            if (text != null && text.length() > 2
                    && !text.contains("最近") && !text.contains("常用")) {
                return root;
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findXq4Note(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Finds the clickable row whose content description names a note. */
    private View findClickableByDesc(View root, String... needles) {
        if (root == null || root == categoryPage) {
            return null;
        }
        CharSequence desc = root.getContentDescription();
        if (desc != null) {
            String d = desc.toString();
            for (String needle : needles) {
                if (d.contains(needle)) {
                    View cur = root;
                    for (int i = 0; i < 5 && cur != null; i++) {
                        if (cur.isClickable()) {
                            return cur;
                        }
                        cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
                    }
                    return root;
                }
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findClickableByDesc(group.getChildAt(i), needles);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Finds the clickable row around a label, skipping our own overlay page. */
    private View findClickableByText(View root, String needle) {
        if (root == null || root == categoryPage) {
            return null;
        }
        if (root instanceof android.widget.TextView) {
            CharSequence text = ((android.widget.TextView) root).getText();
            if (text != null && text.toString().contains(needle)) {
                View cur = root;
                for (int i = 0; i < 5 && cur != null; i++) {
                    if (cur.isClickable()) {
                        return cur;
                    }
                    cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
                }
                return root;
            }
        }
        CharSequence desc = root.getContentDescription();
        if (desc != null && desc.toString().contains(needle)) {
            View cur = root;
            for (int i = 0; i < 5 && cur != null; i++) {
                if (cur.isClickable()) {
                    return cur;
                }
                cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
            }
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findClickableByText(group.getChildAt(i), needle);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private String firstText(View root) {
        if (root == null) {
            return null;
        }
        if (root instanceof android.widget.TextView) {
            CharSequence text = ((android.widget.TextView) root).getText();
            if (text != null && text.length() > 0) {
                return text.toString();
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                String text = firstText(group.getChildAt(i));
                if (text != null && text.length() > 0) {
                    return text;
                }
            }
        }
        return null;
    }

    /**
     * Long-press on our own row forwards to WeChat's conversation menu. The
     * dispatcher handles both the old ListView and the 8.0.81 RecyclerView.
     */
    private boolean openNativeConversationMenu(String username, View row) {
        return NativeConversationMenu.open(homeListView, homeListAnchor,
                username, row);
    }
    private void openChat(String username) {        try {
            android.content.Intent intent = new android.content.Intent();
            intent.setClassName(activity, "com.tencent.mm.ui.chatting.ChattingUI");
            intent.putExtra("Chat_User", username);
            activity.startActivity(intent);
        } catch (Throwable throwable) {
            Log.e(TAG, "open chat failed: " + username, throwable);
        }
    }

    /**
     * Feeds a synthetic pull-down to WeChat's own conversation list so its
     * TaskBar (mini-program panel with the logged-in-device and pinned-note
     * rows) slides in by itself. The native list is invisible behind our page
     * but its touch pipeline still runs.
     */
    private long lastPullDownAt;

    private void triggerNativePullDown() {
        View list = homeListView != null ? homeListView : homeListAnchor;
        if (list == null || decor == null) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastPullDownAt < 1200L) {
            return;
        }
        lastPullDownAt = now;
        final View target = list.getParent() instanceof View
                ? (View) list.getParent() : list;
        // Post instead of dispatching inside our own touch callback: WeChat's
        // pull-down runs a layout/animation pass, and doing that re-entrantly
        // froze the UI for a moment.
        decor.post(new Runnable() {
            @Override
            public void run() {
                try {
                    float x = target.getWidth() / 2f;
                    float y0 = Ui.dp(activity, 90f);
                    float y1 = y0 + Ui.dp(activity, 460f);
                    long start = android.os.SystemClock.uptimeMillis();
                    android.view.MotionEvent down = android.view.MotionEvent.obtain(
                            start, start, android.view.MotionEvent.ACTION_DOWN, x, y0, 0);
                    android.view.MotionEvent move = android.view.MotionEvent.obtain(
                            start, start + 80, android.view.MotionEvent.ACTION_MOVE, x, y1, 0);
                    android.view.MotionEvent up = android.view.MotionEvent.obtain(
                            start, start + 160, android.view.MotionEvent.ACTION_UP, x, y1, 0);
                    target.dispatchTouchEvent(down);
                    target.dispatchTouchEvent(move);
                    target.dispatchTouchEvent(up);
                    down.recycle();
                    move.recycle();
                    up.recycle();
                    android.util.Log.i("WeChatGlass", "HL pull-down injected");
                } catch (Throwable throwable) {
                    Log.e(TAG, "pull-down injection failed", throwable);
                }
            }
        });
    }

    private int headerTextTries;

    /**
     * Reads the live rows of WeChat's own TaskBar header: the device-login
     * status line and the pinned-note line, so our page can show their real
     * text instead of a static label.
     */
    private void refreshHeaderTexts() {
        if (categoryPage == null || homeListView == null || headerTextTries > 8) {
            return;
        }
        headerTextTries++;
        try {
            Object adapter = homeListView.getAdapter();
            if (!(adapter instanceof android.widget.HeaderViewListAdapter)) {
                return;
            }
            View header = ((android.widget.HeaderViewListAdapter) adapter)
                    .getView(0, null, homeListView);
            if (header == null) {
                return;
            }
            java.util.List<String> texts = new java.util.ArrayList<>();
            collectTexts(header, texts, 0);
            if (texts.isEmpty()) {
                return;
            }
            String device = null;
            for (String text : texts) {
                if (text.contains("ログイン") || text.contains("登录") || text.contains("iPad")
                        || text.contains("Web")) {
                    device = text;
                    break;
                }
            }
            String note = null;
            if (device != null) {
                int index = texts.indexOf(device);
                if (index >= 0 && index + 1 < texts.size()) {
                    note = texts.get(index + 1);
                }
            }
            android.util.Log.i("WeChatGlass", "HL header device=" + device
                    + " note=" + note + " texts=" + texts);
            categoryPage.setHeaderTexts(device, note);
        } catch (Throwable throwable) {
            Log.w(TAG, "header texts failed", throwable);
        }
    }

    private void collectTexts(View view, java.util.List<String> out, int depth) {
        if (view == null || depth > 12) {
            return;
        }
        if (view instanceof android.widget.TextView) {
            CharSequence text = ((android.widget.TextView) view).getText();
            if (text != null && text.length() > 0) {
                out.add(text.toString());
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectTexts(group.getChildAt(i), out, depth + 1);
            }
        }
    }

    private String[] categoryLabels() {
        String language = "en";
        try {
            language = activity.getResources().getConfiguration().getLocales().get(0)
                    .getLanguage();
        } catch (Throwable ignored) {
        }
        if ("ja".equals(language)) {
            return new String[]{"友だち", "グループ", "ウィーシン"};
        }
        if ("zh".equals(language)) {
            return new String[]{"好友", "群聊", "微信"};
        }
        return new String[]{"Friends", "Groups", "Weixin"};
    }

    private boolean isNonHomeSurface() {
        if (decor == null) {
            return true;
        }
        String[] markers = {"AppBrandDesktopView", "AppBrandDesktopContainerView"};
        for (String marker : markers) {
            View view = Ui.findByClassContains(decor, marker);
            if (view != null && view.getVisibility() == View.VISIBLE
                    && view.getWidth() > 0 && view.getHeight() > 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * WeChat's home list can be pulled down into the mini-program / TaskBar
     * panel; that panel is the list's first header. While it is on screen the
     * floating top bar must stay out of the way, otherwise it draws over the
     * panel and the two fight over the same rows.
     */
    private boolean isMiniProgramSurface() {
        if (decor == null) {
            return false;
        }
        if (taskBarContainer == null || !taskBarContainer.isAttachedToWindow()) {
            taskBarContainer = Ui.findByClassContains(decor, "TaskBarContainer");
        }
        if (taskBarContainer != null && taskBarContainer.isShown()) {
            int[] loc = new int[2];
            taskBarContainer.getLocationOnScreen(loc);
            int screenHeight = decor.getHeight();
            // While the conversation list is showing, WeChat parks this whole
            // panel above the window (measured top ≈ -2141 on a 2400px screen);
            // it slides to exactly 0 when the mini-program page is fully open.
            // Require a full-height, fully-entered panel; a partially pulled
            // header (or merely scrolling to the top of the chat list) must not
            // hide the bar.
            return screenHeight > 0
                    && loc[1] >= -2
                    && taskBarContainer.getHeight() > screenHeight * 0.9f;
        }
        return false;
    }

    private int taskBarTop() {
        if (taskBarContainer == null || !taskBarContainer.isShown()) {
            return Integer.MIN_VALUE;
        }
        int[] loc = new int[2];
        taskBarContainer.getLocationOnScreen(loc);
        return loc[1];
    }

    /**
     * Only 首页 / 通讯录 / 发现 keep our floating bar. Anything else (服务号,
     * 朋友圈, WebView, sub-activities sharing LauncherUI) stays native.
     */
    private boolean isSupportedPage(String text) {
        if (text == null) {
            return false;
        }
        String t = text.trim();
        if (t.isEmpty()) {
            return false;
        }
        return "Weixin".equalsIgnoreCase(t)
                || "WeChat".equalsIgnoreCase(t)
                || "微信".equals(t)
                || t.contains("通讯录") || t.contains("通訊錄") || t.contains("連絡先")
                || "Contacts".equalsIgnoreCase(t)
                || t.contains("发现") || t.contains("發現") || t.contains("発見")
                || "Discover".equalsIgnoreCase(t);
    }

    private void switchToNativePage() {
        nativeBarAllowed = true;
        if (overlay != null && overlay.getVisibility() != View.GONE) {
            overlay.setVisibility(View.GONE);
        }
        if (actionBar != null) {
            if (actionBar.getAlpha() != 1f) {
                actionBar.setAlpha(1f);
            }
            if (actionBar.getVisibility() != View.VISIBLE) {
                actionBar.setVisibility(View.VISIBLE);
            }
        }
        if (toolbar != null) {
            if (toolbar.getAlpha() != 1f) {
                toolbar.setAlpha(1f);
            }
            if (toolbar.getVisibility() != View.VISIBLE) {
                toolbar.setVisibility(View.VISIBLE);
            }
        }
    }

    private static final String[] EXCLUDED_SURFACES = {
            "brandservice", "serviceaccount", "sns", "webview", "appbrand"
    };

    /**
     * Second-level pages (服务号 / 朋友圈 / 小程序 / WebView) are detected
     * structurally: if any visible view carries one of these class names, the
     * floating bar must not run.
     */
    private boolean hasVisibleExcludedSurface(View root) {
        if (root == null) {
            return false;
        }
        if (root.isShown() && root.getWidth() > 0) {
            String name = root.getClass().getName().toLowerCase(java.util.Locale.ROOT);
            for (String part : EXCLUDED_SURFACES) {
                if (name.contains(part)) {
                    return true;
                }
            }
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasVisibleExcludedSurface(group.getChildAt(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    private long lastTopDump;
    private boolean taskBarSuppressed;
    private long lastTaskBarLog;

    /** Diagnostic: what is actually visible in the top strip on tabs 1..3. */
    private void logVisibleTop() {
        if (bottomTab <= 0 || decor == null) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastTopDump < 3000L) {
            return;
        }
        lastTopDump = now;
        StringBuilder sb = new StringBuilder("top tab=" + bottomTab);
        sb.append(" actionBar=").append(actionBar == null ? "null"
                : actionBar.getVisibility() + " a=" + actionBar.getAlpha()
                + " ty=" + Math.round(actionBar.getTranslationY()) + " h=" + actionBar.getHeight());
        collectTop(decor, 0, sb, 0);
        Log.i(TAG, sb.toString());
    }

    private int collectTop(View view, int depth, StringBuilder sb, int printed) {
        if (view == null || depth > 16 || printed >= 20) {
            return printed;
        }
        if (view.getVisibility() == View.VISIBLE) {
            int[] loc = new int[2];
            view.getLocationOnScreen(loc);
            if (loc[1] < 280 && view.getHeight() > 6) {
                sb.append(' ').append(depth).append(':')
                        .append(view.getClass().getSimpleName())
                        .append('#').append(Integer.toHexString(view.getId()))
                        .append('@').append(loc[1])
                        .append(' ').append(view.getWidth()).append('x')
                        .append(view.getHeight())
                        .append(" a=").append(view.getAlpha())
                        .append(" bg=").append(describeBg(view.getBackground()));
                printed++;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount() && printed < 20; i++) {
                printed = collectTop(group.getChildAt(i), depth + 1, sb, printed);
            }
        }
        return printed;
    }

    private static String describeBg(android.graphics.drawable.Drawable d) {
        if (d == null) {
            return "-";
        }
        try {
            if (d instanceof android.graphics.drawable.ColorDrawable) {
                return "#" + Integer.toHexString(
                        ((android.graphics.drawable.ColorDrawable) d).getColor());
            }
            if (d instanceof android.graphics.drawable.GradientDrawable) {
                return "#" + Integer.toHexString(
                        ((android.graphics.drawable.GradientDrawable) d).getColor()
                                .getDefaultColor());
            }
        } catch (Throwable ignored) {
        }
        return d.getClass().getSimpleName();
    }

    private void updateGeometry() {
        if (!installed && renderer == null) {
            return;
        }
        // State isolation: 通讯录 / 发现 in native mode are WeChat's own pages.
        // Home-only padding, title and list mutations must not leak into them.
        if (allowNativeBars()) {
            if (actionBar != null) {
                interceptNativeBar(actionBar);
            }
            if (toolbar != null && toolbar != actionBar) {
                interceptNativeBar(toolbar);
            }
            return;
        }
        suppressTaskBarHeader();
        forceContentBehindTop();
        View contentRoot = decor.findViewById(android.R.id.content);
        clearTopPaddings(contentRoot);
        clearAncestorPaddingForLists(contentRoot);
        View freshTitle = findTitleView();
        if (freshTitle != null) {
            titleView = freshTitle;
        }
        applyListTopInset(contentRoot);
        hideLegacyBars(decor);
        removeTaskBarLine();
        removeTaskBarHeader();
        forceWrapperEtE();
        updateTabState();
        if (tabMode == 2 || actionBar == null) {
            return;
        }
        int width = actionBar.getWidth();
        if (width <= 0) {
            width = decor.getWidth();
        }
        int height = actionBar.getHeight();
        if (height > 0) {
            actionBarHeight = height;
        } else {
            height = actionBarHeight;
        }
        int chipHeight = Ui.dp(activity, 40f);
        int[] abLoc = new int[2];
        int[] childLoc = new int[2];
        actionBar.getLocationOnScreen(abLoc);
        configureNativeFrost(abLoc[1] + height);
        // Status insets are intentionally consumed globally, so query the
        // physical status bar height and keep the islands below it.
        int status = Math.max(Ui.statusBarHeight(decor), Ui.dp(activity, 24f));
        // The overlay now lives at the decor top (translation 0), so the
        // islands only have to clear the status bar. The old formula subtracted
        // the ActionBar's screen y — that view is GONE and WeChat can lay it
        // out at the bottom, which dragged the whole bar off-screen.
        int minTop = Math.max(Ui.dp(activity, 4f), status + Ui.dp(activity, 4f));
        int heightTop = Math.max(0, height - chipHeight - Ui.dp(activity, 2f));
        // Never let a short stale ActionBar height pull the home chips above
        // the status bar. 通讯录/发现 can leave the native ActionBar at a
        // smaller height than the home bar expects.
        int top = heightTop >= minTop ? Math.min(minTop, heightTop) : minTop;

        // Some ROMs (Flyme) start the window below the status bar, so an overlay
        // added at decor 0 would sit a whole status-bar height too low once the
        // chips add their own status offset. Align the overlay to screen 0.
        if (overlay != null && decor != null) {
            int[] decorLoc = new int[2];
            decor.getLocationOnScreen(decorLoc);
            float want = -decorLoc[1];
            if (overlay.getTranslationY() != want) {
                overlay.setTranslationY(want);
            }
        }

        if (overlay != null) {
            int overlayHeight = Math.max(height,
                    top + chipHeight + Ui.dp(activity, 4f));
            int minBlurHeight = status + Ui.dp(activity, 76f);
            int blurHeight = Math.max(overlayHeight + Ui.dp(activity, 24f), minBlurHeight);
            ViewGroup.LayoutParams op = overlay.getLayoutParams();
            if (op != null && op.height != blurHeight) {
                op.height = blurHeight;
                overlay.setLayoutParams(op);
            }
            ensureHomeProgressiveBlur(blurHeight);
            if (overlay.getTranslationY() != 0f) {
                overlay.setTranslationY(0f);
            }
            // HomeUI can add its FrostedContentView after our overlay, which
            // would cover the chips. Keep the overlay as the topmost decor
            // child — but only reorder when it actually is not on top, so a
            // geometry pass does not force a re-layout every time.
            ViewParent parent = overlay.getParent();
            if (parent instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) parent;
                if (group.getChildAt(group.getChildCount() - 1) != overlay) {
                    overlay.bringToFront();
                }
            }
        }

        if (actionBar != null) {
            actionBar.setAlpha(0f);
            if (tabMode != 2) {
                actionBar.setVisibility(View.GONE);
            }
        }
        if (toolbar != null && tabMode != 2) {
            toolbar.setVisibility(View.GONE);
        }

        // Right-hand side: plus, search, then the title. With the category
        // switch on the left, the title gets whatever room is left.
        int plusX = width - chipHeight - Ui.dp(activity, 8f);
        int searchX = plusX - chipHeight - Ui.dp(activity, 8f);
        // Scan sits at the left end of the right-hand group: scan | search | plus.
        int scanX = searchX - chipHeight - Ui.dp(activity, 8f);

        boolean withSwitch = categoryBar != null && tabMode == 0
                && categoryBar.getVisibility() == View.VISIBLE;
        int titleX;
        int titleW;
        if (withSwitch) {
            categoryBar.setNight(Ui.isNight(activity));
            categoryBar.measure(
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                    View.MeasureSpec.makeMeasureSpec(chipHeight, View.MeasureSpec.EXACTLY));
            int switchW = categoryBar.getMeasuredWidth();
            if (switchW <= 0) {
                switchW = Ui.dp(activity, 160f);
            }
            int switchX = Ui.dp(activity, 20f);
            int available = searchX - switchX - Ui.dp(activity, 8f);
            switchW = Math.min(switchW, Math.max(Ui.dp(activity, 160f), available));
            FrameLayout.LayoutParams cp =
                    (FrameLayout.LayoutParams) categoryBar.getLayoutParams();
            if (cp == null) {
                cp = new FrameLayout.LayoutParams(switchW, chipHeight);
                cp.gravity = Gravity.TOP | Gravity.LEFT;
            }
            boolean changed = cp.width != switchW || cp.height != chipHeight
                    || cp.leftMargin != switchX
                    || cp.topMargin != top;
            cp.width = switchW;
            cp.height = chipHeight;
            cp.leftMargin = switchX;
            cp.topMargin = top;
            if (changed) {
                categoryBar.setLayoutParams(cp);
            }
            titleX = switchX + switchW + Ui.dp(activity, 8f);
            titleW = Math.min(searchX - Ui.dp(activity, 6f) - titleX,
                    Ui.dp(activity, 140f));
            if (titleW < Ui.dp(activity, 52f)) {
                titleW = Ui.dp(activity, 52f);
            }
        } else {
            if (titleView != null && titleView.getWidth() > 0) {
                titleView.getLocationOnScreen(childLoc);
                int rawX = childLoc[0] - abLoc[0];
                int rawW = titleView.getWidth();
                titleW = Math.max(Ui.dp(activity, 110f), rawW + Ui.dp(activity, 30f));
                titleX = rawX + rawW / 2 - titleW / 2;
            } else {
                titleW = Ui.dp(activity, 150f);
                titleX = (width - titleW) / 2;
            }
            titleX = clamp(titleX, Ui.dp(activity, 8f),
                    width - titleW - Ui.dp(activity, 4f));
            int maxTitle = searchX - Ui.dp(activity, 4f) - titleX;
            if (titleW > maxTitle) {
                titleW = Math.max(Ui.dp(activity, 80f), maxTitle);
            }
        }

        if (HookConfig.unifiedList(activity)) {
            String label = wechatLabel();
            if (titleChip != null) {
                titleChip.setLabel(label,
                        Ui.isNight(activity) ? 0xFFF2F2F2 : 0xFF1A1A1A,
                        Ui.dp(activity, 17f));
            }
            titleX = Ui.dp(activity, 8f);
            titleW = Math.min(Ui.dp(activity, 120f),
                    searchX - Ui.dp(activity, 6f) - titleX);
            if (titleW < Ui.dp(activity, 72f)) {
                titleW = Ui.dp(activity, 72f);
            }
        }
        applyChip(titleChip, titleX, top, titleW, chipHeight, Ui.dp(activity, 20f));
        applyChip(searchChip, searchX, top, chipHeight, chipHeight, chipHeight / 2f);
        applyChip(plusChip, plusX, top, chipHeight, chipHeight, chipHeight / 2f);
        applyChip(scanChip, scanX, top, chipHeight, chipHeight, chipHeight / 2f);
        if (DEBUG_HIDE_OVERLAY && overlay != null) {
            overlay.setVisibility(View.GONE);
        }
    }

    /** Scan glyph drawn in code: no resources needed inside WeChat's process. */
    private android.graphics.drawable.Drawable scanIcon(boolean night) {
        int size = Ui.dp(activity, 22f);
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(android.graphics.Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, size / 11f));
        paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        paint.setColor(night ? 0xFFF2F2F2 : 0xFF1A1A1A);
        float inset = size * 0.16f;
        float len = size * 0.24f;
        float left = inset;
        float top = inset;
        float right = size - inset;
        float bottom = size - inset;
        canvas.drawLine(left, top, left + len, top, paint);
        canvas.drawLine(left, top, left, top + len, paint);
        canvas.drawLine(right - len, top, right, top, paint);
        canvas.drawLine(right, top, right, top + len, paint);
        canvas.drawLine(left, bottom - len, left, bottom, paint);
        canvas.drawLine(left, bottom, left + len, bottom, paint);
        canvas.drawLine(right, bottom - len, right, bottom, paint);
        canvas.drawLine(right - len, bottom, right, bottom, paint);
        canvas.drawLine(left + len * 0.4f, size / 2f, right - len * 0.4f, size / 2f, paint);
        return new android.graphics.drawable.BitmapDrawable(activity.getResources(), bitmap);
    }

    /** Opens WeChat's scanner page through its own activity. */
    private void openScan() {
        try {
            android.content.Intent intent = new android.content.Intent();
            intent.setClassName(activity, "com.tencent.mm.plugin.scanner.ui.BaseScanUI");
            intent.putExtra("key_scan_scene", 0);
            activity.startActivity(intent);
        } catch (Throwable throwable) {
            Log.w(TAG, "open scan failed", throwable);
            try {
                if (plusView != null) {
                    plusView.callOnClick();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void ensureHomeProgressiveBlur(int height) {
        if (overlay == null || activity == null) {
            return;
        }
        if (progressiveBlur != null && progressiveBlur.getParent() == overlay) {
            ViewGroup.LayoutParams lp = progressiveBlur.getLayoutParams();
            if (lp != null && lp.height != height) {
                lp.height = height;
                progressiveBlur.setLayoutParams(lp);
            }
            return;
        }
        View bg = categoryPage != null ? categoryPage : findVisibleList(decor);
        if (!(bg instanceof ViewGroup) || bg == decor || bg == overlay) {
            return;
        }
        View blur = com.wechatglass.liquid.LiquidPanelFactory.createProgressiveBlur(
                activity, (ViewGroup) bg, Ui.isNight(activity), 16f);
        if (blur == null) {
            return;
        }
        progressiveBlur = blur;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, height);
        lp.gravity = Gravity.TOP;
        overlay.addView(blur, 0, lp);
        ensureHomeBottomProgressiveBlur((ViewGroup) bg);
    }

    private void ensureHomeBottomProgressiveBlur(ViewGroup bg) {
        if (bottomProgressiveBlur != null || activity == null
                || bg == null || decor == null) {
            return;
        }
        // Wait until LiquidGlassHostLayout is mounted so we always insert
        // strictly below it in the same parent container.
        View liquidHost = Ui.findByClassContains(decor, "LiquidGlassHostLayout");
        if (liquidHost == null || !(liquidHost.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup host = (ViewGroup) liquidHost.getParent();
        int insertIdx = host.indexOfChild(liquidHost);
        View blur = com.wechatglass.liquid.LiquidPanelFactory.createProgressiveBlur(
                activity, bg, Ui.isNight(activity), 16f, true);
        if (blur == null) {
            return;
        }
        bottomProgressiveBlur = blur;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 116f));
        lp.gravity = Gravity.BOTTOM;
        host.addView(blur, Math.max(0, insertIdx), lp);
    }

    private void applyChip(GlassChipView chip, int x, int y, int width, int height, float radius) {
        if (chip == null) {
            return;
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) chip.getLayoutParams();
        if (params == null) {
            params = new FrameLayout.LayoutParams(width, height);
            params.gravity = Gravity.TOP | Gravity.LEFT;
        }
        boolean changed = params.width != width || params.height != height
                || params.leftMargin != x || params.topMargin != y;
        params.width = width;
        params.height = height;
        params.leftMargin = x;
        params.topMargin = y;
        if (changed) {
            chip.setLayoutParams(params);
        }
        chip.setGlass(radius, tint, border);
        syncChipLiquid(chip, x, y, width, height);
    }

    private void syncChipLiquid(View chip, int x, int y, int width, int height) {
        if (overlay == null || activity == null) {
            return;
        }
        View liquid = null;
        for (int i = 0; i < overlay.getChildCount(); i++) {
            View child = overlay.getChildAt(i);
            if (child.getTag() == chip) {
                liquid = child;
                break;
            }
        }
        boolean visible = chip.getVisibility() == View.VISIBLE && width > 0 && height > 0;
        if (liquid == null) {
            if (!visible) {
                return;
            }
            View bg = categoryPage != null ? categoryPage : findVisibleList(decor);
            if (!(bg instanceof ViewGroup)) {
                return;
            }
            liquid = com.wechatglass.liquid.LiquidPanelFactory.create(
                    activity, (ViewGroup) bg,
                    activity.getResources().getDisplayMetrics().density,
                    Ui.isNight(activity));
            if (liquid == null) {
                return;
            }
            liquid.setTag(chip);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(width, height);
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.leftMargin = x;
            lp.topMargin = y;
            overlay.addView(liquid, Math.max(0, overlay.indexOfChild(chip)), lp);
            return;
        }
        liquid.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            return;
        }
        ViewGroup.LayoutParams raw = liquid.getLayoutParams();
        if (raw instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) raw;
            if (lp.width != width || lp.height != height
                    || lp.leftMargin != x || lp.topMargin != y) {
                lp.width = width;
                lp.height = height;
                lp.leftMargin = x;
                lp.topMargin = y;
                liquid.setLayoutParams(lp);
            }
        }
    }

    private void destroy() {
        installed = false;
        handler.removeCallbacksAndMessages(null);
        if (pages != null) {
            pages.destroy();
            pages = null;
        }
        if (renderer != null) {
            renderer.destroy();
            renderer = null;
        }
        if (overlay != null && overlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) overlay.getParent()).removeView(overlay);
        }
        overlay = null;
        categoryBar = null;
        homeListView = null;
        HomeConversationFilter.detach();
        if (actionBar != null) {
            actionBar.setVisibility(View.VISIBLE);
            actionBar.setAlpha(1f);
        }
        if (toolbar != null && toolbar != actionBar) {
            toolbar.setVisibility(View.VISIBLE);
            toolbar.setAlpha(1f);
        }
        if (list != null) {
            list.setPadding(list.getPaddingLeft(), listTopInset(),
                    list.getPaddingRight(), listBaseBottom);
        }
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(value, max));
    }
}

