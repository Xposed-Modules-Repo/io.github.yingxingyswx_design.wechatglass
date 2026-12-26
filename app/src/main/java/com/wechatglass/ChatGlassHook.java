package com.wechatglass;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Per-ChattingUI controller.
 *
 * The chat is restructured into a real edge-to-edge screen:
 *   - ActionBar is moved out of the vertical layout and overlaid on the chat
 *     content frame.
 *   - ChatFooter is kept in ChattingScrollLayout but its top margin is made
 *     negative by its own height, so the message list gets the full height and
 *     the footer draws on top of it.
 *   - The RecyclerView gets top/bottom padding so messages do not hide behind
 *     either floating bar.
 *
 * Only view backgrounds, padding, margins and drawing are touched. No message,
 * network, account or payment classes are referenced.
 */
final class ChatGlassHook {

    private static final String TAG = "WeChatGlass";

    /** Input capsule: 30dp minimum + 8dp of vertical breathing room. */
    private static final float INPUT_MIN_HEIGHT_DP = 30f;
    private static final float INPUT_VERTICAL_PAD_DP = 8f;

    // Resource ids from WeChat 8.0.79. Used as hints; every lookup is validated
    // by view class before use.
    private static final int ID_ACTION_BAR_CONTAINER = 0x7f0a00d3;
    private static final int ID_ACTION_BAR_ROOT = 0x7f0a00d8;
    private static final int ID_BACK = 0x7f0a0157;
    private static final int ID_BACK_BTN = 0x7f0a0158;
    private static final int ID_TITLE = 0x7f0a6b98;
    private static final int ID_MENU = 0x7f0a184a;
    private static final int ID_MENU_INNER = 0x7f0a1849;
    private static final int ID_FOOTER = 0x7f0a4d21;
    private static final int ID_FOOTER_BOTTOM = 0x7f0a0f7e;
    private static final int ID_FOOTER_PANEL = 0x7f0a0f08;

    private static final Map<Activity, ChatGlassHook> INSTANCES = new WeakHashMap<>();
    /** Original footer bottom padding, tracked across hook re-attachments. */
    private static final Map<View, FooterPadding> FOOTER_PADDING = new WeakHashMap<>();

    private static final class FooterPadding {
        int base;
        int applied;
    }

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int tint;
    private final int border;
    private final int chipTint;
    private final int chipBorder;

    private GlassRenderer renderer;
    private View decor;
    private View actionBar;
    private View toolbar;
    private View backView;
    private View titleView;
    private View menuView;
    private View footer;
    private View footerPanel;
    private View footerBottom;

    private View chatRoot;
    private View statusScrim;
    private int normalPanelBaseHeight = -1;
    private int normalPanelParentBaseHeight = -1;
    private boolean normalPanelShrunk;
    private ViewGroup contentFrame;
    private View scrollLayout;
    private boolean footerGlassSet;
    private boolean tickErrorLogged;
    private View list;

    private int listBaseLeft;
    private int listBaseTop;
    private int listBaseRight;
    private int listBaseBottom;
    private boolean listBaseSaved;
    private int appliedTopPad = -1;
    private int appliedBottomPad = -1;
    private boolean inputFocusWasFocused;
    private boolean lastImeVisible;
    private float listCounterShift;
    private String lastInputHeightLog;

    private GlassChipView backChip;
    private GlassChipView titleChip;
    private GlassChipView menuChip;
    private View topProgressiveBlur;
    private View bottomProgressiveBlur;

    private boolean attached;
    private boolean destroyed;
    private boolean supportActionBar;
    private int attempts;
    private int lastFooterHeight = -1;
    private int footerOriginalBottomMargin = Integer.MIN_VALUE;
    private int footerOriginalTopMargin = Integer.MIN_VALUE;
    private boolean panelLayoutNeutralized;
    private boolean topChainLogged;
    private boolean topBarPreDrawInstalled;
    private boolean panelContentGrown;
    private boolean drawerChromeHidden;
    private boolean lastPanelOpenState;
    /** Blur layer behind the floating top bar; hidden with the chips. */
    private View topGlassLayer;
    private int lastVisibleFooterHeight = -1;
    private int lastNavInset = -1;
    private int lastDecorHeight = -1;
    private boolean scrollHeightDirty;
    private boolean supportActionBarOverlaySet;

    // Original host of the reparented ActionBar, so destroy() can put it back.
    private ViewGroup actionBarOriginalParent;
    private int actionBarOriginalIndex = -1;
    private ViewGroup.LayoutParams actionBarOriginalParams;

    private ViewTreeObserver.OnGlobalLayoutListener globalLayoutListener;
    private ViewTreeObserver.OnScrollChangedListener scrollListener;
    private ViewTreeObserver.OnGlobalLayoutListener installRetryListener;
    private boolean geometryPosted;
    private long lastGeometrySignature = Long.MIN_VALUE;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!attached) {
                return;
            }
            // Low-frequency safety fallback only. Normal updates are driven by
            // layout/scroll events below.
            try {
                applyEdgeLayout();
                postGeometryEvent();
            } catch (Throwable throwable) {
                // Keep the upkeep alive: one bad traversal used to end this
                // runnable for the rest of the chat session, because the
                // postDelayed below never ran. The panels then stopped being
                // styled and read as "glass works once, then stops".
                if (!tickErrorLogged) {
                    tickErrorLogged = true;
                    Log.e(TAG, "tick failed", throwable);
                }
            }
            handler.postDelayed(this, 3000L);
        }
    };

    private void maybeUpdateGeometry() {
        long signature = geometrySignature();
        if (signature == lastGeometrySignature) {
            return;
        }
        lastGeometrySignature = signature;
        applyEdgeLayout();
        updateTopGeometry();
    }

    private long geometrySignature() {
        int decorWidth = decor == null ? 0 : decor.getWidth();
        int decorHeight = decor == null ? 0 : decor.getHeight();
        int barWidth = actionBar == null ? 0 : actionBar.getWidth();
        int barHeight = actionBar == null ? 0 : actionBar.getHeight();
        int barTop = actionBar == null ? 0 : actionBar.getTop();
        int footerHeight = footer == null ? 0 : footer.getHeight();
        int listPadding = list == null ? 0 : list.getPaddingTop();
        long signature = decorWidth;
        signature = signature * 31 + decorHeight;
        signature = signature * 31 + barWidth;
        signature = signature * 31 + barHeight;
        signature = signature * 31 + barTop;
        signature = signature * 31 + footerHeight;
        signature = signature * 31 + listPadding;
        return signature;
    }

    private ChatGlassHook(Activity activity) {
        this.activity = activity;
        boolean night = Ui.isNight(activity);
        // Solid WeChat white / dark grey. Opaque on purpose: the blur path is
        // gone, so every surface is a flat fill instead of a translucent tint.
        this.tint = night ? 0xFF2C2C2C : 0xFFFFFFFF;
        this.border = night ? 0x1AFFFFFF : 0x1A000000;
        this.chipTint = this.tint;
        this.chipBorder = this.border;
    }

    static void attach(Activity activity) {
        if (activity == null) {
            return;
        }
        ChatGlassHook existing = INSTANCES.get(activity);
        if (existing != null) {
            existing.destroy();
        }
        ChatGlassHook hook = new ChatGlassHook(activity);
        INSTANCES.put(activity, hook);
        hook.install();
    }

    static void detach(Activity activity) {
        ChatGlassHook hook = INSTANCES.remove(activity);
        if (hook != null) {
            hook.destroy();
        }
    }

    /**
     * True while a chat hook is active on this activity. In 8.0.81 the chat can
     * be embedded in LauncherUI, so the home hook still sees the same focused
     * activity; it must not reset the chat wallpaper capture scope.
     */
    static boolean isChatActive(Activity activity) {
        ChatGlassHook hook = INSTANCES.get(activity);
        return hook != null && hook.attached && !hook.destroyed;
    }

    static void reapplyStatusBar(Activity activity) {
        ChatGlassHook hook = INSTANCES.get(activity);
        if (hook != null) {
            hook.applyStatusBar();
        }
    }

    /** Whether a chat hook has completed installation on this Activity. */
    static boolean isAttached(Activity activity) {
        if (activity == null) {
            return false;
        }
        ChatGlassHook hook = INSTANCES.get(activity);
        return hook != null && hook.attached;
    }

    private void install() {
        decor = activity.getWindow() == null ? null : activity.getWindow().getDecorView();
        if (decor == null) {
            return;
        }
        decor.post(new Runnable() {
            @Override
            public void run() {
                if (destroyed) {
                    return;
                }
                if (tryInstall()) {
                    return;
                }
                if (installRetryListener != null || decor == null
                        || !decor.getViewTreeObserver().isAlive()) {
                    return;
                }
                decor.getViewTreeObserver().addOnGlobalLayoutListener(
                        installRetryListener = new ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override
                            public void onGlobalLayout() {
                                if (destroyed) {
                                    removeInstallRetry();
                                    return;
                                }
                                if (tryInstall()) {
                                    removeInstallRetry();
                                    return;
                                }
                                attempts++;
                                if (attempts >= 20) {
                                    Log.w(TAG, "chat glass: views not found, give up");
                                    removeInstallRetry();
                                }
                            }
                        });
            }
        });
    }

    private void removeInstallRetry() {
        if (installRetryListener != null && decor != null) {
            try {
                decor.getViewTreeObserver().removeOnGlobalLayoutListener(
                        installRetryListener);
            } catch (Throwable ignored) {
            }
        }
        installRetryListener = null;
    }

    /**
     * Re-assert edge-to-edge on the chat page. Some OEM ROMs (Flyme in
     * particular) keep the status bar opaque and leave a status-bar-height top
     * padding on the page root, which pushes the whole chat down.
     */
    private void applyEdgeToEdge() {
        if (activity == null || decor == null) {
            return;
        }
        try {
            android.view.Window window = activity.getWindow();
            if (window != null) {
                window.setStatusBarColor(android.graphics.Color.TRANSPARENT);
                // The chat is a real edge-to-edge screen: the wallpaper and the
                // floating input bar have to reach under the gesture bar,
                // otherwise the bottom nav strip shows the DecorView's opaque
                // #ededed fill. The footer is lifted by the nav inset in
                // applyEdgeLayout() so the input capsule stays above the pill.
                window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    window.setNavigationBarContrastEnforced(false);
                }
                if (android.os.Build.VERSION.SDK_INT >= 30) {
                    window.setDecorFitsSystemWindows(false);
                }
            }
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!Ui.isNight(activity)) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
            decor.setSystemUiVisibility(flags);

            View content = activity.findViewById(android.R.id.content);
            if (content instanceof ViewGroup) {
                // Keep WeChat's own status-bar inset on the page root: clearing it
                // pushed the message list under the status bar icons.
                View root = ((ViewGroup) content).getChildCount() > 0
                        ? ((ViewGroup) content).getChildAt(0) : null;
                if (root != null) {
                    root.requestApplyInsets();
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "edge-to-edge failed", t);
        }
    }

    /**
     * Keep the chat ActionBar exactly one status-bar height below the top of
     * the window, whatever the ROM/AppCompat already did.
     *
     * <p>Two layouts exist in the wild:
     * <ul>
     *   <li>AppCompat already offsets the bar through a top margin / layout
     *       position (MIUI, Flyme): the required translation is 0.</li>
     *   <li>The bar is laid out at the very top because the window is
     *       edge-to-edge (AOSP 16+ with setDecorFitsSystemWindows(false)): the
     *       required translation is the full status-bar height.</li>
     * </ul>
     * Forcing either a fixed 0 or a fixed status-bar height breaks one of the
     * two. Deriving the translation from the bar's real parent/layout position
     * works for both.
     */
    private void syncTopBarOffset() {
        if (actionBar == null || decor == null) {
            return;
        }
        int status = Ui.statusBarHeight(decor);
        if (!actionBar.isAttachedToWindow()) {
            return;
        }
        // Screen top includes the current translation; subtracting it gives the
        // pure layout position, so this calculation is stable even if the
        // window/AppCompat also moves the bar. (Computing from a rect that may
        // or may not include translation created a per-frame feedback loop.)
        int[] loc = new int[2];
        actionBar.getLocationOnScreen(loc);
        int layoutTop = loc[1] - Math.round(actionBar.getTranslationY());
        float desired = Math.max(0f, status - layoutTop);
        if (Math.abs(actionBar.getTranslationY() - desired) > 0.5f) {
            actionBar.setTranslationY(desired);
        }
    }

    /**
     * Pre-draw pass: ROMs/AppCompat re-apply their own translation after our
     * tick, so re-sync immediately before every frame. Unlike the old version
     * this does not blindly clear the translation (which buried the bar under
     * the status bar on AOSP).
     */
    private void installTopBarPreDraw() {
        if (topBarPreDrawInstalled || decor == null) {
            return;
        }
        topBarPreDrawInstalled = true;
        decor.getViewTreeObserver().addOnPreDrawListener(
                new android.view.ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        syncTopBarOffset();
                        return true;
                    }
                });
    }

    /**
     * With the page drawing under the navigation bar the input row would sit
     * beneath the gesture pill (Flyme reports a 63px nav inset, WeChat's footer
     * only pads ~21px). Lift the footer by the real navigation-bar inset.
     */
    private void applyNavInsetPadding() {
        if (footer == null || decor == null) {
            return;
        }
        int navBottom = 0;
        android.view.WindowInsets insets = decor.getRootWindowInsets();
        if (insets != null && android.os.Build.VERSION.SDK_INT >= 30) {
            navBottom = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
        }
        if (navBottom <= 0) {
            return;
        }
        if (footer.getPaddingBottom() != navBottom) {
            footer.setPadding(footer.getPaddingLeft(), footer.getPaddingTop(),
                    footer.getPaddingRight(), navBottom);
        }
    }

    private int wid(String name, int fallback) {
        return Ui.wechatId(activity, name, fallback);
    }

    private boolean verboseLogs() {
        return activity != null && HookConfig.debugVerboseEnabled(activity);
    }

    private boolean tryInstall() {
        if (attached) {
            return true;
        }
        if (decor == null || !decor.isAttachedToWindow()) {
            Log.i(TAG, "chat tryInstall decor attached=" + (decor != null && decor.isAttachedToWindow()));
            return false;
        }
        applyEdgeToEdge();

        View f = decor.findViewById(wid("k52", ID_FOOTER));
        if (f == null || !f.getClass().getName().contains("ChatFooter")) {
            f = Ui.findByClassContains(decor, "ChatFooter");
        }
        View scroll = Ui.findByClass(decor,
                "com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout");
        if (scroll == null) {
            scroll = Ui.findByClassContains(decor, "ChattingScrollLayout");
        }
        if (f == null || scroll == null) {
            Log.i(TAG, "chat tryInstall footer=" + f + " scroll=" + scroll);
            return false;
        }

        ViewParent contentParent = scroll.getParent();
        if (!(contentParent instanceof ViewGroup)) {
            Log.i(TAG, "chat tryInstall contentParent=" + contentParent);
            return false;
        }
        ViewGroup content = (ViewGroup) contentParent;
        ViewParent rootParent = content.getParent();
        if (!(rootParent instanceof ViewGroup)) {
            Log.i(TAG, "chat tryInstall rootParent=" + rootParent);
            return false;
        }

        chatRoot = (View) rootParent;
        clearChatBackgrounds();
        scrollLayout = scroll;
        contentFrame = content;
        footer = f;
        applyStatusBar();

        // Only the chat's own ActionBar may be moved. The Activity's AppCompat
        // ActionBar lives inside ActionBarOverlayLayout and must stay where it
        // is, otherwise ActionBarOverlayLayout.onMeasure() throws
        // ClassCastException (FrameLayout.LayoutParams -> its own params).
        View ab = chatRoot.findViewById(wid("ei", ID_ACTION_BAR_CONTAINER));
        if (ab == null || !ab.getClass().getName().contains("ActionBarContainer")) {
            ab = Ui.findByClassContains(chatRoot, "ActionBarContainer");
        }
        if (ab == null) {
            // No ActionBar inside the chat layout: WeChat is using the
            // Activity's support ActionBar. Use it for styling/chips, but never
            // move it (ActionBarOverlayLayout owns it).
            ab = decor.findViewById(wid("ei", ID_ACTION_BAR_CONTAINER));
            if (ab == null || !ab.getClass().getName().contains("ActionBarContainer")) {
                ab = Ui.findByClass(decor, "androidx.appcompat.widget.ActionBarContainer");
            }
            if (ab != null) {
                supportActionBar = true;
            }
        }
        if (ab != null) {
            // The embedded chat path shares LauncherUI with the home hook, which
            // may have hidden this bar; the chat's own bar must be visible.
            ab.setVisibility(View.VISIBLE);
            ab.setAlpha(1f);
        }
        actionBar = ab;
        Log.i(TAG, "actionBar=" + (ab == null ? "null" : ab.getClass().getName())
                + " parent=" + (ab == null || ab.getParent() == null ? "null"
                : ab.getParent().getClass().getName())
                + " support=" + supportActionBar
                + " h=" + (ab == null ? -1 : ab.getHeight()));
        toolbar = ab == null ? null : Ui.findByClass(ab, "androidx.appcompat.widget.Toolbar");
        if (toolbar == null) {
            toolbar = ab;
        }
        if (toolbar != null) {
            // HomeGlassHook suppresses native Toolbars while the launcher is on
            // a home tab. The embedded chat reuses such a Toolbar; restore it
            // so its native title/back/menu views have real layout geometry
            // before the glass chips copy theirs.
            toolbar.setVisibility(View.VISIBLE);
            toolbar.setAlpha(1f);
        }
        dumpTopBars(decor, 0);

        HookConfig.installReceiver(activity);
        renderer = new GlassRenderer(decor);
        renderer.setHiddenViews(actionBar, footer);
        renderer.setGlassEnabled(HookConfig.glassEnabled(activity));
        // ChattingContent holds the wallpaper ImageView and the message list,
        // and does not contain the footer (a sibling inside ChattingScrollLayout),
        // so sampling it gives glass the live wallpaper without recursing.
        View chatContent = Ui.findByClassContains(scrollLayout, "ChattingContent");
        if (chatContent instanceof ViewGroup) {
            chatContentGroup = (ViewGroup) chatContent;
            renderer.setBackdrop(chatContentGroup);
        }
        renderer.addClient(footer);

        if (actionBar != null) {
            setupTopBar();
            // Messages scroll under the transparent status bar; without the
            // scrim they collide with the clock and status icons.
            ensureStatusScrim();
            renderer.addClient(backChip);
            renderer.addClient(titleChip);
            renderer.addClient(menuChip);
        }
        setupFooter();
        setupList();
        installListCounterShift();
        applyEdgeLayout();

        ViewTreeObserver observer = decor.getViewTreeObserver();
        globalLayoutListener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                if (!attached) {
                    return;
                }
                applyEdgeLayout();
                postGeometryEvent();
            }
        };
        observer.addOnGlobalLayoutListener(globalLayoutListener);

        scrollListener = new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                if (renderer != null) {
                    renderer.requestUpdate();
                }
            }
        };
        scrollLayout.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
        attached = true;
        updateTopGeometry();
        lastGeometrySignature = geometrySignature();
        postGeometryEvent();
        handler.postDelayed(tick, 3000L);
        renderer.requestUpdate();
        Log.i(TAG, "chat glass attached: content=" + contentFrame.getClass().getName()
                + " scroll=" + scrollLayout.getClass().getName());
        return true;
    }

    private void limitPanelHeight() {
        if (footerPanel == null) return;
        int target = Ui.dp(activity, 170f);
        ViewGroup.LayoutParams lp = footerPanel.getLayoutParams();
        if (lp != null && lp.height != target) {
            lp.height = target;
            footerPanel.setLayoutParams(lp);
        }
        try {
            java.lang.reflect.Field field = footerPanel.getClass()
                    .getDeclaredField("p0");
            field.setAccessible(true);
            field.setInt(footerPanel, target);
            footerPanel.requestLayout();
        } catch (Throwable ignored) {
        }
    }

    private void clearChatBackgrounds() {
        String[] names = {
                "com.tencent.mm.pluginsdk.ui.chat.ChattingUILayout",
                "com.tencent.mm.pluginsdk.ui.chat.ChattingScrollLayout",
                "com.tencent.mm.pluginsdk.ui.chat.ChattingContent"
        };
        for (String name : names) {
            View view = Ui.findByClass(decor, name);
            if (view != null) {
                view.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            }
        }
    }

    private void dumpTopBars(View view, int depth) {
        if (!verboseLogs() || view == null) return;
        String n = view.getClass().getName();
        if (n.contains("ActionBar") || n.contains("Toolbar") || n.contains("Title")) {
            int[] loc = new int[2];
            view.getLocationInWindow(loc);
            Log.i(TAG, "topbar depth=" + depth + " " + n
                    + " vis=" + view.getVisibility() + " h=" + view.getHeight()
                    + " y=" + loc[1] + " a=" + view.getAlpha()
                    + " parent=" + (view.getParent() == null ? "null"
                    : view.getParent().getClass().getName()));
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) dumpTopBars(g.getChildAt(i), depth + 1);
        }
    }

    private void extendChatToBottom() {
        if (decor == null) return;
        View wrapper = Ui.findByClass(decor,
                "com.tencent.mm.ui.widget.EdgeToEdgeWrapperLayout");
        if (wrapper != null) {
            // setPadding() always requests a layout pass, even with identical
            // values; doing that on the 600ms tick made the page jitter.
            if (wrapper.getPaddingTop() != 0 || wrapper.getPaddingBottom() != 0) {
                wrapper.setPadding(wrapper.getPaddingLeft(), 0,
                        wrapper.getPaddingRight(), 0);
            }
        }
        // The embedded chat root keeps a status-bar-height top padding from
        // LauncherUI's window insets. That strip is what pushes the whole chat
        // down instead of letting the chat background reach the status bar.
        // The top bar is translated down to the status edge separately, and
        // applyListPadding() compensates the list content.
        if (chatRoot != null && chatRoot.getPaddingTop() != 0) {
            chatRoot.setPadding(chatRoot.getPaddingLeft(), 0,
                    chatRoot.getPaddingRight(), chatRoot.getPaddingBottom());
        }
        if (chatRoot != null && chatRoot.getLayoutParams() != null) {
            ViewGroup.LayoutParams lp = chatRoot.getLayoutParams();
            if (lp.height != ViewGroup.LayoutParams.MATCH_PARENT) {
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                chatRoot.setLayoutParams(lp);
                chatRoot.requestLayout();
            }
        }
    }

    /**
     * Compatibility guard: the footer may only be lifted by the navigation
     * inset when the chat root really reaches the bottom of the window. On a
     * WeChat/ROM combination where the page still lays out above the nav bar,
     * lifting it would open a nav-height gap instead of removing an overlap.
     */
    private boolean chatRootReachesBottom() {
        if (decor == null || chatRoot == null || chatRoot.getHeight() <= 0) {
            return false;
        }
        int[] loc = new int[2];
        chatRoot.getLocationOnScreen(loc);
        return loc[1] + chatRoot.getHeight() >= decor.getHeight();
    }

    private void applyStatusBar() {
        try {
            // Status bar is transparent; WeChat's own edge-to-edge owns insets.
            activity.getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        } catch (Throwable throwable) {
            Log.w(TAG, "status bar color failed", throwable);
        }
    }

    private void setupTopBar() {
        Ui.clearActionBarBackground(actionBar);
        Ui.transparent(toolbar);
        Ui.transparent(actionBar.findViewById(wid("el", ID_ACTION_BAR_ROOT)));
        toolbar.setBackground(null);
        actionBar.setBackground(null);

        backView = actionBar.findViewById(wid("actionbar_up_indicator", ID_BACK));
        if (backView == null) {
            backView = actionBar.findViewById(wid("actionbar_up_indicator_btn", ID_BACK_BTN));
        }
        titleView = actionBar.findViewById(wid("oct", ID_TITLE));
        menuView = actionBar.findViewById(wid("coz", ID_MENU));
        if (menuView == null || menuView.getWidth() == 0) {
            View innerMenu = actionBar.findViewById(wid("coy", ID_MENU_INNER));
            if (innerMenu != null) {
                menuView = innerMenu;
            }
        }

        if (titleView == null) {
            View text = toolbar.findViewById(android.R.id.title);
            if (text == null) {
                text = toolbar.findViewById(android.R.id.text1);
            }
            if (text != null) {
                ViewGroup parent = text.getParent() instanceof ViewGroup
                        ? (ViewGroup) text.getParent() : null;
                titleView = parent != null ? parent : text;
            }
        }
        if (backView == null) {
            backView = Ui.findByClassContains(actionBar, "WeImageView");
        }
        // WeChat 8.0.79 draws its own white capsule behind the title; it would
        // sit on top of our glass, so hide the native title layer completely.
        if (titleView != null) {
            titleView.setAlpha(1f);
            if (titleView.getParent() instanceof View
                    && ((View) titleView.getParent()).getBackground() != null) {
                ((View) titleView.getParent()).setBackground(null);
            }
        }

        ViewGroup group = (ViewGroup) actionBar;
        group.setClipChildren(false); // enlarge visible range
        group.setClipToPadding(false);
        int chipHeight = Ui.dp(activity, 44f);
        backChip = new GlassChipView(activity, renderer, chipHeight / 2f, chipTint, chipBorder);
        titleChip = new GlassChipView(activity, renderer, Ui.dp(activity, 22f), chipTint, chipBorder);
        menuChip = new GlassChipView(activity, renderer, chipHeight / 2f, chipTint, chipBorder);

        addChip(group, backChip, chipHeight);
        addChip(group, titleChip, chipHeight);
        addChip(group, menuChip, chipHeight);
        renderer.addSkipTarget(backChip);
        renderer.addSkipTarget(titleChip);
        renderer.addSkipTarget(menuChip);
        startPillLoop();
        for (int ci = 0; ci < group.getChildCount(); ci++) {
            View cv = group.getChildAt(ci);
            int[] cl = new int[2];
            cv.getLocationOnScreen(cl);
            android.util.Log.i("WeChatGlass", "barChild[" + ci + "]=" + cv.getClass().getSimpleName()
                    + " ty=" + cv.getTranslationY() + " vis=" + cv.getVisibility()
                    + " at=" + cl[0] + "," + cl[1] + " " + cv.getWidth() + "x" + cv.getHeight());
            if (cv.getClass().getSimpleName().equals("Toolbar")) {
                cv.setBackground(null);
            }
        }
        for (int ci = 0; ci < group.getChildCount(); ci++) {
            View cv = group.getChildAt(ci);
        }
        android.util.Log.i("WeChatGlass", "topbar chipTop=" + titleChip.getTop()
                + " chipH=" + titleChip.getHeight()
                + " barH=" + actionBar.getHeight()
                + " transY=" + actionBar.getTranslationY()
                + " status=" + Ui.statusBarHeight(decor));
        if (actionBar.getParent() instanceof ViewGroup) {
            ((ViewGroup) actionBar.getParent()).setClipChildren(false);
        }
        actionBar.post(new Runnable() {
            @Override public void run() {
                android.util.Log.i("WeChatGlass", "topbar post top=" + titleChip.getTop()
                        + " h=" + titleChip.getHeight()
                        + " barH=" + actionBar.getHeight()
                        + " transY=" + actionBar.getTranslationY()
                        + " parentClip=" + (actionBar.getParent() instanceof ViewGroup
                        && ((ViewGroup) actionBar.getParent()).getClipChildren()));
            }
        });
        if (scrollLayout instanceof ViewGroup && HookConfig.glassEnabled(activity)) {
            ViewGroup tp = null;
            ViewGroup sl = (ViewGroup) scrollLayout;
            for (int i = 0; i < sl.getChildCount(); i++) {
                View ch = sl.getChildAt(i);
                if (ch.getClass().getName().contains("ChattingContent") && ch instanceof ViewGroup) {
                    int[] l = new int[2];
                    ch.getLocationOnScreen(l);
                    if (Math.abs(l[0]) < 10) { tp = (ViewGroup) ch; break; }
                }
            }
            if (tp != null) {
                View tmr = Ui.findByClassContains(tp, "RecyclerView");
                if (tmr instanceof ViewGroup) { tp = (ViewGroup) tmr; }
                renderer.setLayerMode(true);
                GlassLayerView layer = new GlassLayerView(activity, group);
                group.addView(layer, 0, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, chipHeight));
                layer.setBackdrop(tp);
                topGlassLayer = layer;
            }
        }

        View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                updateTopGeometry();
            }
        };
        actionBar.addOnLayoutChangeListener(listener);
        if (toolbar != actionBar) {
            toolbar.addOnLayoutChangeListener(listener);
        }
        if (backView != null) {
            backView.addOnLayoutChangeListener(listener);
        }
        if (titleView != null) {
            titleView.addOnLayoutChangeListener(listener);
        }
        if (menuView != null) {
            menuView.addOnLayoutChangeListener(listener);
        }
    }

    private void addChip(ViewGroup parent, GlassChipView chip, int height) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(height, height);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        parent.addView(chip, 0, params);
    }

    /**
     * Move the ActionBar out of the vertical chat layout and into the content
     * FrameLayout. Because it is added after ChattingScrollLayout it draws on
     * top, and the list/wallpaper can occupy the full height.
     */
    private void reparentActionBar() {
        if (supportActionBar) {
            return;
        }
        if (actionBar == null || contentFrame == null || chatRoot == null) {
            return;
        }
        if (!isDescendant(actionBar, chatRoot)) {
            return;
        }
        ViewParent parent = actionBar.getParent();
        if (parent == contentFrame) {
            return;
        }
        if (parent != null && parent.getClass().getName().contains("ActionBarOverlayLayout")) {
            // Never pull the support ActionBar out of its overlay host.
            return;
        }
        if (parent instanceof ViewGroup) {
            if (actionBarOriginalParent == null) {
                actionBarOriginalParent = (ViewGroup) parent;
                actionBarOriginalIndex = actionBarOriginalParent.indexOfChild(actionBar);
                actionBarOriginalParams = actionBar.getLayoutParams();
            }
            ((ViewGroup) parent).removeView(actionBar);
        }
        // Keep the bar at its natural height. Reparenting with WRAP_CONTENT let
        // the top progressive blur (which extends above/below the bar) inflate
        // the whole container, pushing the chips and the native Toolbar apart
        // into two visual rows. The Toolbar's own height is the natural size;
        // the ActionBarContainer may already be inflated by a previous hook.
        int barHeight = toolbar != null && toolbar != actionBar
                && toolbar.getHeight() > 0
                ? toolbar.getHeight() : actionBar.getHeight();
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                barHeight > 0 ? barHeight : ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.TOP;
        contentFrame.addView(actionBar, params);
    }

    private static boolean isDescendant(View child, View ancestor) {
        ViewParent parent = child.getParent();
        while (parent instanceof View) {
            if (parent == ancestor) {
                return true;
            }
            parent = parent.getParent();
        }
        return false;
    }

    /**
     * Ask AppCompat's ActionBarOverlayLayout to lay the content out behind the
     * support ActionBar instead of below it. This is the supported overlay
     * path and avoids moving the ActionBar out of its host.
     */
    private void enableSupportActionBarOverlay() {
        if (!supportActionBar || supportActionBarOverlaySet || actionBar == null) {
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
                    supportActionBarOverlaySet = true;
                } catch (Throwable throwable) {
                    Log.w(TAG, "setOverlayMode failed", throwable);
                }
                return;
            }
            parent = parent.getParent();
        }
    }

    /**
     * The support ActionBarOverlayLayout leaves a top inset on the content
     * frame (ChattingUILayout starts at y=actionbarHeight). Remove that inset
     * so the chat wallpaper/list really draw under the top bar.
     */
    private void forceContentBehindTop() {
        if (chatRoot == null) {
            return;
        }
        ViewParent parent = chatRoot.getParent();
        if (!(parent instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) parent;
        if (group.getPaddingTop() != 0) {
            group.setPadding(group.getPaddingLeft(), 0,
                    group.getPaddingRight(), group.getPaddingBottom());
        }

        int top = chatRoot.getTop();
        if (top > 0 && group.getHeight() > 0) {
            ViewGroup.LayoutParams params = chatRoot.getLayoutParams();
            if (params != null && params.height != group.getHeight()) {
                params.height = group.getHeight();
                chatRoot.setLayoutParams(params);
            }
            if (chatRoot.getTranslationY() != -top) {
                chatRoot.setTranslationY(-top);
            }
        } else if (top == 0 && chatRoot.getTranslationY() != 0f) {
            chatRoot.setTranslationY(0f);
        }
    }

    private void dumpFooterEditors(View view, int depth) {
        if (view == null) return;
        String name = view.getClass().getName();
        if (name.contains("EditText") || name.contains("MMFlexEditText")) {
            Log.i(TAG, "editor depth=" + depth + " " + name
                    + " vis=" + view.getVisibility()
                    + " h=" + view.getHeight()
                    + " shown=" + view.isShown()
                    + " id=" + Integer.toHexString(view.getId())
                    + " parent=" + (view.getParent() == null ? "null"
                    : view.getParent().getClass().getName()));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                dumpFooterEditors(group.getChildAt(i), depth + 1);
            }
        }
    }

    private void dumpVisibleGeometry() {
        View input = footer == null ? null : footer.findViewById(wid("bke", 0x7f0a0f81));
        View button = null;
        if (footer instanceof ViewGroup) {
            button = findVisibleButton((ViewGroup) footer);
        }
        int[] iLoc = new int[2];
        int[] bLoc = new int[2];
        int[] fLoc = new int[2];
        if (input != null) input.getLocationInWindow(iLoc);
        if (button != null) button.getLocationInWindow(bLoc);
        if (footer != null) footer.getLocationInWindow(fLoc);
        if (input instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) input;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                Log.i(TAG, "input child=" + c.getClass().getName()
                        + " top=" + c.getTop() + " h=" + c.getHeight()
                        + " padt=" + c.getPaddingTop() + " padb=" + c.getPaddingBottom()
                        + " bg=" + c.getBackground());
            }
        }
        if (input != null) {
            View p = (View) input.getParent();
            for (int i = 0; i < 5 && p != null; i++) {
                Log.i(TAG, "visible ancestor " + i + " " + p.getClass().getName()
                        + " h=" + p.getHeight() + " top=" + p.getTop()
                        + " vis=" + p.getVisibility());
                p = p.getParent() instanceof View ? (View) p.getParent() : null;
            }
        }
        if (input instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) input;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof android.widget.EditText) {
                    android.widget.EditText et = (android.widget.EditText) c;
                    Log.i(TAG, "edit metrics minH=" + et.getMinHeight()
                            + " lineH=" + et.getLineHeight()
                            + " lines=" + et.getLineCount()
                            + " gravity=" + et.getGravity()
                            + " fontPad=" + et.getIncludeFontPadding()
                            + " pad=" + et.getPaddingTop() + "/" + et.getPaddingBottom()
                            + " h=" + et.getHeight());
                }
            }
        }
        Log.i(TAG, "visible input=" + (input == null ? "null"
                : iLoc[1] + "/" + input.getHeight() + "/" + input.isShown())
                + " button=" + (button == null ? "null"
                : bLoc[1] + "/" + button.getHeight() + "/" + button.isShown())
                + " footer=" + fLoc[1] + "/" + (footer == null ? -1 : footer.getHeight()));
    }

    private View findVisibleButton(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getClass().getName().contains("WeImageButton")
                    && child.isShown() && child.getHeight() > 0) {
                return child;
            }
            if (child instanceof ViewGroup) {
                View found = findVisibleButton((ViewGroup) child);
                if (found != null) return found;
            }
        }
        return null;
    }

    private boolean pillLoopStarted;
    private int lastEdgeWindowHeight = -1;
    private boolean bgLogged;
    private int wallHits;
    private boolean wallpaperTried;
    private boolean footerProbeLogged;
    private View footerLiquid;
    private ViewGroup footerLiquidBackdrop;

    private String readConfig(String key) {
        try {
            // Direct reference: Vector renames the Xposed API classes, so a
            // Class.forName("de.robv...") string always fails there. The
            // package is the current module id (com.wechatglass was retired).
            de.robv.android.xposed.XSharedPreferences sp =
                    new de.robv.android.xposed.XSharedPreferences(
                            "io.github.yingxingyswx_design.wechatglass", "settings");
            sp.reload();
            return sp.getString(key, null);
        } catch (Throwable t) {
            android.util.Log.e("WeChatGlass", "CB xsp read fail " + key, t);
        }
        return null;
    }

    private void loadWallpaper() {
        try {
            if (applyChatBackground()) {
                return;
            }
            if (!wallpaperNoneLogged) {
                wallpaperNoneLogged = true;
                android.util.Log.i("WeChatGlass", "CB wallpaper none");
            }
        } catch (Throwable t) {
            android.util.Log.e("WeChatGlass", "CB wallpaper fail", t);
        }
    }

    /**
     * Follows the background WeChat already rendered instead of asking the user
     * for a wallpaper: the chat page paints it with {@code ChattingImageBGView}
     * (an {@code ImageView} holding a {@link android.graphics.drawable.BitmapDrawable}),
     * or leaves a solid colour on {@code ChattingContent} when the user picked
     * none. Read-only and free of any WeChat API call.
     */
    private boolean applyChatBackground() {
        View content = chatContentGroup;
        if (content == null) {
            return false;
        }
        android.graphics.Bitmap bitmap = backgroundBitmap(content, 0, content);
        if (bitmap != null && !bitmap.isRecycled()) {
            android.graphics.Bitmap previous = wallpaperSourceRef == null
                    ? null : wallpaperSourceRef.get();
            if (previous == bitmap
                    && com.wechatglass.liquid.LiquidPanelFactory.wallpaperBitmap() != null) {
                return true;
            }
            // Keep a private copy: WeChat recycles its wallpaper bitmap when the
            // chat page is recreated, which used to crash the glass draw.
            android.graphics.Bitmap owned = null;
            try {
                owned = bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
            } catch (Throwable ignored) {
            }
            if (owned == null) {
                owned = bitmap;
            }
            com.wechatglass.liquid.LiquidPanelFactory.setWallpaper(owned);
            wallpaperSourceRef = new java.lang.ref.WeakReference<>(bitmap);
            wallpaperHadColor = false;
            wallpaperNoneLogged = false;
            android.util.Log.i("WeChatGlass", "CB wallpaper auto image "
                    + owned.getWidth() + "x" + owned.getHeight());
            return true;
        }
        wallpaperSourceRef = null;
        android.graphics.drawable.Drawable bg = content.getBackground();
        if (bg instanceof android.graphics.drawable.ColorDrawable) {
            int color = ((android.graphics.drawable.ColorDrawable) bg).getColor();
            if (wallpaperHadColor && wallpaperColor == color
                    && com.wechatglass.liquid.LiquidPanelFactory.wallpaperBitmap() != null) {
                return true;
            }
            android.graphics.Bitmap solid = android.graphics.Bitmap.createBitmap(
                    2, 2, android.graphics.Bitmap.Config.ARGB_8888);
            solid.eraseColor(color);
            com.wechatglass.liquid.LiquidPanelFactory.setWallpaper(solid);
            wallpaperHadColor = true;
            wallpaperColor = color;
            wallpaperNoneLogged = false;
            android.util.Log.i("WeChatGlass", "CB wallpaper auto color #"
                    + Integer.toHexString(color));
            return true;
        }
        return false;
    }

    private android.graphics.Bitmap backgroundBitmap(View view, int depth, View content) {
        if (view == null || depth > 6) {
            return null;
        }
        if (view instanceof android.widget.ImageView) {
            android.graphics.drawable.Drawable drawable =
                    ((android.widget.ImageView) view).getDrawable();
            if (drawable instanceof android.graphics.drawable.BitmapDrawable) {
                android.graphics.Bitmap bitmap =
                        ((android.graphics.drawable.BitmapDrawable) drawable).getBitmap();
                if (bitmap != null && !bitmap.isRecycled()
                        && view.getWidth() >= content.getWidth() * 0.9f
                        && view.getHeight() >= content.getHeight() * 0.9f) {
                    return bitmap;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.graphics.Bitmap found =
                        backgroundBitmap(group.getChildAt(i), depth + 1, content);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void scanWallpaperConfig() {
        try {
            java.io.File prefs = new java.io.File(activity.getApplicationInfo().dataDir,
                    "shared_prefs");
            java.io.File[] fs = prefs.listFiles();
            if (fs != null) {
                for (java.io.File f : fs) {
                    String n = f.getName();
                    if (n.contains("background") || n.contains("wall") || n.contains("bg")) {
                        android.util.Log.i("WeChatGlass", "CB bgpref " + n + " " + f.length());
                    }
                }
            }
            String[] keys = {"chat_background", "background", "wallpaper", "chat_bg_path"};
            android.content.SharedPreferences sp = activity.getSharedPreferences(
                    "com.tencent.mm_preferences", 0);
            java.util.Map<String, ?> all = sp.getAll();
            for (String k : all.keySet()) {
                String lk = k.toLowerCase();
                if (lk.contains("bg") || lk.contains("wall") || lk.contains("background")) {
                    android.util.Log.i("WeChatGlass", "CB bgkey " + k + "=" + all.get(k));
                }
            }
        } catch (Throwable t) {
            android.util.Log.e("WeChatGlass", "CB bgscan fail", t);
        }
    }

    private void scanWall(View v, int depth) {
        if (v == null || depth > 9 || wallHits >= 15) return;
        android.graphics.drawable.Drawable d = v.getBackground();
        boolean hit = d instanceof android.graphics.drawable.BitmapDrawable;
        if (hit) {
            wallHits++;
            android.util.Log.i("WeChatGlass", "CB wall " + v.getClass().getName()
                    + " " + v.getWidth() + "x" + v.getHeight() + " bg=" + d);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) scanWall(g.getChildAt(i), depth + 1);
        }
    }

    /** Footer row detection in dp / screen-relative units, not raw pixels. */
    private static boolean looksLikeInputRow(View view) {
        if (view == null) {
            return false;
        }
        int width = view.getWidth();
        int height = view.getHeight();
        int screenWidth = view.getResources().getDisplayMetrics().widthPixels;
        return width > screenWidth * 0.5f
                && height >= Ui.dp(view.getContext(), 32f)
                && height <= Ui.dp(view.getContext(), 80f);
    }

    private View findInputRow() {
        if (footer == null) return null;
        View best = null;
        java.util.ArrayDeque<View> q = new java.util.ArrayDeque<>();
        q.add(footer);
        while (!q.isEmpty()) {
            View v = q.poll();
            boolean edit = v.getClass().getSimpleName().contains("EditText");
            if (!edit && looksLikeInputRow(v)
                    && (best == null || v.getWidth() > best.getWidth())) {
                best = v;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) q.add(g.getChildAt(i));
            }
        }
        return best;
    }

    /**
     * WeChat puts the quote preview in a sibling row directly below the input
     * row (inside the same vertical container). Find that row structurally so
     * the input glass can cover the input and the quote as one capsule.
     */
    private View findFooterQuoteRow(View inputRow, View footer) {
        if (inputRow == null || footer == null) {
            return null;
        }
        int[] inputLoc = new int[2];
        inputRow.getLocationOnScreen(inputLoc);
        int inputBottom = inputLoc[1] + inputRow.getHeight();
        View child = inputRow;
        View parent = child.getParent() instanceof View
                ? (View) child.getParent() : null;
        int guard = 0;
        while (parent != null && guard++ < 8) {
            if (parent instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) parent;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View sibling = group.getChildAt(i);
                    if (sibling == child || sibling == inputRow
                            || sibling.getVisibility() != View.VISIBLE
                            || sibling.getAlpha() <= 0f
                            || sibling.getWidth() <= 0 || sibling.getHeight() <= 0) {
                        continue;
                    }
                    int[] loc = new int[2];
                    sibling.getLocationOnScreen(loc);
                    if (loc[1] < inputBottom - Ui.dp(activity, 4f)) {
                        continue;
                    }
                    if (sibling.getWidth() < sibling.getResources()
                            .getDisplayMetrics().widthPixels * 0.5f) {
                        continue;
                    }
                    if (sibling.getHeight() > Ui.dp(activity, 160f)) {
                        continue;
                    }
                    boolean known = footerQuoteRows.containsKey(sibling);
                    if (!known) {
                        if (sibling.getBackground() == null) {
                            continue;
                        }
                        if (!containsVisibleText(sibling, 0)) {
                            continue;
                        }
                        footerQuoteRows.put(sibling, Boolean.TRUE);
                    }
                    return sibling;
                }
            }
            if (parent == footer) {
                break;
            }
            child = parent;
            parent = parent.getParent() instanceof View
                    ? (View) parent.getParent() : null;
        }
        return null;
    }

    private static View lowestCommonAncestor(View first, View second) {
        if (first == null || second == null) {
            return null;
        }
        java.util.HashSet<View> ancestors = new java.util.HashSet<>();
        View current = first;
        while (current != null) {
            ancestors.add(current);
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
        current = second;
        while (current != null) {
            if (ancestors.contains(current)) {
                return current;
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
        return null;
    }

    private static boolean containsVisibleText(View view, int depth) {
        if (view == null || depth > 18 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return false;
        }
        if (view instanceof android.widget.TextView) {
            CharSequence text = ((android.widget.TextView) view).getText();
            if (text != null && text.length() > 0) {
                return true;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsVisibleText(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void clearFooterQuoteBackgrounds(View view, int depth) {
        if (view == null || depth > 12) {
            return;
        }
        if (view instanceof android.widget.ImageView
                && ((android.widget.ImageView) view).getDrawable() != null) {
            return;
        }
        if (view.getBackground() != null) {
            view.setBackground(null);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearFooterQuoteBackgrounds(group.getChildAt(i), depth + 1);
            }
        }
    }

    private android.widget.ImageView wallpaperLayer;
    private View wallpaperTarget;

    private String lastWallUri;
    private long lastWallCheck;
    private long lastWallMod = -1;
    private boolean wallProbeLogged;
    private boolean scopeLogged;
    private java.lang.ref.WeakReference<android.graphics.Bitmap> wallpaperSourceRef;
    private boolean wallpaperHadColor;
    private int wallpaperColor;
    private boolean wallpaperNoneLogged;
    private long lastWallpaperSync;

    private void ensureWallpaperLayer() { }

    private void ensureFooterLiquid() {
        if (decor == null || activity == null) return;
        if (!HookConfig.glassEnabled(activity)) return;
        View bar = footerGlassAnchor != null
                ? footerGlassAnchor : (inputRow != null ? inputRow : findInputRow());
        if (!footerProbeLogged) {
            footerProbeLogged = true;
            android.util.Log.i("WeChatGlass", "CB footer probe footer=" + footer
                    + " " + (footer == null ? "" : footer.getWidth() + "x" + footer.getHeight())
                    + " row=" + bar
                    + (bar == null ? "" : " " + bar.getWidth() + "x" + bar.getHeight()));
        }
        if (bar == null) return;
        if (bar.getWidth() <= 0 || bar.getHeight() <= 0) return;
        View anchorChild = bar;
        android.view.ViewParent vp = bar.getParent();
        android.widget.FrameLayout frame = null;
        while (vp instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) vp;
            if (g instanceof android.widget.FrameLayout) { frame = (android.widget.FrameLayout) g; break; }
            anchorChild = g;
            vp = g.getParent();
        }
        if (frame == null) return;
        // The capture source must contain the chat wallpaper. The message
        // RecyclerView is only a sibling of the wallpaper view, so sampling it
        // made the input glass lag behind wallpaper changes. ChattingContent
        // holds wallpaper + list and does not contain the footer (no recursion).
        ViewGroup footerBackdrop = chatContentGroup;
        if (footerBackdrop == null) return;
        int[] bl = new int[2];
        int[] fl = new int[2];
        bar.getLocationOnScreen(bl);
        frame.getLocationOnScreen(fl);
        if (footerLiquid != null && footerLiquid.getParent() == frame
                && footerLiquidBackdrop == footerBackdrop) {
            // The inner input height changed after this overlay was created.
            // Keep the glass panel's rect in sync or the dye/backdrop stays on
            // the old (taller) geometry and reads as squashed/misaligned.
            FrameLayout.LayoutParams old = (FrameLayout.LayoutParams)
                    footerLiquid.getLayoutParams();
            if (old != null && (old.width != bar.getWidth()
                    || old.height != bar.getHeight()
                    || old.leftMargin != bl[0] - fl[0]
                    || old.topMargin != bl[1] - fl[1])) {
                old.width = bar.getWidth();
                old.height = bar.getHeight();
                old.leftMargin = bl[0] - fl[0];
                old.topMargin = bl[1] - fl[1];
                footerLiquid.setLayoutParams(old);
            }
            return;
        }
        if (footerLiquid != null && footerLiquid.getParent() instanceof ViewGroup) {
            ((ViewGroup) footerLiquid.getParent()).removeView(footerLiquid);
            footerLiquid = null;
        }
        View lp = com.wechatglass.liquid.LiquidPanelFactory.create(activity,
                footerBackdrop,
                activity.getResources().getDisplayMetrics().density,
                Ui.isNight(activity));
        if (lp == null) return;
        lp.setTag(bar);
        footerLiquid = lp;
        footerLiquidBackdrop = footerBackdrop;
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                bar.getWidth(), bar.getHeight());
        flp.leftMargin = bl[0] - fl[0];
        flp.topMargin = bl[1] - fl[1];
        frame.addView(lp, Math.max(0, frame.indexOfChild(anchorChild)), flp);
        android.util.Log.i("WeChatGlass", "CB liquid footer " + bar.getWidth()
                + "x" + bar.getHeight());
    }

    private void removeLiquidPills() {
        ViewGroup host = decor instanceof ViewGroup ? (ViewGroup) decor : null;
        if (host == null) return;
        for (int i = host.getChildCount() - 1; i >= 0; i--) {
            View c = host.getChildAt(i);
            if (c.getClass().getName().startsWith("com.wechatglass.liquid")) {
                host.removeViewAt(i);
            }
        }
    }

    private void startPillLoop() {
        if (pillLoopStarted || decor == null) return;
        pillLoopStarted = true;
        postGeometryEvent();
    }

    /** Coalesces layout/scroll signals into one next-frame geometry pass. */
    private void postGeometryEvent() {
        if (geometryPosted || destroyed || decor == null) {
            return;
        }
        geometryPosted = true;
        decor.post(new Runnable() {
            @Override
            public void run() {
                geometryPosted = false;
                if (destroyed) {
                    return;
                }
                runGeometryEvent();
            }
        });
    }

    private void runGeometryEvent() {
        try {
            updateTopGeometry();
            nudgeOpenPanel();
            ensurePillViews();
        } catch (Throwable throwable) {
            if (!tickErrorLogged) {
                tickErrorLogged = true;
                Log.e(TAG, "geometry event failed", throwable);
            }
        }
    }

    private void ensurePillViews() {
        if (decor == null) {
            return;
        }
        assertWallScope();
        // Only re-assert the window flags when the window size changed.
        // Re-applying them on every layout restarted the insets pass and made
        // the whole chat page visibly jump.
        int height = decor.getHeight();
        if (height != lastEdgeWindowHeight) {
            lastEdgeWindowHeight = height;
            applyEdgeToEdge();
        }
        ensureLiquidPills();
        ensureFooterLiquid();
        ensureWallpaperLayer();
        installTopBarPreDraw();
    }

    private void assertWallScope() {
        if (activity == null || !activity.hasWindowFocus()) return;
        View rv = Ui.findByClassContains(decor, "ScrollControlRecyclerView");
        if (rv instanceof ViewGroup) {
            com.wechatglass.liquid.LiquidPanelFactory.enableCaptureWallpaper(true);
            if (!scopeLogged) {
                scopeLogged = true;
                android.util.Log.i("WeChatGlass", "CB scope chat ON "
                        + rv.getClass().getSimpleName() + "@" + System.identityHashCode(rv));
            }
        }
    }

    private View findInputRowLocal() {
        if (footer == null) return null;
        java.util.ArrayDeque<View> q = new java.util.ArrayDeque<>();
        q.add(footer);
        View best = null;
        while (!q.isEmpty()) {
            View v = q.poll();
            String cn = v.getClass().getSimpleName();
            if (!cn.contains("EditText") && looksLikeInputRow(v)
                    && (best == null || v.getWidth() > best.getWidth())) {
                best = v;
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) q.add(g.getChildAt(i));
            }
        }
        return best;
    }
    /** ChattingContent: holds the chat wallpaper that the footer panels sit on. */
    private ViewGroup chatContentGroup;
    private boolean panelWasOpen;
    /** The input row carrying GlassFooterDrawable; its corners follow the panel. */
    private View inputRow;
    /**
     * The view carrying the footer glass. Normally the input row; while a
     * quote preview is visible this is the common container of the input row
     * and the quote row, so one glass capsule wraps both.
     */
    private View footerGlassAnchor;
    /** Native quote-preview rows already folded into the input glass. */
    private final WeakHashMap<View, Boolean> footerQuoteRows = new WeakHashMap<>();
    private boolean footerQuoteLogged;
    private float inputCapsuleRadius = -1f;
    private long lastTreeDump;

    private void ensureLiquidPills() {
        if (decor == null || activity == null) return;
        if (!HookConfig.glassEnabled(activity)
                && !HookConfig.bubbleGlass(activity)) {
            removeLiquidPills();
            return;
        }
        View bgView = Ui.findByClassContains(decor, "ScrollControlRecyclerView");
        if (!(bgView instanceof ViewGroup)) return;
        View bgParent = (bgView.getParent() instanceof ViewGroup)
                ? (View) bgView.getParent() : bgView;
        // Keep following the live chat background. The old code only loaded the
        // bitmap while it was null, so a wallpaper that loaded late, or a
        // background changed while the chat stayed open, left the input glass
        // (and glass bubbles/panels) showing the old wallpaper. The identity /
        // colour check inside applyChatBackground makes this cheap: no copy
        // unless the actual bitmap or solid colour changed.
        long wallpaperNow = android.os.SystemClock.uptimeMillis();
        if (wallpaperNow - lastWallpaperSync >= 500L) {
            lastWallpaperSync = wallpaperNow;
            if (com.wechatglass.liquid.LiquidPanelFactory.wallpaperBitmap() == null) {
                wallpaperTried = true;
                scanWall(decor, 0);
            }
            loadWallpaper();
        }
        if (!bgLogged && bgView instanceof View) {
            bgLogged = true;
            View v = (View) bgView;
            while (v != null) {
                android.util.Log.i("WeChatGlass", "CB bg chain " + v.getClass().getSimpleName()
                        + " bg=" + v.getBackground());
                android.view.ViewParent pp = v.getParent();
                v = (pp instanceof View) ? (View) pp : null;
            }
        }
        View[] chips = {backChip, titleChip, menuChip};
        boolean night = Ui.isNight(activity);
        float density = activity.getResources().getDisplayMetrics().density;
        if (topProgressiveBlur == null && backChip != null
                && backChip.getParent() instanceof ViewGroup) {
            ViewGroup host = (ViewGroup) backChip.getParent();
            ViewGroup backdrop = chatContentGroup != null ? chatContentGroup : (ViewGroup) bgParent;
            if (backdrop != host && backdrop != decor) {
                View blur = com.wechatglass.liquid.LiquidPanelFactory.createProgressiveBlur(
                        activity, backdrop, night, 16f);
                if (blur != null) {
                    topProgressiveBlur = blur;
                    int[] hl = new int[2];
                    host.getLocationOnScreen(hl);
                    int topOffset = Math.max(0, hl[1]);
                    int blurH = topOffset + Ui.statusBarHeight(decor) + Ui.dp(activity, 80f);
                    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, blurH);
                    lp.gravity = Gravity.TOP;
                    ViewGroup blurParent = host.getParent() instanceof FrameLayout
                            ? (ViewGroup) host.getParent() : null;
                    if (blurParent != null && blurParent != decor) {
                        // Put the blur below the floating ActionBar container but
                        // above the chat content. Keeping it inside the ActionBar
                        // made it draw over the bar layer itself.
                        int[] pl = new int[2];
                        blurParent.getLocationOnScreen(pl);
                        lp.topMargin = -pl[1];
                        blurParent.addView(blur,
                                Math.max(0, blurParent.indexOfChild(host)), lp);
                    } else {
                        host.setClipChildren(false);
                        host.setClipToPadding(false);
                        lp.topMargin = -topOffset;
                        host.addView(blur, 0, lp);
                    }
                }
            }
        }
        if (bottomProgressiveBlur == null && chatContentGroup != null
                && bgView instanceof ViewGroup) {
            View blur = com.wechatglass.liquid.LiquidPanelFactory.createProgressiveBlur(
                    activity, (ViewGroup) bgView, night, 16f, true);
            if (blur != null) {
                bottomProgressiveBlur = blur;
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(activity, 108f));
                lp.gravity = Gravity.BOTTOM;
                chatContentGroup.addView(blur, lp);
            }
        }
        for (View ch : chips) {
            if (ch == null || ch.getWidth() <= 0 || ch.getHeight() <= 0) continue;
            if (!(ch.getParent() instanceof ViewGroup)) continue;
            ViewGroup host = (ViewGroup) ch.getParent();
            boolean exists = false;
            for (int i = 0; i < host.getChildCount(); i++) {
                if (host.getChildAt(i).getTag() == ch) { exists = true; break; }
            }
            if (exists) continue;
            View lp = com.wechatglass.liquid.LiquidPanelFactory.create(
                    activity,
                    chatContentGroup != null ? chatContentGroup : (ViewGroup) bgParent,
                    density, night);
            if (lp == null) continue;
            lp.setTag(ch);
            int ph = Math.max(1, ch.getHeight() - 3);
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    ch.getWidth(), ph);
            flp.leftMargin = ch.getLeft();
            flp.topMargin = ch.getTop() + 3;
            host.addView(lp, Math.max(0, host.indexOfChild(ch)), flp);
            android.util.Log.i("WeChatGlass", "CB liquid pill " + ch.getWidth() + "x" + ch.getHeight());
        }
    }

    private void ensureFooterGlass() {
        if (destroyed || renderer == null) {
            return;
        }
        ViewGroup root = scrollLayout instanceof ViewGroup
                ? (ViewGroup) scrollLayout
                : (decor instanceof ViewGroup ? (ViewGroup) decor : null);
        if (footer == null || root == null) {
            android.util.Log.i("WeChatGlass", "footer glass skip set=" + footerGlassSet
                    + " footerNull=" + (footer == null)
                    + " rootNull=" + (root == null)
                    + " decorVG=" + (decor instanceof ViewGroup)
                    + " scrollCls=" + (scrollLayout == null ? "null"
                    : scrollLayout.getClass().getSimpleName()));
            return;
        }
        View rv = Ui.findByClassContains(root, "RecyclerView");
        if (!(rv instanceof ViewGroup)) {
            android.util.Log.i("WeChatGlass", "footer glass skip rv=null");
            return;
        }
        View edit = Ui.findByClassContains(decor, "EditText");
        View bar = null;
        View cur = edit;
        while (cur != null) {
            if (looksLikeInputRow(cur)) { bar = cur; break; }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        if (bar == null || bar.getHeight() > Ui.dp(activity, 80f)) { android.util.Log.i("WeChatGlass", "footer glass skip bad h=" + (bar == null ? -1 : bar.getHeight())); return; }
        View quoteRow = findFooterQuoteRow(bar, footer);
        View anchor = bar;
        if (quoteRow != null) {
            View lca = lowestCommonAncestor(bar, quoteRow);
            if (lca != null && lca != footer && lca != bar
                    && lca.getWidth() > 0 && lca.getHeight() > 0
                    && lca.getHeight() <= bar.getHeight() + quoteRow.getHeight()
                            + Ui.dp(activity, 64f)) {
                anchor = lca;
            }
        }
        if (!footerQuoteLogged) {
            footerQuoteLogged = true;
            if (quoteRow != null) {
                android.util.Log.i("WeChatGlass", "footer quote row "
                        + quoteRow.getClass().getName() + " "
                        + quoteRow.getWidth() + "x" + quoteRow.getHeight()
                        + " bg=" + (quoteRow.getBackground() == null ? "null"
                        : quoteRow.getBackground().getClass().getName())
                        + " anchor=" + anchor.getClass().getSimpleName()
                        + " h=" + anchor.getHeight()
                        + (anchor == bar ? " (not merged)" : " (merged)"));
            }
        }
        renderer.addSkipTarget(bar);
        renderer.addSkipTarget(anchor);
        if (anchor != bar && quoteRow != null) {
            renderer.addSkipTarget(quoteRow);
        }
        renderer.addSkipTarget(footer);
        if (verboseLogs()) {
            StringBuilder diag = new StringBuilder("anchor diag");
            View pv = anchor;
            for (int k = 0; k < 4 && pv != null; k++) {
                int[] pl = new int[2];
                pv.getLocationOnScreen(pl);
                diag.append(' ').append(pv.getClass().getSimpleName())
                    .append('[').append(pl[0]).append(',').append(pl[1]).append(']')
                    .append(pl[0]).append('/').append(pv.getWidth()).append('x').append(pv.getHeight());
                pv = pv.getParent() instanceof View ? (View) pv.getParent() : null;
            }
            android.util.Log.i("WeChatGlass", diag.toString());
        }
        // Only build the drawable once: re-creating it every pass threw away
        // its corner state and allocated on every frame.
        // Capture ChattingContent (wallpaper + message list), not the list
        // alone: the wallpaper is a sibling of the list, so sampling the list
        // left the input glass without (or with a stale) wallpaper.
        ViewGroup backdrop = chatContentGroup != null
                ? chatContentGroup : (ViewGroup) rv;
        if (footerGlassAnchor != null && footerGlassAnchor != anchor
                && footerGlassAnchor.getBackground() instanceof GlassFooterDrawable) {
            footerGlassAnchor.setBackground(null);
        }
        if (anchor != bar) {
            if (bar.getBackground() != null) {
                bar.setBackground(null);
            }
            if (quoteRow != null) {
                clearFooterQuoteBackgrounds(quoteRow, 0);
            }
        }
        if (!(anchor.getBackground() instanceof GlassFooterDrawable)) {
            anchor.setBackground(new GlassFooterDrawable(anchor, anchor, backdrop));
            android.util.Log.i("WeChatGlass", "CL footer apply on "
                    + anchor.getClass().getSimpleName() + " h=" + anchor.getHeight());
            makeTranslucent(bar, 204);
        } else {
            ((GlassFooterDrawable) anchor.getBackground()).setBackdrop(backdrop);
        }
        inputRow = bar;
        footerGlassAnchor = anchor;
        footerGlassSet = true;
        if (verboseLogs()) {
            android.util.Log.i("WeChatGlass", "footer glass set on "
                    + anchor.getClass().getSimpleName()
                    + (anchor != bar ? " (input+quote)" : ""));
        }
    }

    private static void makeTranslucent(View view, int alpha) {
        android.graphics.drawable.Drawable d = view.getBackground();
        if (d != null) { d.setAlpha(alpha); }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) {
                makeTranslucent(g.getChildAt(i), alpha);
            }
        }
    }

    private void setupFooter() {
        Ui.transparent(footer);
        clearFooterBackgrounds();
        footerBottom = Ui.findByClassContains(footer, "ChatFooterBottom");
        if (footerBottom == null) {
            footerBottom = footer.findViewById(wid("bkc", ID_FOOTER_BOTTOM));
        }
        footerPanel = Ui.findByClassContains(footer, "AppPanel");
        if (footerPanel == null) {
            footerPanel = footer.findViewById(wid("bhm", ID_FOOTER_PANEL));
        }
        if (footerBottom != null) {
            Ui.transparent(footerBottom);
            removePanelSpacer(footerBottom);
        }
        Log.i(TAG, "footerBottom=" + (footerBottom == null ? "null"
                : footerBottom.getClass().getName())
                + " footerPanel=" + (footerPanel == null ? "null"
                : footerPanel.getClass().getName()));

        int bottomInset = Ui.dp(activity, 8f);
        int currentBottom = footer.getPaddingBottom();
        FooterPadding pad = FOOTER_PADDING.get(footer);
        if (pad == null) {
            pad = new FooterPadding();
            pad.base = currentBottom;
            FOOTER_PADDING.put(footer, pad);
        } else if (currentBottom != pad.applied) {
            // WeChat re-applied its own inset; that is the new baseline.
            pad.base = currentBottom;
        }
        int targetBottom = pad.base + bottomInset;
        pad.applied = targetBottom;
        if (currentBottom != targetBottom) {
            footer.setPadding(footer.getPaddingLeft(), footer.getPaddingTop(),
                    footer.getPaddingRight(), targetBottom);
        }
        footer.setBackground(new GlassBarDrawable(renderer, footer,
                Ui.dp(activity, 26f), tint, border, bottomInset));

        dumpFooterEditors(footer, 0);
        dumpVisibleGeometry();


        footer.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                v.invalidate();
            }
        });
    }

    /**
     * Clears the opaque background chain from the footer root down to the
     * EditText without touching emoji/voice button backgrounds. Done by
     * structure so it survives small WeChat resource-id changes.
     */
    private void clearFooterBackgrounds() {
        if (footer instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) footer;
            if (group.getChildCount() > 0) {
                Ui.transparent(group.getChildAt(0));
            }
        }
        // Keep the original "clear the first EditText chain" behaviour: the
        // visible input capsule keeps its native bordered background layer
        // inside our glass. Clearing the visible chain removed that inner
        // input box entirely.
        View edit = Ui.findByClassContains(decor, "EditText");
        View current = edit;
        while (current != null && current != footer) {
            if (current instanceof ViewGroup) {
                current.setBackground(null);
            }
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
    }

    /**
     * t8.xml has an 8dp spacer View between the input row and the 400dp
     * ChatFooterBottom panel. Remove it so the plus panel is visually the same
     * continuous glass card as the input row.
     */
    private void removePanelSpacer(View panel) {
        ViewParent parent = panel.getParent();
        if (!(parent instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) parent;
        int index = group.indexOfChild(panel);
        if (index <= 0) {
            return;
        }
        View previous = group.getChildAt(index - 1);
        if (previous != null && previous.getClass() == View.class) {
            ViewGroup.LayoutParams params = previous.getLayoutParams();
            if (params != null && params.height <= Ui.dp(activity, 16f)) {
                previous.setVisibility(View.GONE);
                params.height = 0;
                previous.setLayoutParams(params);
            }
        }
    }

    /**
     * Clears opaque backgrounds on the big panel containers only. Buttons and
     * small icon tiles are intentionally left alone.
     */
    private void clearLargePanelBackgrounds(View root, int depth) {
        if (root == null || depth > 2 || footer == null) {
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            boolean button = root.getClass().getName().contains("Button");
            // depth 0 is the panel itself: its background is the glass we just
            // installed, and clearing it here re-installed it every frame.
            if (depth > 0 && !button && group.getBackground() != null
                    && !com.wechatglass.liquid.LiquidPanelFactory
                            .isPanelGlass(group.getBackground())
                    && group.getWidth() > footer.getWidth() * 0.6f
                    && group.getHeight() > Ui.dp(activity, 60f)) {
                group.setBackground(null);
            }
            for (int i = 0; i < group.getChildCount(); i++) {
                clearLargePanelBackgrounds(group.getChildAt(i), depth + 1);
            }
        }
    }

    private void setupList() {
        // LauncherUI still contains the home conversation list behind the
        // embedded chat. Resolve the message list from the chat's own scroll
        // container first, never from the first RecyclerView in the decor.
        list = scrollLayout instanceof ViewGroup
                ? Ui.findByClassContains(scrollLayout, "RecyclerView") : null;
        if (list == null && contentFrame != null) {
            list = Ui.findByClassContains(contentFrame, "RecyclerView");
        }
        if (list == null) {
            list = Ui.findByClassContains(decor, "RecyclerView");
        }
        if (list == null) {
            return;
        }
        listBaseLeft = list.getPaddingLeft();
        listBaseTop = list.getPaddingTop();
        listBaseRight = list.getPaddingRight();
        listBaseBottom = list.getPaddingBottom();
        listBaseSaved = true;
        if (list instanceof ViewGroup) {
            ((ViewGroup) list).setClipToPadding(false);
        }
        list.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX,
                                       int oldScrollY) {
                if (renderer != null) {
                    renderer.requestUpdate();
                }
            }
        });
    }

    /**
     * Applies the actual edge-to-edge geometry. Idempotent; called from the
     * ticker as heights settle and from global layout.
     */
    private void applyEdgeLayout() {
        // tick: re-apply top offset (WeChat resets translation on its layout)
        syncTopBarOffset();
        watchInputFocus();
        ensureFooterGlass();
        if (renderer == null) {
            return;
        }
        // Re-apply after WeChat's own edge-to-edge reset.
        applyStatusBar();
        extendChatToBottom();
        reparentActionBar();
        if (verboseLogs() && actionBar != null
                && actionBar.getParent() instanceof ViewGroup) {
            ViewGroup pv = (ViewGroup) actionBar.getParent();
            StringBuilder sb = new StringBuilder("CO order parent=" + pv.getClass().getSimpleName());
            for (int i = 0; i < pv.getChildCount(); i++) {
                View c = pv.getChildAt(i);
                sb.append(' ').append(i).append(':').append(c.getClass().getSimpleName())
                  .append('@').append(c.getVisibility());
            }
            android.util.Log.i("WeChatGlass", sb.toString());
        }
        syncTopBarOffset();
        // WeChat's own bottom inset shrinks the chat container by the nav-bar
        // height. Stretch it back once per window size, not on every tick:
        // re-applying an absolute height every 600ms made WeChat's own layout
        // pass and ours fight each other, which read as the page jumping.
        int decorHeight = decor == null ? 0 : decor.getHeight();
        if (decorHeight > 0 && decorHeight != lastDecorHeight) {
            lastDecorHeight = decorHeight;
            scrollHeightDirty = true;
        }
        if (scrollHeightDirty && decorHeight > 0 && scrollLayout != null
                && scrollLayout.getHeight() > 0) {
            ViewGroup.LayoutParams scrollParams = scrollLayout.getLayoutParams();
            if (scrollParams != null && scrollParams.height != decorHeight) {
                scrollParams.height = decorHeight;
                scrollLayout.setLayoutParams(scrollParams);
            }
            scrollHeightDirty = false;
        }
        enableSupportActionBarOverlay();
        forceContentBehindTop();

        if (contentFrame != null && contentFrame.getParent() instanceof ViewGroup) {
            ViewGroup.LayoutParams params = contentFrame.getLayoutParams();
            if (params instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) params;
                if (lp.height != ViewGroup.LayoutParams.MATCH_PARENT
                        || lp.topMargin != 0 || lp.bottomMargin != 0) {
                    lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                    lp.topMargin = 0;
                    lp.bottomMargin = footerOriginalBottomMargin;
                    contentFrame.setLayoutParams(lp);
                }
            }
        }

        // While a panel (or its full-screen drawer) is open, WeChat owns the
        // footer layout. Our floating margins would fight the drag animation and
        // pin the drawer at the top, so neutralise them for the duration.
        boolean panelOpen = isPanelOpen();
        updateDrawerChrome(panelOpen);
        // Opening the panel means "I am about to reply / send a sticker", so the
        // conversation jumps to the newest message. Closing leaves the position
        // alone. Scrolling still moves older content under the floating panel.
        if (panelOpen && !lastPanelOpenState) {
            Log.i(TAG, "panel opened -> scrollToBottom");
            // Reserve exactly the panel height at the end of the list: at the
            // bottom the last message then rests on the panel's top edge, while
            // scrolling up still slides messages under the glass.
            int panelHeight = openPanelHeight();
            if (list != null && panelHeight > 0) {
                list.setPadding(list.getPaddingLeft(), list.getPaddingTop(),
                        list.getPaddingRight(),
                        listBaseBottom + panelHeight + Ui.dp(activity, 8f));
            }
            scrollListToBottom();
        }
        lastPanelOpenState = panelOpen;
        if (panelOpen != panelLayoutNeutralized) {
            panelLayoutNeutralized = panelOpen;
            lastFooterHeight = -1;
            if (panelOpen) {
                restoreFooterLayout();
                growPanelContent();
            } else {
                restorePanelContent();
            }
        }

        int footerHeight = footer == null ? 0 : footer.getHeight();
        int navInset = chatRootReachesBottom() ? navigationBarInset() : 0;
        if (!panelOpen && footerHeight > 0
                && (footerHeight != lastFooterHeight || navInset != lastNavInset)) {
            lastFooterHeight = footerHeight;
            lastNavInset = navInset;
            ViewGroup.LayoutParams params = footer.getLayoutParams();
            if (params instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) params;
                if (footerOriginalBottomMargin == Integer.MIN_VALUE) {
                    footerOriginalBottomMargin = lp.bottomMargin;
                }
                if (footerOriginalTopMargin == Integer.MIN_VALUE) {
                    footerOriginalTopMargin = lp.topMargin;
                }
                // ChatFooter contains a 400dp hidden panel (emoji/more). Keep
                // the original negative bottom margin so that panel stays
                // below the screen, and only lift the visible input row.
                int visibleHeight = footerHeight + footerOriginalBottomMargin;
                if (visibleHeight <= 0) {
                    visibleHeight = footerHeight;
                }
                lastVisibleFooterHeight = visibleHeight;
                // The chat now draws under the gesture bar, so the footer's
                // anchor moved down by the whole navigation inset. Lift it by
                // that inset to keep the input capsule above the gesture pill
                // (the 10dp side margins stay untouched).
                lp.topMargin = -(visibleHeight + navInset);
                lp.bottomMargin = footerOriginalBottomMargin;
                lp.leftMargin = Ui.dp(activity, 10f);
                lp.rightMargin = Ui.dp(activity, 10f);
                footer.setLayoutParams(lp);

                if (footer.getBackground() instanceof GlassBarDrawable) {
                    ((GlassBarDrawable) footer.getBackground()).setBottomInset(
                            footerGlassBottomInset(footerHeight, visibleHeight));
                }
            }
        }

        // WeChat resets these panel backgrounds when it opens the panel.
        if (footerBottom != null && footerBottom.getBackground() != null) {
            footerBottom.setBackground(null);
        }
        View emojiPanel = Ui.findByClassContains(footer, "EmojiPanelGroupView");
        if (emojiPanel != null && emojiPanel.getBackground() != null) {
            emojiPanel.setBackground(null);
        }
        View nestedBounce = Ui.findByClassContains(footer, "NestedBounceView");
        if (nestedBounce != null && nestedBounce.getBackground() != null) {
            nestedBounce.setBackground(null);
        }

        // When a panel is open WeChat slides the footer up and reveals it below
        // the input row. The panel carries its own liquid glass now, so the
        // footer's fill must stay behind the input row only: with the inset
        // dropped to 8dp it painted an opaque slab under the panel and the
        // panel's glass had nothing to show through.
        View smileyPanel = Ui.findByClassContains(footer, "SmileyPanelImpl");
        if (smileyPanel == null) {
            smileyPanel = Ui.findByClassContains(footer, "ChatFooterPanel");
        }
        // isShown() reports false for this panel even while it is painted (the
        // footer sits at a layout position off the bottom of the window and is
        // slid into view), so visibility has to be judged by flags and size.
        boolean plusOpen = isLaidOutVisible(resolveFooterPanel());
        // Temporary: log the real geometry every 1.5s so the capture size can be
        // derived from measurements instead of guesses.
        dumpChatLayout(smileyPanel);
        if (footer.getBackground() instanceof GlassBarDrawable) {
            GlassBarDrawable glass = (GlassBarDrawable) footer.getBackground();
            if (footerHeight > 0 && lastVisibleFooterHeight > 0) {
                glass.setBottomInset(
                        footerGlassBottomInset(footerHeight, lastVisibleFooterHeight));
            }
            if (plusOpen) {
                clearLargePanelBackgrounds(footerBottom, 0);
                clearLargePanelBackgrounds(footerPanel, 0);
            }
        }
        // The input row stays a full capsule even while a panel is open: the
        // panel is a separate card now, not the bottom half of this one.
        if (footerGlassAnchor != null
                && footerGlassAnchor.getBackground() instanceof GlassFooterDrawable) {
            // Single line: exact capsule (half of the single-line height).
            // Multi-line: keep that same corner radius, so the taller bar is a
            // rounded rectangle with the capsule's rounding.
            float r = inputCapsuleRadius > 0f ? inputCapsuleRadius
                    : (inputRow == null ? 0f : inputRow.getHeight() / 2f);
            ((GlassFooterDrawable) footerGlassAnchor.getBackground()).setRadii(r, r);
        }
        if (footerLiquid != null) {
            float r = inputCapsuleRadius > 0f ? inputCapsuleRadius
                    : (inputRow == null ? 0 : inputRow.getHeight() / 2f);
            com.wechatglass.liquid.LiquidPanelFactory.setCornerRadius(footerLiquid, r);
        }

        if (!panelOpen) {
            applyListPadding(lastVisibleFooterHeight > 0 ? lastVisibleFooterHeight : footerHeight);
            applyInputHeight();
        }
        scanPanels(true);
        styleEmojiPanel();
        styleFooterPanel();
        debugDumpIfRequested(smileyPanel);
    }

    private long lastLayoutDump;

    /**
     * One layout line while a panel is open: where the message list, the footer
     * and the panel really are, in screen pixels. Used to size the glass capture
     * without guessing.
     */
    private void dumpChatLayout(View panel) {
        if (!verboseLogs()) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastLayoutDump < 1500L) {
            return;
        }
        lastLayoutDump = now;
        StringBuilder sb = new StringBuilder("LAYOUT screen=")
                .append(decor == null ? 0 : decor.getHeight())
                .append(" visibleFooter=").append(lastVisibleFooterHeight)
                .append(" origBottomMargin=").append(footerOriginalBottomMargin);
        appendLayout(sb, "root", chatRoot);
        appendLayout(sb, "content", contentFrame);
        appendLayout(sb, "scroll", scrollLayout);
        appendLayout(sb, "chatContent", chatContentGroup);
        appendLayout(sb, "list", list);
        appendLayout(sb, "footer", footer);
        appendLayout(sb, "panelEmoji", panel);
        appendLayout(sb, "panelPlus", resolveFooterPanel());
        Log.i(TAG, sb.toString());
    }

    private static void appendLayout(StringBuilder sb, String name, View v) {
        sb.append(' ').append(name).append('=');
        if (v == null) {
            sb.append("null");
            return;
        }
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        sb.append(v.getClass().getSimpleName())
                .append(' ').append(v.getWidth()).append('x').append(v.getHeight())
                .append(" @").append(loc[0]).append(',').append(loc[1])
                .append(" top=").append(v.getTop())
                .append(" sy=").append(v.getScrollY())
                .append(" ty=").append(Math.round(v.getTranslationY()))
                .append(" pad=").append(v.getPaddingTop()).append('/').append(v.getPaddingBottom())
                .append(" vis=").append(v.getVisibility())
                .append(" a=").append(v.getAlpha());
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) lp;
            sb.append(" m=").append(m.topMargin).append('/').append(m.bottomMargin);
        }
    }

    private void debugDumpIfRequested(View emojiPanel) {
        // Debug tree dumps removed from shipped builds.
    }

    private static String prop(String key) {
        try {
            Object value = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            return value instanceof String ? (String) value : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /**
     * The "+"/鏇村 panel: same liquid glass as the emoji panel. It used to get a
     * {@link GlassBarDrawable}, which is flat, and it was only ever called from
     * nowhere, so the panel itself was transparent over the footer's opaque
     * fill 鈥?a white slab.
     */
    private void styleFooterPanel() {
        logPanelStyle("plus", footerPanel);
        watchPanel(resolveFooterPanel());
        ensurePanelGlass(footerPanel);
    }

    private void clearPanelBackgrounds(View root, int depth) {
        if (root == null || depth > 6) return;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            if (depth > 0 && !root.getClass().getName().contains("Image")) {
                group.setBackground(null);
            }
            for (int i = 0; i < group.getChildCount(); i++) {
                clearPanelBackgrounds(group.getChildAt(i), depth + 1);
            }
        }
    }

    /**
     * Gives the 绗戣劯/琛ㄦ儏 panel the same liquid glass as the top islands.
     *
     * <p>It used to get a {@link GlassBarDrawable}, which is the flat path:
     * {@code GlassRenderer.setGlassEnabled} pins {@code glass=false}, so that
     * drawable paints {@link #tint} 鈥?an opaque white 鈥?over the panel and over
     * whatever sat behind it. Nothing about that could ever blur.
     *
     * <p>The panel is <em>in</em> the footer, below the message list, so no chat
     * content is behind it. Its backdrop is the chat wallpaper: WeChat's
     * wallpaper {@code ImageView} is the sibling of the list inside
     * {@code ChattingContent} and covers the whole chat area, which is exactly
     * the container the pills sample. See {@code PanelGlassDrawable}.
     */
    private void dumpPanelChain(View panel, boolean open) {
        android.util.Log.i(TAG, "CB panel chain open=" + open
                + " panel=" + (panel == null ? "null" : panel.getClass().getSimpleName()));
        if (panel != null) {
            View v = panel;
            for (int i = 0; i < 9 && v != null; i++) {
                int[] loc = new int[2];
                v.getLocationOnScreen(loc);
                android.util.Log.i(TAG, "  chain[" + i + "] " + v.getClass().getSimpleName()
                        + " id=0x" + Integer.toHexString(v.getId())
                        + " top=" + v.getTop() + " left=" + v.getLeft()
                        + " y=" + v.getY() + " ty=" + v.getTranslationY()
                        + " size=" + v.getWidth() + "x" + v.getHeight()
                        + " vis=" + v.getVisibility() + " shown=" + v.isShown()
                        + " screen=" + loc[0] + "," + loc[1]
                        + " scrollY=" + v.getScrollY());
                ViewParent p = v.getParent();
                v = p instanceof View ? (View) p : null;
            }
        }
        int[] cl = new int[2];
        if (chatContentGroup != null) {
            chatContentGroup.getLocationOnScreen(cl);
            android.util.Log.i(TAG, "  backdrop " + chatContentGroup.getClass().getSimpleName()
                    + " screen=" + cl[0] + "," + cl[1]
                    + " size=" + chatContentGroup.getWidth() + "x"
                    + chatContentGroup.getHeight()
                    + " scrollY=" + chatContentGroup.getScrollY());
        }
        // Every view under the footer that is big enough to be a panel, so a
        // second (or third) panel instance cannot hide from the styling pass.
        dumpPanelCandidates(footer, 0);
    }

    private void dumpPanelCandidates(View view, int depth) {
        if (view == null || depth > 12) return;
        // debug.wxglass.panel.tree=1 lists every descendant, not just the ones
        // big enough to be a panel: the opaque layer that hides the panel glass
        // is usually one of the small containers in between.
        boolean tree = "1".equals(prop("debug.wxglass.panel.tree"));
        boolean interesting = tree || (view.getHeight() > Ui.dp(activity, 40f)
                && view.getWidth() > footer.getWidth() * 0.5f);
        if (interesting) {
            int[] loc = new int[2];
            view.getLocationOnScreen(loc);
            android.util.Log.i(TAG, "  cand[" + depth + "] "
                    + view.getClass().getSimpleName()
                    + " id=0x" + Integer.toHexString(view.getId())
                    + " size=" + view.getWidth() + "x" + view.getHeight()
                    + " screen=" + loc[0] + "," + loc[1]
                    + " vis=" + view.getVisibility() + " shown=" + view.isShown()
                    + " alpha=" + view.getAlpha()
                    + " bg=" + describeDrawable(view.getBackground())
                    + " fg=" + describeDrawable(view.getForeground()));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                dumpPanelCandidates(group.getChildAt(i), depth + 1);
            }
        }
    }

    /** Background/foreground descriptor: class plus the colour when it has one. */
    private static String describeDrawable(android.graphics.drawable.Drawable d) {
        if (d == null) {
            return "null";
        }
        String name = d.getClass().getSimpleName();
        try {
            if (d instanceof android.graphics.drawable.ColorDrawable) {
                return name + "#" + Integer.toHexString(
                        ((android.graphics.drawable.ColorDrawable) d).getColor());
            }
            if (d instanceof android.graphics.drawable.GradientDrawable) {
                return name + "#" + Integer.toHexString(
                        ((android.graphics.drawable.GradientDrawable) d).getColor()
                                .getDefaultColor());
            }
        } catch (Throwable ignored) {
        }
        return name;
    }

    /**
     * A panel is "open" when it is laid out with a size and not GONE/INVISIBLE.
     * {@code isShown()} cannot be used: WeChat keeps the footer at a layout
     * position below the window and slides it in, so isShown() reports false for
     * a panel that is plainly on screen 鈥?gating on it silently skipped the
     * glass pass and left the panel transparent after the first re-open.
     */
    private static boolean isLaidOutVisible(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE
                || view.getWidth() <= 0 || view.getHeight() <= 0
                || view.getParent() == null) {
            return false;
        }
        // Closed panels stay VISIBLE but are laid out below the window. Treat
        // them as open only when they actually intersect the screen; otherwise
        // every chat entry triggers a needless panel glass capture and scroll.
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        View root = view.getRootView();
        int rootHeight = root == null ? 0 : root.getHeight();
        if (rootHeight <= 0) {
            rootHeight = view.getResources().getDisplayMetrics().heightPixels;
        }
        return rootHeight <= 0
                || (location[1] < rootHeight && location[1] + view.getHeight() > 0);
    }

    /**
     * The "+" panel is inflated lazily (ViewStub) and re-created by WeChat, so a
     * cached reference can point at a view that is no longer in the tree 鈥?the
     * panel then silently stops being styled and renders transparent. Re-resolve
     * whenever the cached view is gone or detached.
     */
    private View resolveFooterPanel() {
        if (footer != null && (footerPanel == null
                || !footerPanel.isAttachedToWindow()
                || footerPanel.getParent() == null)) {
            View found = Ui.findByClassContains(footer, "AppPanel");
            if (found == null) {
                found = footer.findViewById(wid("bhm", ID_FOOTER_PANEL));
            }
            if (found != null && found != footerPanel) {
                footerPanel = found;
                android.util.Log.i(TAG, "footerPanel resolved "
                        + found.getClass().getName());
            }
        }
        return footerPanel;
    }

    private long lastPanelStyleLog;
    private long lastPanelScan;

    /**
     * Styles every panel instance in the footer, not just the first one found.
     *
     * <p>WeChat does not reuse a panel between opens: each open inflates a fresh
     * {@code AppPanel}/{@code SmileyPanelImpl}, and the previous one stays in the
     * tree (hidden). {@code Ui.findByClassContains} returns the first match, i.e.
     * permanently the stale instance, so only the first open of a session ever
     * showed glass. Walking the subtree and styling every instance fixes that,
     * whichever one WeChat decides to show.
     */
    private void scanPanels(boolean force) {
        if (footer == null) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (!force && now - lastPanelScan < 48L) {
            return;
        }
        lastPanelScan = now;
        scanPanels(footer, 0);
    }

    private void scanPanels(View view, int depth) {
        if (view == null || depth > 9) {
            return;
        }
        String name = view.getClass().getSimpleName();
        if (name.contains("AppPanel") || name.contains("SmileyPanelImpl")
                || name.contains("ChatFooterPanel")) {
            if (view.getWidth() > 0 && view.getHeight() > 0) {
                watchPanel(view);
                ensurePanelGlass(view);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                scanPanels(group.getChildAt(i), depth + 1);
            }
        }
    }
    private final java.util.HashSet<View> watchedPanels = new java.util.HashSet<>();

    /**
     * Puts the liquid glass on a panel, and keeps it there.
     *
     * <p>WeChat clears a panel's background itself and re-creates the panel view
     * outright between opens (the log shows a different identity hash each
     * time). A 600ms poll reliably misses the moment it is visible, which is
     * exactly the "first open is glass, second open is not" bug. A pre-draw
     * listener re-asserts the drawable on the frame the panel is about to be
     * painted, so whoever cleared it cannot win.
     */
    private void watchPanel(final View panel) {
        if (panel == null || watchedPanels.contains(panel)) {
            return;
        }
        watchedPanels.add(panel);
        // A layout listener, not a pre-draw one: ensurePanelGlass() sets a
        // background, which requests layout. Doing that inside the draw pass
        // stalls the next traversal, and the chat page then stops refreshing
        // altogether. onLayoutChange fires exactly when the panel is laid out or
        // becomes visible, which is when the glass has to be there.
        panel.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                ensurePanelGlass(v);
            }
        });
        android.util.Log.i(TAG, "watch panel " + panel.getClass().getSimpleName());
    }

    private boolean ensurePanelGlass(View panel) {
        if (!isLaidOutVisible(panel)) {
            // Remember that this object is off screen, so the next open counts
            // as a transition even when WeChat reuses the same instance.
            panelVisibleSeen.put(panel, Boolean.FALSE);
            return false;
        }
        float radius = Ui.dp(activity, 26f);
        // The panel is its own floating card: a 6dp gap above it separates it
        // from the input row. Sides stay flush with the footer margins.
        float gap = Ui.dp(activity, 6f);
        float side = 0f;
        boolean night = Ui.isNight(activity);
        android.graphics.drawable.Drawable bg = panel.getBackground();
        if (com.wechatglass.liquid.LiquidPanelFactory.isPanelGlass(bg)) {
            com.wechatglass.liquid.LiquidPanelFactory.setPanelRadii(bg, radius, radius);
            com.wechatglass.liquid.LiquidPanelFactory.setPanelInsets(bg, gap, side);
            com.wechatglass.liquid.LiquidPanelFactory.setPanelContent(bg, list);
            updatePanelCapture(panel);
            com.wechatglass.liquid.LiquidPanelFactory.setPanelTheme(bg, night);
            keepPanelPainting(panel, bg);
            return true;
        }
        android.graphics.drawable.Drawable glass =
                com.wechatglass.liquid.LiquidPanelFactory.createPanelGlass(
                        panel, chatContentGroup, night, radius, radius);
        if (glass == null) {
            return false;
        }
        com.wechatglass.liquid.LiquidPanelFactory.setPanelInsets(glass, gap, side);
        com.wechatglass.liquid.LiquidPanelFactory.setPanelContent(glass, list);
        updatePanelCapture(panel);
        panel.setBackground(glass);
        android.util.Log.i(TAG, "panel glass set on " + panel.getClass().getSimpleName()
                + "@" + Integer.toHexString(System.identityHashCode(panel))
                + " drawable@" + Integer.toHexString(System.identityHashCode(glass))
                + " h=" + panel.getHeight());
        keepPanelPainting(panel, glass);
        return true;
    }

    /**
     * Tapping the input box should land on the newest message. WeChat does
     * this itself in native code, but the edge-to-edge re-layout can swallow
     * the focus/keyboard event. Watch focus and the IME inset from the
     * existing tick instead of replacing the EditText's own listeners.
     */
    private void watchInputFocus() {
        if (footer == null || decor == null) {
            return;
        }
        View edit = findVisibleEditText(footer, 0);
        boolean focused = edit != null && edit.isFocused();
        int imeBottom = imeBottom();
        boolean imeVisible = imeBottom > 0;
        boolean justFocused = focused && !inputFocusWasFocused;
        boolean justOpened = focused && imeVisible && !lastImeVisible;
        if (justFocused || justOpened) {
            Log.i(TAG, "input focus/ime -> bottom focus=" + justFocused
                    + " ime=" + imeVisible + " h=" + imeBottom);
            scrollListToBottom();
            if (edit != null) {
                edit.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) {
                            scrollListToBottom();
                        }
                    }
                }, 320L);
                edit.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!destroyed) {
                            scrollListToBottom();
                        }
                    }
                }, 620L);
            }
        }
        inputFocusWasFocused = focused;
        lastImeVisible = imeVisible;
    }

    private int imeBottom() {
        if (decor == null) {
            return 0;
        }
        android.view.WindowInsets insets = decor.getRootWindowInsets();
        if (insets == null) {
            return 0;
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            return insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
        }
        // Pre-30 system insets also contain the navigation bar; the stable
        // inset is what remains when the IME is hidden.
        return Math.max(0, insets.getSystemWindowInsetBottom()
                - insets.getStableInsetBottom());
    }

    /** Scrolls the conversation to the newest message (used when a panel opens). */
    private void scrollListToBottom() {
        final View target = list;
        if (target == null) {
            Log.i(TAG, "scrollToBottom skip: list=null");
            return;
        }
        target.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    // Reflection only: the module's classloader cannot resolve
                    // androidx.recyclerview (it lives in WeChat's loader).
                    Class<?> cls = target.getClass();
                    if (cls.getName().contains("RecyclerView")) {
                        Object adapter = cls.getMethod("getAdapter").invoke(target);
                        int count = -1;
                        if (adapter != null) {
                            count = (Integer) adapter.getClass()
                                    .getMethod("getItemCount").invoke(adapter);
                        }
                        if (count > 0) {
                            Object lm = cls.getMethod("getLayoutManager").invoke(target);
                            boolean scrolled = false;
                            if (lm != null) {
                                try {
                                    lm.getClass()
                                            .getMethod("scrollToPositionWithOffset",
                                                    int.class, int.class)
                                            .invoke(lm, count - 1, 0);
                                    scrolled = true;
                                } catch (Throwable ignored) {
                                    try {
                                        lm.getClass()
                                                .getMethod("scrollToPosition", int.class)
                                                .invoke(lm, count - 1);
                                        scrolled = true;
                                    } catch (Throwable ignored2) {
                                    }
                                }
                            }
                            Log.i(TAG, "scrollToBottom rv count=" + count
                                    + " lm=" + (lm == null ? "null"
                                    : lm.getClass().getSimpleName())
                                    + " viaLm=" + scrolled);
                            if (!scrolled) {
                                cls.getMethod("scrollToPosition", int.class)
                                        .invoke(target, count - 1);
                            }
                            cls.getMethod("scrollBy", int.class, int.class)
                                    .invoke(target, 0, 200000);
                        }
                    } else if (target instanceof android.widget.ListView) {
                        android.widget.ListView lv = (android.widget.ListView) target;
                        android.widget.ListAdapter adapter = lv.getAdapter();
                        int count = adapter == null ? -1 : adapter.getCount();
                        if (count > 0) {
                            lv.setSelection(count - 1);
                        }
                        Log.i(TAG, "scrollToBottom lv count=" + count);
                    } else {
                        Log.i(TAG, "scrollToBottom unsupported " + cls.getName());
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "scrollToBottom failed", t);
                }
            }
        }, 120L);
    }

    /**
     * WeChat slides the message list up by the panel height when a panel opens.
     * This keeps the list visually in place by applying the exact inverse, frame
     * by frame — so the panel really floats above live messages instead of over
     * wallpaper, and nothing jumps when it opens or closes.
     */
    private void installListCounterShift() {
        if (list == null || decor == null) {
            return;
        }
        final View listView = list;
        decor.getViewTreeObserver().addOnPreDrawListener(
                new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        if (!attached) {
                            return true;
                        }
                        // Only compensate while a panel is actually open. The
                        // normal chat pull-down/overscroll also moves the list;
                        // counter-shifting there leaves it visibly stuck (the
                        // "swipe down won't rebound" bug).
                        if (!isPanelOpen()) {
                            if (listCounterShift != 0f) {
                                listView.setTranslationY(0f);
                                listCounterShift = 0f;
                                Log.i(TAG, "list counterShift reset (panel closed)");
                            }
                            return true;
                        }
                        int[] ll = new int[2];
                        listView.getLocationOnScreen(ll);
                        float current = listView.getTranslationY();
                        // Position without our own translation.
                        float base = ll[1] - current;
                        float target = base < -1f ? -base : 0f;
                        float screenH = decor.getHeight();
                        if (screenH > 0 && target > screenH) {
                            target = 0f;
                        }
                        if (Math.abs(target - current) > 0.5f) {
                            listView.setTranslationY(target);
                        }
                        listCounterShift = target;
                        return true;
                    }
                });
    }

    /** Height of whichever panel is open, 0 when none. */
    private int openPanelHeight() {
        if (footer == null) {
            return 0;
        }
        View emoji = Ui.findByClassContains(footer, "SmileyPanelImpl");
        if (isLaidOutVisible(emoji)) {
            return emoji.getHeight();
        }
        View plus = resolveFooterPanel();
        return isLaidOutVisible(plus) ? plus.getHeight() : 0;
    }

    /** True while the emoji or "+" panel (including its drawer) is open. */
    private boolean isPanelOpen() {
        if (footer == null) {
            return false;
        }
        return isLaidOutVisible(Ui.findByClassContains(footer, "SmileyPanelImpl"))
                || isLaidOutVisible(resolveFooterPanel());
    }

    /**
     * The full-screen sticker drawer covers the chat, so the floating top bar
     * (back / title / menu and their glass pills) is hidden while it is open.
     * Drawer mode is detected from the panel's own position: it reaches the
     * upper third of the screen, unlike the normal bottom sheet.
     */
    private void updateDrawerChrome(boolean panelOpen) {
        boolean drawer = false;
        if (panelOpen) {
            View panel = Ui.findByClassContains(footer, "SmileyPanelImpl");
            if (!isLaidOutVisible(panel)) {
                panel = resolveFooterPanel();
            }
            if (isLaidOutVisible(panel) && decor != null && decor.getHeight() > 0) {
                int[] loc = new int[2];
                panel.getLocationOnScreen(loc);
                drawer = loc[1] < decor.getHeight() * 0.35f;
            }
        }
        if (drawer == drawerChromeHidden) {
            return;
        }
        drawerChromeHidden = drawer;
        setTopChromeVisible(!drawer);
    }

    /** Shows or hides the three floating chips and the glass pills behind them. */
    private void setTopChromeVisible(boolean visible) {
        if (topGlassLayer != null) {
            topGlassLayer.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        View[] chips = {backChip, titleChip, menuChip};
        for (View chip : chips) {
            if (chip == null) {
                continue;
            }
            chip.setVisibility(visible ? View.VISIBLE : View.GONE);
            ViewParent parent = chip.getParent();
            if (parent instanceof ViewGroup) {
                ViewGroup host = (ViewGroup) parent;
                for (int i = 0; i < host.getChildCount(); i++) {
                    View child = host.getChildAt(i);
                    if (child.getTag() == chip) {
                        child.setVisibility(visible ? View.VISIBLE : View.GONE);
                    }
                }
            }
        }
    }

    /** Hands the footer's margins back to WeChat while a panel is open. */
    private void restoreFooterLayout() {
        if (footer == null) {
            return;
        }
        ViewGroup.LayoutParams params = footer.getLayoutParams();
        if (params instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) params;
            lp.topMargin = footerOriginalTopMargin == Integer.MIN_VALUE
                    ? 0 : footerOriginalTopMargin;
            // Keep the 10dp side gap even while WeChat owns the vertical layout:
            // otherwise the input row and panel run flush into the screen edges.
            lp.leftMargin = Ui.dp(activity, 10f);
            lp.rightMargin = Ui.dp(activity, 10f);
            if (footerOriginalBottomMargin != Integer.MIN_VALUE) {
                lp.bottomMargin = footerOriginalBottomMargin;
            }
            footer.setLayoutParams(lp);
        }
    }

    /**
     * The panel lifts the page and leaves its own strip of root background at the
     * bottom. Let the chat content grow to the screen bottom instead of painting a
     * colour over the gap: the wallpaper then covers it naturally.
     */
    private void growPanelContent() {
        if (panelContentGrown || chatContentGroup == null || decor == null) {
            return;
        }
        int screen = decor.getHeight();
        if (screen <= 0) {
            return;
        }
        panelContentGrown = true;
        chatContentGroup.setMinimumHeight(screen);
        chatContentGroup.requestLayout();
    }

    private void restorePanelContent() {
        if (!panelContentGrown || chatContentGroup == null) {
            return;
        }
        panelContentGrown = false;
        chatContentGroup.setMinimumHeight(0);
        chatContentGroup.requestLayout();
    }

    /**
     * Tells the panel glass which screen rectangle to sample. Called from the
     * 600ms ticket (and on layout); no per-frame tracking, so the rectangle only
     * changes a few times per second and the glass cannot flicker.
     */
    private void updatePanelCapture(View panel) {
        if (panel == null) {
            return;
        }
        android.graphics.drawable.Drawable bg = panel.getBackground();
        if (!com.wechatglass.liquid.LiquidPanelFactory.isPanelGlass(bg)) {
            return;
        }
        int[] pl = new int[2];
        panel.getLocationOnScreen(pl);
        int screenH = decor == null ? 0 : decor.getHeight();
        if (screenH > 0 && pl[1] > screenH * 3 / 4) {
            // Still parked below the screen while opening: keep the last rect.
            return;
        }
        int gapPx = Math.round(Ui.dp(activity, 6f));
        int capH = Math.max(1, panel.getHeight() - gapPx);
        com.wechatglass.liquid.LiquidPanelFactory.setPanelCaptureRect(
                bg, pl[0], pl[1] + gapPx,
                Math.max(1, panel.getWidth()),
                capH);
    }

    /**
     * Asks the open panel to repaint, from the 600ms tick — not from a layout
     * callback. Invalidating inside onLayoutChange re-enters layout and freezes
     * the panel's drag gesture (the drawer sticks at the top).
     */
    private void nudgeOpenPanel() {
        if (footer == null) {
            return;
        }
        View emoji = Ui.findByClassContains(footer, "SmileyPanelImpl");
        if (isLaidOutVisible(emoji)) {
            com.wechatglass.liquid.LiquidPanelFactory
                    .invalidatePanelCapture(emoji.getBackground());
            emoji.postInvalidateOnAnimation();
            return;
        }
        View plus = resolveFooterPanel();
        if (isLaidOutVisible(plus)) {
            com.wechatglass.liquid.LiquidPanelFactory
                    .invalidatePanelCapture(plus.getBackground());
            plus.postInvalidateOnAnimation();
        }
    }

    /** Rate limit for the repaint watchdog's log line. */
    private long lastPanelPaintLog;
    /** Per-object visibility memory: WeChat hands us a fresh panel per open. */
    private final java.util.WeakHashMap<View, Boolean> panelVisibleSeen =
            new java.util.WeakHashMap<>();

    /**
     * Re-renders a panel the moment it becomes visible.
     *
     * <p>WeChat slides the footer up over a cached layer: the panel is drawn
     * during that slide, and afterwards the subtree stops being painted, so a
     * background applied after that first frame never reaches the screen. That
     * is the "glass on the first open only" bug, and it is object-based on
     * purpose 鈥?no class name is involved.
     *
     * <p>Only the open transition forces the pass. An idle watchdog was tried
     * and rejected: waiting for the drawable to go quiet delayed the glass by
     * up to 1.5s, which is plainly visible during the slide-in.
     */
    private void keepPanelPainting(View panel, android.graphics.drawable.Drawable bg) {
        Boolean seen = panelVisibleSeen.put(panel, Boolean.TRUE);
        if (seen != null && seen.booleanValue()) {
            return; // already visible last tick: nothing to repair
        }
        panel.invalidate();
        ViewParent parent = panel.getParent();
        if (parent instanceof View) {
            ((View) parent).invalidate();
            ViewParent up = ((View) parent).getParent();
            if (up instanceof View) {
                ((View) up).invalidate();
            }
        }
        // The capture may predate the current page content, so re-sample too.
        com.wechatglass.liquid.LiquidPanelFactory.invalidatePanelCapture(bg);
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastPanelPaintLog > 2000L) {
            lastPanelPaintLog = now;
            Log.i(TAG, "panel repaint on open, target@"
                    + Integer.toHexString(System.identityHashCode(panel)));
        }
    }

    /** Rate-limited state line so a panel that stops being styled is visible. */
    private void logPanelStyle(String tag, View panel) {
        // Diagnostics removed from shipped builds.
    }

    private void styleEmojiPanel() {
        if (footer == null) return;
        View panel = Ui.findByClassContains(footer, "SmileyPanelImpl");
        if (panel == null) {
            panel = Ui.findByClassContains(footer, "ChatFooterPanel");
        }
        logPanelStyle("emoji", panel);
        float radius = Ui.dp(activity, 26f);
        boolean open = isLaidOutVisible(panel);
        if (open != panelWasOpen) {
            panelWasOpen = open;
            android.util.Log.i(TAG, "CB panel open=" + open
                    + " cls=" + (panel == null ? "null" : panel.getClass().getSimpleName())
                    + " size=" + (panel == null ? 0 : panel.getWidth()) + "x"
                    + (panel == null ? 0 : panel.getHeight())
                    + " bg=" + (panel == null ? "null" : String.valueOf(panel.getBackground()))
                    + " backdrop=" + (chatContentGroup == null ? "null"
                    : chatContentGroup.getClass().getSimpleName())
                    + " night=" + Ui.isNight(activity));
            dumpPanelChain(panel, open);
        }
        if (panel == null || !open) {
            if (footer.getBackground() instanceof GlassBarDrawable) {
                ((GlassBarDrawable) footer.getBackground()).setRadii(radius, radius);
            }
            return;
        }
        watchPanel(panel);
        ensurePanelGlass(panel);
        if (footer.getBackground() instanceof GlassBarDrawable) {
            ((GlassBarDrawable) footer.getBackground()).setRadii(radius, radius);
        }
        clearEmojiBackgrounds(panel, 0);
        View tabBar = Ui.findByClassContains(panel, "RecyclerView");
        if (tabBar != null) {
            tabBar.setBackground(null);
        }
        View nested = Ui.findByClassContains(panel, "NestedBounceView");
        if (nested != null) {
            nested.setBackground(null);
        }
        View emojiGrid = Ui.findByClassContains(panel, "EmojiPanelGroupView");
        if (emojiGrid != null) {
            emojiGrid.setBackground(null);
            ChatBubbleStyler.roundStickerPanel(emojiGrid, activity);
        }
    }

    private void clearEmojiBackgrounds(View root, int depth) {
        if (root == null || depth > 6) return;
        if (depth > 0 && !root.getClass().getName().contains("Image")) {
            root.setBackground(null);
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearEmojiBackgrounds(group.getChildAt(i), depth + 1);
            }
        }
    }

    private static View findVisibleEditText(View view, int depth) {
        if (view == null || depth > 20) {
            return null;
        }
        if (view instanceof android.widget.EditText && view.isShown()
                && view.getWidth() > 0) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findVisibleEditText(group.getChildAt(i), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void applyInputHeight() {
        if (footer == null) return;
        View input = footer.findViewById(wid("bke", 0x7f0a0f81));
        View editView = findVisibleEditText(footer, 0);
        if (editView == null) return;
        // The input wrapper's resource id/name changed in WeChat 8.0.81. If the
        // id lookup did not land on an ancestor of the real EditText, use the
        // EditText's own parent (the edit capsule) — that is the view the old
        // id used to address.
        if (!(input instanceof ViewGroup) || !isDescendant(editView, input)) {
            input = editView.getParent() instanceof View
                    ? (View) editView.getParent() : null;
        }
        if (input == null || !input.isShown() || input.getHeight() == 0) return;
        android.widget.EditText edit = (android.widget.EditText) editView;
        View editCapsule = editView.getParent() instanceof View
                ? (View) editView.getParent() : null;
        int lines = Math.max(1, edit.getLineCount());
        int content = Math.max(1, edit.getLineHeight()) * lines;
        int minHeight = Ui.dp(activity, INPUT_MIN_HEIGHT_DP);
        int pad = Ui.dp(activity, INPUT_VERTICAL_PAD_DP);
        int target = Math.max(minHeight, content + pad);
        int extra = Math.max(0, target - content);
        int top = extra / 2;
        int bottom = extra - top;
        if (lines <= 1 && inputRow != null && inputRow.getHeight() > 0) {
            inputCapsuleRadius = inputRow.getHeight() / 2f;
        }
        // TextView's min-height and View's minimum-height are separate
        // constraints in WeChat's MMFlexEditText hierarchy. The XML sets
        // android:minHeight=40dp on both the inner EditText and its outer
        // FrameLayout; lowering only EditText#setMinHeight leaves the outer
        // 40dp floor in place, so the visible capsule never gets shorter.
        if (edit.getMinHeight() != target) edit.setMinHeight(target);
        if (edit.getMinimumHeight() != target) edit.setMinimumHeight(target);
        if (editCapsule != null && editCapsule.getMinimumHeight() != target) {
            editCapsule.setMinimumHeight(target);
        }
        if (edit.getPaddingTop() != top || edit.getPaddingBottom() != bottom) {
            edit.setPadding(edit.getPaddingLeft(), top, edit.getPaddingRight(), bottom);
        }
        // Do not force the wrapper/parent heights: 8.0.81's input background
        // has its own insets, and overriding its container height squashes that
        // tint layer. Letting the EditText's minHeight/padding drive a natural
        // wrap_content height shortens the input without deforming the box; it
        // also lets multi-line text grow the whole row (and the glass) cleanly.
        if (HookConfig.debugModeEnabled(activity)) {
            String diag = "input height adjust"
                    + " lines=" + lines
                    + " lineH=" + edit.getLineHeight()
                    + " content=" + content
                    + " target=" + target
                    + " editMinH=" + edit.getMinHeight()
                    + " editViewMinH=" + edit.getMinimumHeight()
                    + " actualH=" + edit.getHeight()
                    + " pad=" + top + "/" + bottom
                    + " rowH=" + (inputRow == null ? -1 : inputRow.getHeight())
                    + " inputH=" + input.getHeight()
                    + " inputMinH=" + input.getMinimumHeight()
                    + " capsuleH=" + (editCapsule == null ? -1 : editCapsule.getHeight())
                    + " capsuleMinH=" + (editCapsule == null
                            ? -1 : editCapsule.getMinimumHeight());
            if (!diag.equals(lastInputHeightLog)) {
                lastInputHeightLog = diag;
                Log.i(TAG, diag);
            }
        }
    }

    /**
     * Height of the navigation bar / gesture area. With the window now truly
     * edge-to-edge this is the strip the footer has to be lifted by, and the
     * area the chat wallpaper is allowed to paint behind.
     */
    private int navigationBarInset() {
        if (decor == null) {
            return 0;
        }
        android.view.WindowInsets insets = decor.getRootWindowInsets();
        if (insets == null) {
            return 0;
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            return insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
        }
        return insets.getSystemWindowInsetBottom();
    }

    /**
     * Height the footer's own glass sheet should paint. Use the real visible
     * input row, not footerHeight + negative bottom margin: on 8.0.81 those
     * differ by ~38px, which left a flat tint band sticking out below the
     * input capsule.
     */
    private int footerGlassBottomInset(int footerHeight, int fallbackVisible) {
        int row = inputRow != null ? inputRow.getHeight() : 0;
        if (row <= 0) {
            row = Math.max(0, fallbackVisible - Ui.dp(activity, 8f));
        }
        return Math.max(0, footerHeight - row);
    }

    private void applyListPadding(int footerHeight) {        if (list == null || !listBaseSaved) {
            return;
        }
        int actionBarHeight = actionBar == null ? 0 : actionBar.getHeight();
        // With the chat root reaching the status bar, the list needs the status
        // inset itself. Subtract whatever padding the root still carries so the
        // compensated position is the same during the hand-off frame.
        int rootPadTop = chatRoot == null ? 0 : chatRoot.getPaddingTop();
        int statusTop = Math.max(0, Ui.statusBarHeight(decor) - rootPadTop);
        int topPad = actionBarHeight + Ui.dp(activity, 6f) + statusTop;
        int navInset = chatRootReachesBottom() ? navigationBarInset() : 0;
        int bottomPad = Math.max(0, footerHeight) + navInset
                + Ui.dp(activity, 14f);
        int expectedTop = listBaseTop + topPad;
        int expectedBottom = listBaseBottom + bottomPad;
        if (list.getPaddingTop() == expectedTop
                && list.getPaddingBottom() == expectedBottom
                && list.getPaddingLeft() == listBaseLeft
                && list.getPaddingRight() == listBaseRight) {
            return;
        }
        appliedTopPad = topPad;
        appliedBottomPad = bottomPad;
        list.setPadding(listBaseLeft, expectedTop, listBaseRight, expectedBottom);
    }

    private void updateTopGeometry() {
        if (!attached || actionBar == null || actionBar.getWidth() <= 0
                || actionBar.getHeight() <= 0) {
            return;
        }
        // The chips are laid out in the ActionBar's local coordinates, but the
        // status-bar clamp below compares against screen coordinates. If a
        // layout pass runs while WeChat has briefly zeroed our translation
        // (AOSP), the bar reads as y=0 and the chips get an extra status-bar
        // offset — the "glass one bar too low" bug. Re-sync first so the clamp
        // always sees the bar's final screen position.
        syncTopBarOffset();
        int abWidth = actionBar.getWidth();
        int abHeight = actionBar.getHeight();
        int chipHeight = Ui.dp(activity, 44f);
        int padLeft = actionBar.getPaddingLeft();
        int padTop = actionBar.getPaddingTop();

        int[] abLoc = new int[2];
        int[] childLoc = new int[2];
        actionBar.getLocationOnScreen(abLoc);

        int contentTop = Ui.dp(activity, 4f);
        if (backView != null && backView.getHeight() > 0) {
            backView.getLocationOnScreen(childLoc);
            int backTop = childLoc[1] - abLoc[1] - padTop;
            contentTop = backTop + (backView.getHeight() - chipHeight) / 2;
        }
        // If the window is already drawing behind the status bar, keep the
        // islands below it; if WeChat already insets the ActionBar, this is 0.
        int minTopForStatus = Math.max(0, Ui.statusBarHeight(decor)
                + Ui.dp(activity, 4f) - abLoc[1]);
        int top = Math.max(contentTop, minTopForStatus);
        // Do not clamp the floating bar back into the status bar when the
        // ActionBar itself is shorter than status + chip.        

        int backX;
        if (backView != null && backView.getWidth() > 0) {
            backView.getLocationOnScreen(childLoc);
            backX = childLoc[0] - abLoc[0] - padLeft
                    + backView.getWidth() / 2 - chipHeight / 2;
        } else {
            backX = Ui.dp(activity, 8f);
        }
        backX = clamp(backX, Ui.dp(activity, 4f), abWidth - chipHeight - Ui.dp(activity, 4f));

        int titleX;
        int titleW;
        if (titleView != null && titleView.getWidth() > 0) {
            titleView.getLocationOnScreen(childLoc);
            int rawX = childLoc[0] - abLoc[0] - padLeft;
            int rawW = titleView.getWidth();
            titleW = Math.max(Ui.dp(activity, 120f), rawW + Ui.dp(activity, 28f));
            titleX = rawX + rawW / 2 - titleW / 2;
        } else {
            titleW = Math.min(Ui.dp(activity, 220f), abWidth - Ui.dp(activity, 120f));
            titleX = (abWidth - titleW) / 2;
        }
        titleX = clamp(titleX, backX + chipHeight + Ui.dp(activity, 4f),
                abWidth - titleW - Ui.dp(activity, 4f));

        int menuX;
        int menuW;
        if (menuView != null && menuView.getWidth() > 0) {
            menuView.getLocationOnScreen(childLoc);
            int rawX = childLoc[0] - abLoc[0] - padLeft;
            // The menu's touch target grew in 8.0.81 (it is wider than the
            // visible three-dot icon), so matching its width made the chip look
            // stretched. Keep the same 44dp circle as the back/menu chips and
            // centre it over the native icon.
            menuW = chipHeight;
            menuX = rawX + Math.max(0, (menuView.getWidth() - menuW) / 2);
        } else {
            menuW = chipHeight;
            menuX = abWidth - menuW - Ui.dp(activity, 8f);
        }
        menuX = clamp(menuX, titleX + titleW + Ui.dp(activity, 4f),
                abWidth - menuW - Ui.dp(activity, 4f));

        int maxTitleW = menuX - Ui.dp(activity, 4f) - titleX;
        if (titleW > maxTitleW) {
            titleW = Math.max(Ui.dp(activity, 90f), maxTitleW);
        }
        if (titleX + titleW > abWidth - Ui.dp(activity, 4f)) {
            titleX = Math.max(Ui.dp(activity, 4f), abWidth - Ui.dp(activity, 4f) - titleW);
        }

        applyChip(backChip, backX, top, chipHeight, chipHeight, chipHeight / 2f);
        applyChip(titleChip, titleX, top, titleW, chipHeight, Ui.dp(activity, 22f));
        applyChip(menuChip, menuX, top, menuW, chipHeight, chipHeight / 2f);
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
        chip.setGlass(radius, chipTint, chipBorder);
    }

    /**
     * Solid-to-transparent status-bar gradient (white in light mode, black in
     * dark). Inserted before the floating top bar so chips stay on top.
     */
    private void ensureStatusScrim() {
        if (statusScrim != null || decor == null) {
            return;
        }
        boolean night = Ui.isNight(activity);
        int height = Ui.statusBarHeight(decor) + Ui.dp(activity, 8f);
        View scrim = new View(activity);
        scrim.setClickable(false);
        scrim.setFocusable(false);
        scrim.setBackground(new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                night
                        ? new int[]{0xFF000000, 0xF2000000, 0x00000000}
                        : new int[]{0xFFFFFFFF, 0xF2FFFFFF, 0x00FFFFFF}));
        int status = Ui.statusBarHeight(decor);
        // Covers only the status bar (plus a short fade), drawn as the top
        // child of the window: inside the ActionBar it sat under rows that
        // draw outside their bounds (unclipped media, animated stickers), so
        // messages still showed through behind the clock.
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                status + Ui.dp(activity, 6f), Gravity.TOP);
        // WeChat's SwipeBackLayout is raised in Z, which draws the whole chat
        // above any later sibling; lift the scrim above it (no outline, so no
        // shadow is cast).
        scrim.setOutlineProvider(null);
        scrim.setTranslationZ(Ui.dp(activity, 64f));
        if (decor instanceof ViewGroup) {
            ((ViewGroup) decor).addView(scrim, lp);
        } else {
            return;
        }
        statusScrim = scrim;
    }

    private void destroy() {
        attached = false;
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        removeInstallRetry();
        if (globalLayoutListener != null && decor != null) {
            decor.getViewTreeObserver().removeOnGlobalLayoutListener(globalLayoutListener);
            globalLayoutListener = null;
        }
        if (scrollListener != null && scrollLayout != null) {
            scrollLayout.getViewTreeObserver().removeOnScrollChangedListener(scrollListener);
            scrollListener = null;
        }
        if (statusScrim != null && statusScrim.getParent() instanceof ViewGroup) {
            ((ViewGroup) statusScrim.getParent()).removeView(statusScrim);
        }
        statusScrim = null;
        removeFromParent(topProgressiveBlur);
        topProgressiveBlur = null;
        removeFromParent(bottomProgressiveBlur);
        bottomProgressiveBlur = null;
        removeFromParent(topGlassLayer);
        topGlassLayer = null;
        removeFromParent(footerLiquid);
        footerLiquid = null;
        footerLiquidBackdrop = null;
        footerGlassAnchor = null;
        footerQuoteRows.clear();
        footerQuoteLogged = false;
        if (list != null && listBaseSaved) {
            list.setPadding(listBaseLeft, listBaseTop, listBaseRight, listBaseBottom);
        }
        if (renderer != null) {
            renderer.destroy();
            renderer = null;
        }
        if (actionBar instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) actionBar;
            // Liquid pills are tagged with their chip object; sweep them and
            // any other glass child so a reused ActionBar never keeps a
            // previous chat's glass layer (the "double top bar" on re-entry).
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = group.getChildAt(i);
                if (child.getTag() instanceof GlassChipView
                        || child.getClass().getName().startsWith("com.wechatglass.liquid")) {
                    group.removeViewAt(i);
                }
            }
            if (backChip != null) {
                group.removeView(backChip);
            }
            if (titleChip != null) {
                group.removeView(titleChip);
            }
            if (menuChip != null) {
                group.removeView(menuChip);
            }
        }
        restoreActionBarParent();
    }

    private static void removeFromParent(View view) {
        if (view != null && view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
    }

    /** Put the chat ActionBar back where WeChat had it before we reparented it. */
    private void restoreActionBarParent() {
        if (actionBar == null || actionBarOriginalParent == null) {
            return;
        }
        if (actionBar.getParent() == actionBarOriginalParent) {
            actionBarOriginalParent = null;
            return;
        }
        ViewParent current = actionBar.getParent();
        if (current instanceof ViewGroup) {
            ((ViewGroup) current).removeView(actionBar);
        }
        ViewGroup.LayoutParams lp = actionBarOriginalParams;
        int index = actionBarOriginalIndex;
        try {
            if (lp != null && index >= 0) {
                actionBarOriginalParent.addView(actionBar, index, lp);
            } else if (lp != null) {
                actionBarOriginalParent.addView(actionBar, lp);
            } else if (index >= 0) {
                actionBarOriginalParent.addView(actionBar, index);
            } else {
                actionBarOriginalParent.addView(actionBar);
            }
        } catch (Throwable throwable) {
            Log.w(TAG, "restore actionbar failed", throwable);
        }
        actionBarOriginalParent = null;
        actionBarOriginalParams = null;
        actionBarOriginalIndex = -1;
    }

    private void dumpTree(View view, int depth) {
        if (view == null || depth > 40) {
            return;
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < depth; i++) {
            builder.append("  ");
        }
        builder.append(view.getClass().getName());
        int id = view.getId();
        if (id != View.NO_ID) {
            builder.append(" id=0x").append(Integer.toHexString(id));
        }
        builder.append(" ").append(view.getLeft()).append(',').append(view.getTop())
                .append(',').append(view.getRight()).append(',').append(view.getBottom());
        builder.append(" vis=").append(view.getVisibility());
        builder.append(" a=").append(view.getAlpha());
        builder.append(" ty=").append(view.getTranslationY());
        if (view.getBackground() != null) {
            builder.append(" bg=").append(view.getBackground().getClass().getSimpleName());
        }
        Log.i(TAG, builder.toString());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                dumpTree(group.getChildAt(i), depth + 1);
            }
        }
    }

    private static int clamp(int value, int min, int max) {
        if (max < min) {
            return min;
        }
        return Math.max(min, Math.min(value, max));
    }
}

