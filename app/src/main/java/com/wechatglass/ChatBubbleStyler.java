package com.wechatglass;

import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import com.wechatglass.m3.M3ColorScheme;
import com.wechatglass.m3.M3Shape;
import com.wechatglass.m3.M3Theme;
import com.wechatglass.m3.M3Type;

import java.util.ArrayList;
import java.lang.reflect.Array;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Styles only real chat-message items.
 *
 * <p>ChattingItemContainer gives the inflated message layout the id
 * 0x7f0a0f8a (R.id.bkj); the text inside is bkl. bkj itself is added with
 * MATCH_PARENT, so the bubble is applied to the tight parent of bkl instead.
 */
final class ChatBubbleStyler {

    private static final int ID_BKJ = 0x7f0a0f8a;
    private static final int ID_BKL = 0x7f0a0f8d;
    /** R.id.brc: the group-chat sender nickname above the message bubble. */
    private static final int ID_SENDER_NAME = 0x7f0a10df;
    /** R.id.brp: the voice bubble TextView in layouts vv/xe. */
    private static final int ID_VOICE_BUBBLE = 0x7f0a10f2;

    private static final WeakHashMap<android.app.Activity, Session> SESSIONS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, BubbleDrawable> APPLIED =
            new WeakHashMap<>();
    private static final WeakHashMap<View, ViewState> ORIGINAL = new WeakHashMap<>();
    private static final WeakHashMap<ViewGroup, Boolean> DECORATED =
            new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> ROUNDED_STICKERS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, android.view.ViewOutlineProvider>
            STICKER_OUTLINES = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> AVATAR_CHAIN_LOGGED =
            new WeakHashMap<>();
    private static final WeakHashMap<View, String> DIAGNOSTIC_SNAPSHOTS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, String> APPLIED_DIAGNOSTICS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> VOICE_CHROME_LOGGED =
            new WeakHashMap<>();
    private static final WeakHashMap<View, String> MEDIA_TREE_DUMPED =
            new WeakHashMap<>();
    private static final WeakHashMap<View,
            android.view.ViewTreeObserver.OnPreDrawListener> VOICE_PREDRAW =
            new WeakHashMap<>();
    private static final WeakHashMap<View, String> STYLE_SIGNATURES =
            new WeakHashMap<>();
    private static volatile boolean cachedRoundAvatarEnabled;
    private static volatile boolean cachedMediaBubbleEnabled;
    private static volatile boolean verboseDiagnostics;
    private static volatile int styleConfigEpoch;
    private static volatile String styleConfigSignature = "";
    private static final java.util.concurrent.atomic.AtomicBoolean CONFIG_LISTENER =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final WeakHashMap<View, TextView> MESSAGE_TIME_LABELS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, ViewGroup> MESSAGE_TIME_HOSTS =
            new WeakHashMap<>();
    private static final WeakHashMap<View, MessageTimePadding> MESSAGE_TIME_PADDING =
            new WeakHashMap<>();
    private static final WeakHashMap<View, CachedMessageTime> MESSAGE_TIME_CACHE =
            new WeakHashMap<>();
    private static final WeakHashMap<View, String> MESSAGE_TIME_SOURCES =
            new WeakHashMap<>();
    private static final WeakHashMap<View, String> TIME_DIAGNOSTICS =
            new WeakHashMap<>();
    private static final WeakHashMap<TextView, Integer> MESSAGE_TIME_BG =
            new WeakHashMap<>();
    private static final int MAX_DIAGNOSTIC_ITEMS = 48;
    private static final int MAX_DIAGNOSTIC_VIEWS = 32;
    private static final int MAX_DIAGNOSTIC_CANDIDATES = 12;
    private static int avatarChainDiag;
    private static final android.view.ViewOutlineProvider CIRCLE_OUTLINE =
            new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(View view, android.graphics.Outline outline) {
                    outline.setOval(0, 0, view.getWidth(), view.getHeight());
                }
            };
    private static volatile boolean active;
    /** Whether the bubble draws a tail; refreshed with the 600ms poller. */
    private static volatile boolean bubbleTail;
    /** Force message text white; off leaves WeChat's native colour untouched. */
    private static volatile boolean forceWhiteText;
    private static volatile boolean redPacketIconOn;
    private static volatile boolean bubbleGlass;
    private static volatile boolean bubbleGlassTint;
    /** Skip the glass bubble's 1dp rim; read on every glass draw. */
    private static volatile boolean bubbleNoRim;
    private static volatile int bubbleGlassTintColor = 0xFF07C160;
    private static volatile boolean stickerRoundOn;
    private static volatile boolean bubbleStyleOn;
    private static volatile int bubbleColorValue = 0xFF07C160;


    /**
     * Background drawables are baked into the row's display list, so a scrolled
     * bubble would keep the wallpaper crop from where it was first drawn.
     * Invalidate from scroll/layout events instead of a permanent 16ms loop.
     */
    private static void ensureGlassLoop(View any) {
        if (any != null) {
            invalidateAppliedBubbles();
        }
    }

    private static void invalidateAppliedBubbles() {
        if (!bubbleGlass) {
            return;
        }
        for (View view : APPLIED.keySet()) {
            if (view != null) {
                view.invalidate();
            }
        }
    }
    private static final java.util.WeakHashMap<View, Boolean> PAG_HIDDEN =
            new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<android.widget.ImageView,
            android.graphics.drawable.Drawable> ICON_ORIGINAL = new java.util.WeakHashMap<>();
    private static final java.util.WeakHashMap<View, Integer> TEXT_ORIGINAL =
            new java.util.WeakHashMap<>();
    private static int diagnosticItemsLogged;
    // The 600ms poller asks for the switch once per visible row; the hook side
    // may have to fall back to XSharedPreferences (file IO) when the broadcast
    // never arrived, so the answer is cached for a second.
    private static boolean messageTimeSwitchOn;
    private static long messageTimeSwitchCheckedAt;

    private static final class Session {
        final android.app.Activity activity;
        final android.os.Handler handler = new android.os.Handler(
                android.os.Looper.getMainLooper());
        Runnable poller;
        boolean enabled;
        ViewGroup list;
        View decor;
        final WeakHashMap<View, Boolean> dirtyRows = new WeakHashMap<>();
        final WeakHashMap<View, Boolean> forcedRows = new WeakHashMap<>();
        final WeakHashMap<View, Boolean> pendingRows = new WeakHashMap<>();
        View.OnLayoutChangeListener listLayoutListener;
        Object childListenerProxy;
        Class<?> childListenerInterface;
        Object scrollListenerProxy;
        Class<?> scrollListenerInterface;
        ViewTreeObserver.OnPreDrawListener preDraw;
        ViewTreeObserver.OnGlobalLayoutListener globalLayout;
        ViewTreeObserver.OnScrollChangedListener scrollChanged;
        int lastFirst = Integer.MIN_VALUE;
        int lastLast = Integer.MIN_VALUE;
        long eventsEnqueued;
        long eventsForced;
        long eventsSoft;
        long eventsFromBind;
        long eventsConsumed;
        long eventsFailed;
        long eventsDropped;
        long eventsPending;
        long eventsAttached;
        long scrollMarks;
        long resyncs;

        Session(android.app.Activity activity) {
            this.activity = activity;
        }
    }

    private static final class CachedMessageTime {
        int bindingSignature;
        long scannedAt;
        long millis;
        String path = "-";
        int objectsVisited;
        final ArrayList<String> modelPaths = new ArrayList<>();
        final ArrayList<String> timeFields = new ArrayList<>();
    }

    private static final class MessageTimePadding {
        final int left;
        final int top;
        final int right;
        final int bottom;
        int extraTop;
        int extraBottom;

        MessageTimePadding(View view) {
            left = view.getPaddingLeft();
            top = view.getPaddingTop();
            right = view.getPaddingRight();
            bottom = view.getPaddingBottom();
        }
    }

    private static final class ViewState {
        final android.graphics.drawable.Drawable background;
        final android.content.res.ColorStateList backgroundTint;
        final android.graphics.PorterDuff.Mode backgroundTintMode;
        final android.graphics.drawable.Drawable foreground;
        final int visibility;
        final int paddingLeft;
        final int paddingTop;
        final int paddingRight;
        final int paddingBottom;
        final int paddingStart;
        final int paddingEnd;
        final boolean paddingRelative;
        final boolean clipToOutline;
        final android.view.ViewOutlineProvider outlineProvider;
        final boolean clipChildren;
        final android.graphics.drawable.Drawable imageDrawable;
        final android.content.res.ColorStateList textColors;
        final float textSize;
        final float letterSpacing;
        final float lineSpacingExtra;
        final float lineSpacingMultiplier;
        final boolean includeFontPadding;
        final android.graphics.Typeface typeface;
        final Integer reflectedTextColor;

        ViewState(View view) {
            background = view.getBackground();
            backgroundTint = android.os.Build.VERSION.SDK_INT >= 21
                    ? view.getBackgroundTintList() : null;
            backgroundTintMode = android.os.Build.VERSION.SDK_INT >= 21
                    ? view.getBackgroundTintMode() : null;
            foreground = android.os.Build.VERSION.SDK_INT >= 23
                    ? view.getForeground() : null;
            visibility = view.getVisibility();
            paddingLeft = view.getPaddingLeft();
            paddingTop = view.getPaddingTop();
            paddingRight = view.getPaddingRight();
            paddingBottom = view.getPaddingBottom();
            paddingStart = view.getPaddingStart();
            paddingEnd = view.getPaddingEnd();
            paddingRelative = view.isPaddingRelative();
            clipToOutline = view.getClipToOutline();
            outlineProvider = view.getOutlineProvider();
            clipChildren = view instanceof ViewGroup
                    && ((ViewGroup) view).getClipChildren();
            imageDrawable = view instanceof android.widget.ImageView
                    ? ((android.widget.ImageView) view).getDrawable() : null;
            if (view instanceof TextView) {
                TextView text = (TextView) view;
                textColors = text.getTextColors();
                textSize = text.getTextSize();
                letterSpacing = text.getLetterSpacing();
                lineSpacingExtra = text.getLineSpacingExtra();
                lineSpacingMultiplier = text.getLineSpacingMultiplier();
                includeFontPadding = text.getIncludeFontPadding();
                typeface = text.getTypeface();
                reflectedTextColor = null;
            } else {
                textColors = null;
                textSize = 0f;
                letterSpacing = 0f;
                lineSpacingExtra = 0f;
                lineSpacingMultiplier = 1f;
                includeFontPadding = true;
                typeface = null;
                reflectedTextColor = readReflectedTextColor(view);
            }
        }

        void restore(View view) {
            view.setBackground(background);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                view.setBackgroundTintList(backgroundTint);
                view.setBackgroundTintMode(backgroundTintMode);
            }
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                view.setForeground(foreground);
            }
            view.setVisibility(visibility);
            if (paddingRelative) {
                view.setPaddingRelative(paddingStart, paddingTop, paddingEnd, paddingBottom);
            } else {
                view.setPadding(paddingLeft, paddingTop, paddingRight, paddingBottom);
            }
            if (view instanceof ViewGroup) {
                ((ViewGroup) view).setClipChildren(clipChildren);
            }
            view.setOutlineProvider(outlineProvider);
            view.setClipToOutline(clipToOutline);
            if (view instanceof android.widget.ImageView) {
                android.widget.ImageView image = (android.widget.ImageView) view;
                android.graphics.drawable.Drawable current = image.getDrawable();
                if (current instanceof RoundedRectClipDrawable) {
                    image.setImageDrawable(
                            ((RoundedRectClipDrawable) current).getWrappedDrawable());
                } else if (imageDrawable != null && current instanceof OvalClipDrawable
                        && ((OvalClipDrawable) current).wraps(imageDrawable)) {
                    image.setImageDrawable(imageDrawable);
                }
            }
            if (view instanceof TextView && textColors != null) {
                TextView text = (TextView) view;
                text.setTextColor(textColors);
                text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textSize);
                text.setLetterSpacing(letterSpacing);
                text.setLineSpacing(lineSpacingExtra, lineSpacingMultiplier);
                text.setIncludeFontPadding(includeFontPadding);
                text.setTypeface(typeface);
            } else if (reflectedTextColor != null) {
                try {
                    view.getClass().getMethod("setTextColor", int.class)
                            .invoke(view, reflectedTextColor);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Integer readReflectedTextColor(View view) {
        try {
            Object value = view.getClass().getMethod("getTextColor").invoke(view);
            return value instanceof Number ? ((Number) value).intValue() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private ChatBubbleStyler() {
    }

    static boolean isActive() {
        return active;
    }

    /** Called by {@link BubbleDrawable} while drawing a glass bubble. */
    static boolean bubbleNoRim() {
        return bubbleNoRim;
    }

    static void attach(final android.app.Activity activity) {
        if (activity == null || SESSIONS.containsKey(activity)) {
            return;
        }
        refreshStyleConfig(activity);
        ensureConfigListener();
        final Session session = new Session(activity);
        SESSIONS.put(activity, session);
        session.enabled = true;
        updateActive();
        View decor = activity.getWindow() == null
                ? null : activity.getWindow().getDecorView();
        session.decor = decor;
        if (decor != null) {
            session.globalLayout = new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        detach(activity);
                        return;
                    }
                    ViewGroup list = findChatList(activity);
                    if (list != null && list != session.list) {
                        bindList(session, list);
                    }
                }
            };
            decor.getViewTreeObserver().addOnGlobalLayoutListener(session.globalLayout);
            session.preDraw = new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (activity.isFinishing() || activity.isDestroyed()) {
                        detach(activity);
                        return true;
                    }
                    promotePending(session);
                    flushSession(session, false);
                    return true;
                }
            };
            decor.getViewTreeObserver().addOnPreDrawListener(session.preDraw);
            session.scrollChanged = new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    invalidateAppliedBubbles();
                }
            };
            decor.getViewTreeObserver().addOnScrollChangedListener(session.scrollChanged);
        }
        ViewGroup initial = findChatList(activity);
        if (initial != null) {
            bindList(session, initial);
        }
        session.poller = new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    detach(activity);
                    return;
                }
                try {
                    refreshStyleConfig(activity);
                    updateActive();
                    ViewGroup list = findChatList(activity);
                    if (list != null && list != session.list) {
                        bindList(session, list);
                    }
                    if (session.list != null) {
                        session.resyncs++;
                        markAttached(session, true);
                        flushSession(session, true);
                        if (verboseDiagnostics
                                || HookConfig.debugModeEnabled(session.activity)) {
                            android.util.Log.i("WeChatGlass", "CB events"
                                    + " enqueued=" + session.eventsEnqueued
                                    + " forced=" + session.eventsForced
                                    + " soft=" + session.eventsSoft
                                    + " bind=" + session.eventsFromBind
                                    + " consumed=" + session.eventsConsumed
                                    + " failed=" + session.eventsFailed
                                    + " dropped=" + session.eventsDropped
                                    + " pending=" + session.eventsPending
                                    + " attach=" + session.eventsAttached
                                    + " scroll=" + session.scrollMarks
                                    + " resyncs=" + session.resyncs
                                    + " dirty=" + session.dirtyRows.size()
                                    + " held=" + session.pendingRows.size()
                                    + " attached=" + session.list.getChildCount()
                                    + " config=" + styleConfigEpoch);
                        }
                    }
                } catch (Throwable ignored) {
                }
                session.handler.postDelayed(this, 3000L);
            }
        };
        session.handler.postDelayed(session.poller, 3000L);
    }

    private static void refreshStyleConfig(Context context) {
        if (context == null) {
            return;
        }
        boolean tail = HookConfig.bubbleTail(context);
        boolean white = HookConfig.chatTextWhite(context);
        boolean red = HookConfig.redPacketIcon(context);
        boolean glass = HookConfig.bubbleGlass(context);
        boolean tint = HookConfig.bubbleGlassTint(context);
        boolean noRim = HookConfig.bubbleNoRim(context);
        int tintColor = HookConfig.bubbleGlassTintColor(context);
        boolean sticker = HookConfig.stickerRound(context);
        boolean style = HookConfig.bubbleStyle(context);
        int color = HookConfig.bubbleColor(context);
        boolean roundAvatar = HookConfig.roundAvatarEnabled(context);
        boolean media = HookConfig.mediaBubbleEnabled(context);
        boolean verbose = HookConfig.debugVerboseEnabled(context);
        String signature = tail + "|" + white + "|" + red + "|" + glass + "|" + tint
                + "|" + noRim + "|" + tintColor + "|" + sticker + "|" + style + "|"
                + color + "|" + roundAvatar + "|" + media + "|" + verbose;
        bubbleTail = tail;
        forceWhiteText = white;
        redPacketIconOn = red;
        bubbleGlass = glass;
        bubbleGlassTint = tint;
        bubbleNoRim = noRim;
        bubbleGlassTintColor = tintColor;
        stickerRoundOn = sticker;
        bubbleStyleOn = style;
        bubbleColorValue = color;
        cachedRoundAvatarEnabled = roundAvatar;
        cachedMediaBubbleEnabled = media;
        verboseDiagnostics = verbose;
        if (!signature.equals(styleConfigSignature)) {
            styleConfigSignature = signature;
            styleConfigEpoch++;
        }
    }

    private static void ensureConfigListener() {
        if (!CONFIG_LISTENER.compareAndSet(false, true)) {
            return;
        }
        HookConfig.addOnChange(new Runnable() {
            @Override
            public void run() {
                for (Session session : new ArrayList<>(SESSIONS.values())) {
                    if (session.activity.isFinishing() || session.activity.isDestroyed()) {
                        continue;
                    }
                    refreshStyleConfig(session.activity);
                    markAttached(session, true);
                    if (session.decor != null) {
                        session.decor.invalidate();
                    }
                }
                updateActive();
            }
        });
    }

    private static ViewGroup findChatList(android.app.Activity activity) {
        View decor = activity.getWindow() == null
                ? null : activity.getWindow().getDecorView();
        if (decor == null) {
            return null;
        }
        View list = Ui.findByClassContains(decor, "ScrollControlRecyclerView");
        // Use only framework types here. WeChat may load its RecyclerView from
        // a Tinker classloader, so a compile-time `instanceof RecyclerView`
        // check can be false even though the class name matches.
        return list instanceof ViewGroup ? (ViewGroup) list : null;
    }

    private static void bindList(final Session session, final ViewGroup list) {
        unbindList(session);
        session.list = list;
        session.listLayoutListener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                    markAttached(session, true);
                    invalidateAppliedBubbles();
                }
            }
        };
        list.addOnLayoutChangeListener(session.listLayoutListener);
        installRecyclerListeners(session, list);
        markAttached(session, true);
    }

    private static void unbindList(Session session) {
        if (session == null) {
            return;
        }
        ViewGroup list = session.list;
        if (list != null) {
            if (session.listLayoutListener != null) {
                list.removeOnLayoutChangeListener(session.listLayoutListener);
            }
            removeRecyclerListener(list, "removeOnChildAttachStateChangeListener",
                    session.childListenerInterface, session.childListenerProxy);
            removeRecyclerListener(list, "removeOnScrollListener",
                    session.scrollListenerInterface, session.scrollListenerProxy);
        }
        session.list = null;
        session.listLayoutListener = null;
        session.childListenerProxy = null;
        session.childListenerInterface = null;
        session.scrollListenerProxy = null;
        session.scrollListenerInterface = null;
        session.dirtyRows.clear();
        session.forcedRows.clear();
        session.pendingRows.clear();
    }

    /**
     * Registers RecyclerView listeners through its own classloader. WeChat can
     * load RecyclerView from a Tinker loader, so the module must not reference
     * androidx.recyclerview types directly.
     */
    private static void installRecyclerListeners(final Session session, final ViewGroup list) {
        ClassLoader loader = list.getClass().getClassLoader();
        if (loader == null) {
            loader = ChatBubbleStyler.class.getClassLoader();
        }
        if (loader == null) {
            return;
        }
        try {
            final Class<?> iface = Class.forName(
                    "androidx.recyclerview.widget.RecyclerView$OnChildAttachStateChangeListener",
                    false, loader);
            Object proxy = Proxy.newProxyInstance(
                    iface.getClassLoader() != null ? iface.getClassLoader() : loader,
                    new Class<?>[]{iface},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            if (args != null && args.length > 0
                                    && args[0] instanceof View) {
                                View row = (View) args[0];
                                if ("onChildViewAttachedToWindow".equals(method.getName())) {
                                    session.eventsAttached++;
                                    markRow(session, row, true);
                                } else if ("onChildViewDetachedFromWindow".equals(method.getName())) {
                                    session.dirtyRows.remove(row);
                                    session.pendingRows.remove(row);
                                    session.forcedRows.remove(row);
                                }
                            }
                            return null;
                        }
                    });
            Method add = list.getClass().getMethod(
                    "addOnChildAttachStateChangeListener", iface);
            add.invoke(list, proxy);
            session.childListenerProxy = proxy;
            session.childListenerInterface = iface;
        } catch (Throwable ignored) {
            // The 3s resync and the pre-draw pending pass still cover this.
        }
        try {
            final Class<?> iface = Class.forName(
                    "androidx.recyclerview.widget.RecyclerView$OnScrollListener",
                    false, loader);
            Object proxy = Proxy.newProxyInstance(
                    iface.getClassLoader() != null ? iface.getClassLoader() : loader,
                    new Class<?>[]{iface},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            String name = method.getName();
                            if ("onScrolled".equals(name)) {
                                session.scrollMarks++;
                                invalidateAppliedBubbles();
                                markBuffer(session, list);
                            } else if ("onScrollStateChanged".equals(name)) {
                                invalidateAppliedBubbles();
                                markBuffer(session, list);
                            }
                            return null;
                        }
                    });
            Method add = list.getClass().getMethod("addOnScrollListener", iface);
            add.invoke(list, proxy);
            session.scrollListenerProxy = proxy;
            session.scrollListenerInterface = iface;
        } catch (Throwable ignored) {
        }
    }

    private static void removeRecyclerListener(ViewGroup list, String methodName,
                                               Class<?> iface, Object proxy) {
        if (list == null || iface == null || proxy == null) {
            return;
        }
        try {
            list.getClass().getMethod(methodName, iface).invoke(list, proxy);
        } catch (Throwable ignored) {
        }
    }

    private static void markBuffer(Session session, ViewGroup list) {
        if (session == null || list == null) {
            return;
        }
        try {
            Object manager = list.getClass().getMethod("getLayoutManager").invoke(list);
            if (manager == null) {
                markAttached(session, false);
                return;
            }
            int first = visiblePosition(manager, "findFirstVisibleItemPosition");
            int last = visiblePosition(manager, "findLastVisibleItemPosition");
            if (first < 0 || last < 0) {
                markAttached(session, false);
                return;
            }
            int start = Math.max(0, first - 2);
            int end = last + 2;
            for (int position = start; position <= end; position++) {
                if (position >= session.lastFirst && position <= session.lastLast) {
                    continue;
                }
                Object found = manager.getClass()
                        .getMethod("findViewByPosition", int.class)
                        .invoke(manager, position);
                if (found instanceof View) {
                    markRow(session, (View) found, false);
                }
            }
            session.lastFirst = first;
            session.lastLast = last;
        } catch (Throwable ignored) {
        }
    }

    private static int visiblePosition(Object manager, String method) {
        try {
            Object value = manager.getClass().getMethod(method).invoke(manager);
            return value instanceof Integer ? (Integer) value : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static void promotePending(Session session) {
        if (session == null || session.pendingRows.isEmpty()) {
            return;
        }
        for (View row : new ArrayList<>(session.pendingRows.keySet())) {
            if (row != null && row.isAttachedToWindow()) {
                markRow(session, row, true);
            }
        }
    }

    private static void cleanupSession(Session session) {
        if (session == null) {
            return;
        }
        if (session.poller != null) {
            session.handler.removeCallbacks(session.poller);
        }
        session.handler.removeCallbacksAndMessages(null);
        unbindList(session);
        if (session.decor != null) {
            ViewTreeObserver observer = session.decor.getViewTreeObserver();
            if (observer.isAlive()) {
                if (session.globalLayout != null) {
                    observer.removeOnGlobalLayoutListener(session.globalLayout);
                }
                if (session.preDraw != null) {
                    observer.removeOnPreDrawListener(session.preDraw);
                }
                if (session.scrollChanged != null) {
                    observer.removeOnScrollChangedListener(session.scrollChanged);
                }
            }
        }
        session.decor = null;
    }

    static void markRowDirty(View row, Context context) {
        if (row == null) {
            return;
        }
        try {
            android.app.Activity activity = activityOf(context);
            if (activity == null) {
                return;
            }
            Session session = SESSIONS.get(activity);
            if (session != null) {
                session.eventsFromBind++;
                markRow(session, row, true);
            }
        } catch (Throwable ignored) {
        }
    }

    private static android.app.Activity activityOf(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof android.app.Activity) {
                return (android.app.Activity) current;
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return current instanceof android.app.Activity
                ? (android.app.Activity) current : null;
    }

    private static void markRow(Session session, View row, boolean force) {
        if (session == null || row == null) {
            return;
        }
        session.eventsEnqueued++;
        if (force) {
            session.eventsForced++;
        } else {
            session.eventsSoft++;
        }
        if (!row.isAttachedToWindow()) {
            // RecyclerView prefetches/binds items before attaching them. Keep
            // them here so scrolling them in needs no 3s fallback round.
            session.pendingRows.put(row, Boolean.TRUE);
            session.eventsPending++;
            if (force) {
                session.forcedRows.put(row, Boolean.TRUE);
            }
            return;
        }
        session.pendingRows.remove(row);
        session.dirtyRows.put(row, Boolean.TRUE);
        if (force) {
            session.forcedRows.put(row, Boolean.TRUE);
        }
    }

    private static void markAttached(Session session, boolean force) {
        if (session == null || session.list == null) {
            return;
        }
        for (int i = 0; i < session.list.getChildCount(); i++) {
            markRow(session, session.list.getChildAt(i), force);
        }
    }

    private static void flushSession(Session session, boolean forceAll) {
        if (session == null || session.dirtyRows.isEmpty()) {
            return;
        }
        if (session.activity.isFinishing() || session.activity.isDestroyed()) {
            return;
        }
        ArrayList<View> rows = new ArrayList<>(session.dirtyRows.keySet());
        for (View row : rows) {
            session.dirtyRows.remove(row);
            boolean force = forceAll || session.forcedRows.remove(row) != null;
            if (row == null) {
                session.eventsDropped++;
                continue;
            }
            if (!row.isAttachedToWindow()) {
                // Keep the mark instead of dropping it; a prefetched row can
                // become attached a frame later.
                session.pendingRows.put(row, Boolean.TRUE);
                session.eventsPending++;
                if (force) {
                    session.forcedRows.put(row, Boolean.TRUE);
                }
                continue;
            }
            try {
                styleItem(row, session.activity, force);
                session.eventsConsumed++;
            } catch (Throwable throwable) {
                session.eventsFailed++;
                STYLE_SIGNATURES.remove(row);
                android.util.Log.w("WeChatGlass", "styleItem failed class="
                        + row.getClass().getName() + " " + throwable, throwable);
            }
        }
    }

    static void force(TextView text) {
    }

    static void attachText(TextView text) {
    }

    static void mark(TextView text) {
    }

    static void detach(android.app.Activity activity) {
        if (activity != null) {
            Session session = SESSIONS.remove(activity);
            cleanupSession(session);
        }
        restoreOriginalViews();
        updateActive();
    }

    private static void updateActive() {
        active = false;
        for (Session session : SESSIONS.values()) {
            if (session != null && session.enabled) {
                active = true;
                return;
            }
        }
    }

    private static void remember(View view) {
        if (view != null && !ORIGINAL.containsKey(view)) {
            ORIGINAL.put(view, new ViewState(view));
        }
    }

    private static void restoreOriginalViews() {
        for (java.util.Map.Entry<View, ViewState> entry : ORIGINAL.entrySet()) {
            View view = entry.getKey();
            ViewState state = entry.getValue();
            if (view != null && state != null) {
                try {
                    state.restore(view);
                } catch (Throwable ignored) {
                }
            }
        }
        ORIGINAL.clear();
        for (java.util.Map.Entry<View, TextView> entry : MESSAGE_TIME_LABELS.entrySet()) {
            View item = entry.getKey();
            TextView label = entry.getValue();
            ViewGroup host = MESSAGE_TIME_HOSTS.get(item);
            if (host == null && item instanceof ViewGroup) {
                host = (ViewGroup) item;
            }
            if (host != null && label != null) {
                try {
                    host.getOverlay().remove(label);
                } catch (Throwable ignored) {
                }
            }
        }
        MESSAGE_TIME_LABELS.clear();
        MESSAGE_TIME_HOSTS.clear();
        MESSAGE_TIME_PADDING.clear();
        MESSAGE_TIME_CACHE.clear();
        MESSAGE_TIME_SOURCES.clear();
        // Force the next attach to re-read the switch instead of reusing the
        // cached answer from the previous chat screen.
        messageTimeSwitchCheckedAt = 0L;
        TIME_DIAGNOSTICS.clear();
        APPLIED.clear();
        QUOTE_RECORDS.clear();
        ROUNDED_STICKERS.clear();
        STICKER_OUTLINES.clear();
        MEDIA_WATCHERS.clear();
        MEDIA_TARGET.clear();
        // Detach the media bubble ring views we added to WeChat's rows.
        for (View ring : MEDIA_BUBBLE.values()) {
            if (ring != null && ring.getParent() instanceof ViewGroup) {
                try {
                    ((ViewGroup) ring.getParent()).removeView(ring);
                } catch (Throwable ignored) {
                }
            }
        }
        MEDIA_BUBBLE.clear();
        ROW_BUBBLE.clear();
        OUR_BUBBLES.clear();
        DIAGNOSTIC_SNAPSHOTS.clear();
        APPLIED_DIAGNOSTICS.clear();
        VOICE_CHROME_LOGGED.clear();
        MEDIA_TREE_DUMPED.clear();
        for (View row : new ArrayList<>(VOICE_PREDRAW.keySet())) {
            removeVoicePredraw(row);
        }
        VOICE_PREDRAW.clear();
        STYLE_SIGNATURES.clear();
        diagnosticItemsLogged = 0;
    }

    /** Black on light bubble colours, white on dark ones. */
    private static int readableTextColor(int color) {
        double r = ((color >> 16) & 0xFF) / 255.0;
        double g = ((color >> 8) & 0xFF) / 255.0;
        double b = (color & 0xFF) / 255.0;
        double luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return luminance > 0.6 ? 0xFF1A1A1A : 0xFFFFFFFF;
    }

    private static void styleItem(View item, Context context, boolean force) {
        if (item == null) {
            return;
        }
        // Master switch: with bubble styling off nothing here may repaint a
        // bubble, so leave WeChat's own bubbles completely untouched.
        if (!bubbleStyleOn) {
            return;
        }
        String styleSignature = styleConfigEpoch + "|" + treeSignature(item, 0);
        if (!force && styleSignature.equals(STYLE_SIGNATURES.get(item))) {
            return;
        }
        STYLE_SIGNATURES.put(item, styleSignature);
        if ("1".equals(prop("debug.wxglass.media.tree"))) {
            String treeSignature = treeSignature(item, 0);
            if (!treeSignature.equals(MEDIA_TREE_DUMPED.put(item, treeSignature))) {
                dumpMediaTree(item, 0);
            }
        }
        boolean roundAvatarOn = cachedRoundAvatarEnabled;
        // Sticker messages do not necessarily contain text, so apply their
        // visual treatment before looking for a text-bubble target.
        roundStickers(item, context, 0);
        View avatar = findAvatar(item);
        clearSenderNameBubbles(item, item, avatar, 0);
        boolean voicePresent = containsVoiceVisual(item, avatar, 0);
        boolean transcript = containsVoiceTranslation(item, 0);
        // Also detect the voice bubble when a live transcript exists: the
        // transcript and the voice bubble are separate views in that row.
        View nativeVoiceEarly = findNativeVoiceBubble(item, 0);
        boolean voiceRow = voicePresent || transcript || nativeVoiceEarly != null;
        if (VOICE_PREDRAW.containsKey(item) && !voiceRow) {
            removeVoicePredraw(item);
        }
        // Voice messages have no image/text target but are ordinary message
        // bubbles, so include them even when the media/emoji bubble switch is
        // off.
        boolean mediaBubbleOn = cachedMediaBubbleEnabled || voicePresent;
        if (roundAvatarOn) {
            roundChatAvatars(item, avatar);
        } else {
            // Toggled off while the chat is open: put the avatar's own shape back
            // instead of leaving the circle we applied on an earlier pass.
            restoreAvatar(avatar);
        }
        View target = findBubbleTarget(item, item, avatar, context, null, 0);
        QuoteRecord quote = quoteForItem(item, avatar, context);
        if (quote != null && styleQuoteBubble(quote, item, avatar, context)) {
            return;
        }
        // Plain voice messages (no live transcript) use a TextView voice bubble
        // with the speaker icon as a compound drawable; the ChattingRecord
        // detection does not see this layout, so style it as media here.
        if (nativeVoiceEarly != null) {
            styleMediaBubble(nativeVoiceEarly, item, avatar, context);
            clearVoiceAnimationBackgrounds(item, 0);
            ensureVoicePredraw(item, avatar);
            updateMessageTime(item, nativeVoiceEarly, avatar, context);
            if (!transcript) {
                return;
            }
            // Voice + transcript: keep going so the transcript card keeps its
            // own glass bubble too.
        }
        if (target == null || target.getWidth() <= 0 || target.getHeight() <= 0
                || target.getVisibility() != View.VISIBLE) {
            View media = findMediaBubbleContainer(item, avatar, context);
            View card = media == null
                    ? findRichCardObject(item, avatar, null, context) : null;
            View selected = card == null ? media : card;
            String branch = card != null ? "rich-hit:no-text-target"
                    : media != null ? "media-hit:no-text-target" : "miss:no-text-target";
            logRuntimeDetection(item, avatar, target, null, selected,
                    branch, context, selected == null);
            if (media != null) {
                if (mediaBubbleOn) {
                    styleMediaBubble(media, item, avatar, context);
                } else {
                    clearMediaBubble(media);
                }
            } else if (card != null) {
                styleRichCard(card, item, null, avatar, context);
            }
            updateMessageTime(item, selected, avatar, context);
            return;
        }
        if (containsDiagnosticMedia(item, avatar, 0)) {
            View media = findMediaBubbleContainer(item, avatar, context);
            if (media != null) {
                logRuntimeDetection(item, avatar, target, null, media,
                        "media-hit", context, false);
                if (mediaBubbleOn) {
                    styleMediaBubble(media, item, avatar, context);
                } else {
                    clearMediaBubble(media);
                }
                updateMessageTime(item, media, avatar, context);
                return;
            }
            View richCard = findRichCardObject(item, avatar, target, context);
            if (richCard != null) {
                logRuntimeDetection(item, avatar, target, null, richCard,
                        "rich-hit", context, false);
                styleRichCard(richCard, item, target, avatar, context);
                updateMessageTime(item, richCard, avatar, context);
                return;
            }
        }
        View parent = target.getParent() instanceof View
                ? (View) target.getParent() : null;
        View bubble = parent != null && parent != item ? parent : null;
        if (bubble instanceof ViewGroup
                && containsSenderName((ViewGroup) bubble, target)) {
            // Group chats put the sender name inside the same container as the
            // message. Bubbling that container paints the name too, so wrap only
            // the content view instead.
            bubble = target;
        }
        if (bubble == null) {
            bubble = item.findViewById(Ui.wechatId(context, "bkj", ID_BKJ));
        }
        clearLegacyGroupBubbles(item, target, bubble, avatar);
        String simpleFailure = bubble == null ? "bubble-missing"
                : bubble == item ? "bubble-is-row"
                : simpleBubbleFailure(item, bubble, target, avatar);
        if (simpleFailure != null) {
            View card = findRichCardObject(item, avatar, target, context);
            logRuntimeDetection(item, avatar, target, bubble, card,
                    card == null ? "miss:" + simpleFailure
                            : "rich-hit;simple-reject:" + simpleFailure,
                    context, card == null);
            if (card != null) {
                styleRichCard(card, item, target, avatar, context);
            }
            updateMessageTime(item, card != null ? card : bubble != item ? bubble : target,
                    avatar, context);
            return;
        }
        logRuntimeDetection(item, avatar, target, bubble, null,
                containsDiagnosticMedia(item, avatar, 0)
                        ? "simple-hit;media-present" : "simple-hit",
                context, containsDiagnosticMedia(item, avatar, 0));

        int screen = context.getResources().getDisplayMetrics().widthPixels;
        int[] bl = new int[2];
        bubble.getLocationOnScreen(bl);
        // Use the actual bubble container, not the text child, so the tail
        // side follows the message alignment.
        // The avatar is always on the opposite side of the sender and its
        // center never depends on message length. Fall back to margins only
        // when an item has no avatar (system/call rows).
        boolean outgoing = isOutgoingByAvatar(avatar, screen);
        if (avatar == null) {
            int rightMargin = screen - (bl[0] + bubble.getWidth());
            outgoing = bl[0] > rightMargin;
        }
        M3ColorScheme scheme = M3ColorScheme.forContext(context, true);
        int color = bubbleColorValue;
        int textColor = readableTextColor(color);

        View cur = target;
        while (cur != null && cur != bubble) {
            if (cur.getBackground() != null) {
                remember(cur);
                cur.setBackground(null);
            }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
        clearDescendantBubbleBackgrounds(bubble, avatar, false, 0);
        clearAncestorBubbleBackgrounds(bubble, item, avatar);

        float radius = M3Theme.dpF(context, M3Shape.LARGE_INCREASED);
        float tail = M3Theme.dpF(context, 7f);
        BubbleDrawable shape = new BubbleDrawable(color, radius, tail, outgoing,
                bubbleTail);
        shape.setAnchor(bubble);
        shape.setGlass(bubbleGlass, bubbleGlassTint);
        shape.setGlassTintColor(bubbleGlassTintColor);
        BubbleDrawable previous = APPLIED.get(bubble);
        if (previous != null && bubble.getBackground() == previous
                && previous.matches(color, radius, tail, outgoing, bubbleTail)
                && previous.glassMode() == bubbleGlass
                && previous.tintMode() == bubbleGlassTint
                && previous.glassTintColor() == bubbleGlassTintColor) {
            updateMessageTime(item, bubble, avatar, context);
            return;
        }
        remember(bubble);
        bubble.setBackground(shape);
        OUR_BUBBLES.put(bubble, Boolean.TRUE);
        if (bubbleGlass) {
            ensureGlassLoop(bubble);
        }
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            bubble.setBackgroundTintList(null);
        }
        shape.setBounds(0, 0, bubble.getWidth(), bubble.getHeight());
        bubble.invalidate();
        APPLIED.put(bubble, shape);
        bubble.setPadding(M3Theme.dp(context, 14f), M3Theme.dp(context, 10f),
                M3Theme.dp(context, 14f), M3Theme.dp(context, 10f));
        bubble.requestLayout();
        if (bubble.getParent() instanceof ViewGroup) {
            ViewGroup bubbleParent = (ViewGroup) bubble.getParent();
            remember(bubbleParent);
            bubbleParent.setClipChildren(false);
        }
        if (bubble instanceof ViewGroup) {
            remember(bubble);
            ((ViewGroup) bubble).setClipChildren(false);
        }
        if (bubble != target) {
            remember(target);
            target.setBackground(null);
            target.setPadding(0, 0, 0, 0);
        }
        if (target instanceof TextView) {
            remember(target);
            applyMessageTextColor(target);
            M3Type.apply((TextView) target, M3Type.BODY_LARGE);
        } else {
            // MMNeat7extView extends View, not TextView.
            try {
                remember(target);
                applyMessageTextColor(target);
            } catch (Throwable ignored) {
            }
        }
        flattenNestedBubbles(bubble, target);
        logAppliedSurface("text", bubble);
        updateMessageTime(item, bubble, avatar, context);
    }

    private static boolean messageTimeEnabled(Context context) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - messageTimeSwitchCheckedAt < 1000L) {
            return messageTimeSwitchOn;
        }
        messageTimeSwitchCheckedAt = now;
        messageTimeSwitchOn = HookConfig.messageTimeEnabled(context);
        return messageTimeSwitchOn;
    }

    private static void updateMessageTime(View item, View anchor, View avatar,
                                          Context context) {
        // The settings switch is the only gate. Turning it off has to undo the
        // work as well: the label lives in the row's overlay and the row carries
        // an extra top padding, so returning early without cleanup would leave
        // the pills on screen until the chat is reopened. This also skips the
        // expensive binding-signature / model-graph scan while disabled.
        if (context == null || !messageTimeEnabled(context)) {
            removeMessageTime(item);
            return;
        }
        try {
            updateMessageTimeInternal(item, anchor, avatar, context);
        } catch (Throwable error) {
            String rowClass = item == null ? "-" : item.getClass().getName();
            String anchorClass = anchor == null ? "-" : anchor.getClass().getName();
            StackTraceElement where = error.getStackTrace().length == 0
                    ? null : error.getStackTrace()[0];
            android.util.Log.e("WeChatGlass", "CB time update failed row=" + rowClass
                    + " anchor=" + anchorClass + " error=" + error.getClass().getName()
                    + " at=" + (where == null ? "-" : where.toString()));
            removeMessageTime(item);
        }
    }

    private static void updateMessageTimeInternal(View item, View anchor, View avatar,
                                                  Context context) {
        // Keep each label in its message row. A RecyclerView overlay is
        // stationary while child rows scroll, which makes labels lag and stack.
        ViewGroup overlayHost = item instanceof ViewGroup ? (ViewGroup) item : null;
        if (overlayHost == null || anchor == null || anchor == item
                || anchor.getWidth() <= 0 || anchor.getHeight() <= 0
                || anchor.getVisibility() != View.VISIBLE || !anchor.isAttachedToWindow()
                || !isDescendantOf(anchor, overlayHost)) {
            removeMessageTime(item);
            return;
        }
        int bindingSignature = MessageTimeResolver.bindingSignature(item);
        long now = android.os.SystemClock.uptimeMillis();
        CachedMessageTime cached = MESSAGE_TIME_CACHE.get(item);
        if (cached == null || cached.bindingSignature != bindingSignature
                || now - cached.scannedAt > 30000L) {
            MessageTimeResolver.TimeSearch scanned = new MessageTimeResolver.TimeSearch();
            MessageTimeResolver.scanItem(item, scanned);
            cached = new CachedMessageTime();
            cached.bindingSignature = bindingSignature;
            cached.scannedAt = now;
            cached.millis = scanned.bestMillis;
            cached.path = scanned.bestPath;
            cached.objectsVisited = scanned.objectsVisited;
            cached.modelPaths.addAll(scanned.modelPaths);
            cached.timeFields.addAll(scanned.timeFields);
            MESSAGE_TIME_CACHE.put(item, cached);
        }
        if (cached.millis <= 0) {
            MessageTimeResolver.TimeSearch missing = new MessageTimeResolver.TimeSearch();
            missing.objectsVisited = cached.objectsVisited;
            missing.modelPaths.addAll(cached.modelPaths);
            missing.timeFields.addAll(cached.timeFields);
            logMissingMessageTime(item, anchor, missing);
            removeMessageTime(item);
            return;
        }
        TIME_DIAGNOSTICS.remove(item);
        TextView label = MESSAGE_TIME_LABELS.get(item);
        if (label == null) {
            label = new TextView(context);
            label.setSingleLine(true);
            label.setIncludeFontPadding(false);
            label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f);
            label.setTextColor(0xFF1F1F1F);
            label.setBackground(null);
            label.setPadding(0, 0, 0, 0);
            label.setClickable(false);
            label.setLongClickable(false);
            label.setFocusable(false);
            label.setFocusableInTouchMode(false);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.setElevation(0f);
            overlayHost.getOverlay().add(label);
            MESSAGE_TIME_LABELS.put(item, label);
            MESSAGE_TIME_HOSTS.put(item, overlayHost);
        } else if (MESSAGE_TIME_HOSTS.get(item) != overlayHost) {
            ViewGroup oldHost = MESSAGE_TIME_HOSTS.get(item);
            if (oldHost != null) {
                oldHost.getOverlay().remove(label);
            }
            overlayHost.getOverlay().add(label);
            MESSAGE_TIME_HOSTS.put(item, overlayHost);
        }
        String formattedTime = formatMessageTime(cached.millis);
        boolean textChanged = !formattedTime.contentEquals(label.getText());
        if (textChanged) {
            label.setText(formattedTime);
        }
        applyTimePill(label, item, context);
        if (textChanged || label.getMeasuredWidth() <= 0 || label.getMeasuredHeight() <= 0
                || label.getMeasuredWidth() > overlayHost.getWidth()) {
            label.measure(View.MeasureSpec.makeMeasureSpec(overlayHost.getWidth(),
                            View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(overlayHost.getHeight(),
                            View.MeasureSpec.AT_MOST));
        }
        int labelWidth = label.getMeasuredWidth();
        int labelHeight = label.getMeasuredHeight();
        android.graphics.Rect anchorBounds = new android.graphics.Rect(
                0, 0, anchor.getWidth(), anchor.getHeight());
        overlayHost.offsetDescendantRectToMyCoords(anchor, anchorBounds);
        int gap = M3Theme.dp(context, 2f);
        MessageTimePadding padding = MESSAGE_TIME_PADDING.get(item);
        if (padding == null) {
            padding = new MessageTimePadding(item);
            MESSAGE_TIME_PADDING.put(item, padding);
        }
        // The label sits *under* the bubble: group chats print the sender name
        // directly above the bubble, so a label on top used to cover that name.
        int anchorBottom = anchorBounds.bottom + padding.extraBottom;
        int neededBottom = Math.max(0, anchorBottom + gap + labelHeight
                - (item.getHeight() - padding.bottom));
        int extraBottom = Math.max(padding.extraBottom, neededBottom);
        int extraTop = 0;
        if (extraBottom != padding.extraBottom || extraTop != padding.extraTop) {
            remember(item);
            padding.extraBottom = extraBottom;
            padding.extraTop = extraTop;
            item.setPadding(padding.left, padding.top + extraTop,
                    padding.right, padding.bottom + extraBottom);
            item.requestLayout();
            final View timeAnchor = anchor;
            final View timeAvatar = avatar;
            item.post(new Runnable() {
                @Override
                public void run() {
                    if (item.isAttachedToWindow()) {
                        updateMessageTime(item, timeAnchor, timeAvatar, context);
                    }
                }
            });
        }
        boolean outgoing = avatar != null
                ? isOutgoingByAvatar(avatar, context.getResources().getDisplayMetrics().widthPixels)
                : anchorBounds.centerX()
                > context.getResources().getDisplayMetrics().widthPixels / 2;
        int x = outgoing
                ? anchorBounds.right - labelWidth : anchorBounds.left;
        int y = anchorBounds.bottom + gap;
        if (y + labelHeight > overlayHost.getHeight()) {
            y = Math.max(0, overlayHost.getHeight() - labelHeight);
        }
        x = Math.max(0, Math.min(x, Math.max(0, overlayHost.getWidth() - labelWidth)));
        y = Math.max(0, Math.min(y, Math.max(0, overlayHost.getHeight() - labelHeight)));
        if (label.getLeft() != x || label.getTop() != y
                || label.getRight() != x + labelWidth
                || label.getBottom() != y + labelHeight) {
            label.layout(x, y, x + labelWidth, y + labelHeight);
            label.invalidate();
        }

        String source = item.getClass().getName() + ":" + cached.path
                + ":anchor=" + anchor.getClass().getName()
                + ":host=" + overlayHost.getClass().getName()
                + ":binding=" + bindingSignature;
        if (!source.equals(MESSAGE_TIME_SOURCES.get(item))) {
            MESSAGE_TIME_SOURCES.put(item, source);
            if (verboseDiagnostics) {
                android.util.Log.i("WeChatGlass", "CB time source=" + source
                        + " row=" + item.getClass().getName()
                        + " label=" + label.getWidth() + "x" + label.getHeight());
            }
        }
    }

    private static void logMissingMessageTime(View item, View anchor,
                                              MessageTimeResolver.TimeSearch search) {
        if (!verboseDiagnostics) {
            return;
        }
        StringBuilder models = new StringBuilder();
        for (int i = 0; i < search.modelPaths.size(); i++) {
            if (i > 0) models.append('|');
            models.append(search.modelPaths.get(i));
        }
        StringBuilder fields = new StringBuilder();
        for (int i = 0; i < search.timeFields.size(); i++) {
            if (i > 0) fields.append('|');
            fields.append(search.timeFields.get(i));
        }
        String signature = "row=" + item.getClass().getName()
                + ",anchor=" + (anchor == null ? "-" : anchor.getClass().getName())
                + ",objects=" + search.objectsVisited
                + ",models=" + models + ",timeFields=" + fields;
        if (!signature.equals(TIME_DIAGNOSTICS.get(item))) {
            TIME_DIAGNOSTICS.put(item, signature);
            if (verboseDiagnostics) {
                android.util.Log.i("WeChatGlass", "CB time missing " + signature);
            }
        }
    }

    private static void applyTimePill(TextView label, View item, Context context) {
        boolean dark = isDarkTheme(context, item);
        int pill = dark ? 0xFF2C2C2C : 0xFFF2F2F2;
        int text = dark ? 0xFFE6E6E6 : 0xFF1F1F1F;
        Integer previous = MESSAGE_TIME_BG.get(label);
        if (previous == null || previous.intValue() != pill) {
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(pill);
            bg.setCornerRadius(dp(10));
            label.setBackground(bg);
            label.setPadding(dp(8), dp(3), dp(8), dp(3));
            MESSAGE_TIME_BG.put(label, Integer.valueOf(pill));
        }
        if (label.getCurrentTextColor() != text) {
            label.setTextColor(text);
        }
    }

    private static boolean isDarkTheme(Context context, View item) {
        if (Ui.isNight(context)) {
            return true;
        }
        View v = item;
        for (int i = 0; i < 8 && v != null; i++) {
            android.graphics.drawable.Drawable d = v.getBackground();
            if (d instanceof android.graphics.drawable.ColorDrawable) {
                int c = ((android.graphics.drawable.ColorDrawable) d).getColor();
                if (android.graphics.Color.alpha(c) > 0) {
                    double lum = 0.2126 * android.graphics.Color.red(c)
                            + 0.7152 * android.graphics.Color.green(c)
                            + 0.0722 * android.graphics.Color.blue(c);
                    return lum < 115;
                }
            }
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return false;
    }

    private static void removeMessageTime(View item) {
        TextView label = MESSAGE_TIME_LABELS.remove(item);
        ViewGroup host = MESSAGE_TIME_HOSTS.remove(item);
        MESSAGE_TIME_SOURCES.remove(item);
        MessageTimePadding padding = MESSAGE_TIME_PADDING.remove(item);
        if (padding != null && item != null) {
            item.setPadding(padding.left, padding.top, padding.right, padding.bottom);
        }
        if (host == null && item instanceof ViewGroup) {
            host = (ViewGroup) item;
        }
        if (label != null && host != null) {
            try {
                host.getOverlay().remove(label);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String formatMessageTime(long millis) {
        Calendar message = Calendar.getInstance();
        message.setTimeInMillis(millis);
        Calendar today = Calendar.getInstance();
        boolean sameDay = message.get(Calendar.ERA) == today.get(Calendar.ERA)
                && message.get(Calendar.YEAR) == today.get(Calendar.YEAR)
                && message.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR);
        return new SimpleDateFormat(sameDay ? "HH:mm:ss" : "yyyy-MM-dd HH:mm:ss",
                Locale.getDefault()).format(new Date(millis));
    }

    /**
     * Emit bounded, text-free diagnostics for the live message objects. The
     * poller runs every 600 ms, so identical view trees are logged only once.
     */
    private static void logRuntimeDetection(View item, View avatar, View target,
                                            View bubble, View card, String branch,
                                            Context context, boolean explainCards) {
        if (!verboseDiagnostics) {
            return;
        }
        ArrayList<String> views = new ArrayList<>();
        collectDiagnosticViews(item, avatar, target, bubble, card, 0, views);
        String summary = "branch=" + branch
                + " item=" + objectName(item)
                + " avatar=" + objectName(avatar)
                + " target=" + objectName(target)
                + " bubble=" + objectName(bubble)
                + " card=" + objectName(card)
                + " textCount=" + countVisibleTextObjects(item, target, 0)
                + " imageCount=" + countVisibleContentImages(item, avatar, 0)
                + " interactive=" + hasInteractiveContent(item, item, target, 0)
                + " surface=" + hasBackgroundSurface(item, avatar, 0);
        String signature = summary + views.toString();
        if (signature.equals(DIAGNOSTIC_SNAPSHOTS.get(item))) {
            return;
        }
        DIAGNOSTIC_SNAPSHOTS.put(item, signature);
        if (diagnosticItemsLogged >= MAX_DIAGNOSTIC_ITEMS) {
            return;
        }
        diagnosticItemsLogged++;
        android.util.Log.i("WeChatGlass", "CB detect " + summary);
        for (int i = 0; i < views.size(); i++) {
            android.util.Log.i("WeChatGlass", "CB object " + i + " " + views.get(i));
        }
        if (explainCards) {
            int[] logged = {0};
            logCardCandidateReasons(item, item, avatar, target, context, 0, logged);
        }
    }

    private static void collectDiagnosticViews(View view, View avatar, View target,
                                              View bubble, View card, int depth,
                                              ArrayList<String> out) {
        if (view == null || depth > 10 || out.size() >= MAX_DIAGNOSTIC_VIEWS) {
            return;
        }
        String background = view.getBackground() == null ? "-"
                : view.getBackground().getClass().getSimpleName();
        String foreground = android.os.Build.VERSION.SDK_INT < 23
                || view.getForeground() == null ? "-"
                : view.getForeground().getClass().getSimpleName();
        int children = view instanceof ViewGroup ? ((ViewGroup) view).getChildCount() : 0;
        String role = (view == avatar ? "A" : "")
                + (view == target ? "T" : "")
                + (view == bubble ? "B" : "")
                + (view == card ? "C" : "");
        out.add("depth=" + depth + " class=" + view.getClass().getName()
                + " object=" + Integer.toHexString(System.identityHashCode(view))
                + " id=0x" + Integer.toHexString(view.getId())
                + " at=" + view.getLeft() + "," + view.getTop()
                + " size=" + view.getWidth() + "x" + view.getHeight()
                + " bg=" + background + " fg=" + foreground
                + " visible=" + (view.getVisibility() == View.VISIBLE)
                + " click=" + view.isClickable()
                + " longClick=" + view.isLongClickable()
                + " children=" + children + " role=" + role);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount()
                    && out.size() < MAX_DIAGNOSTIC_VIEWS; i++) {
                collectDiagnosticViews(group.getChildAt(i), avatar, target, bubble,
                        card, depth + 1, out);
            }
        }
    }

    private static void logCardCandidateReasons(View item, View view, View avatar,
                                                View target, Context context,
                                                int depth, int[] logged) {
        if (!verboseDiagnostics) {
            return;
        }
        if (view == null || depth > 18 || logged[0] >= MAX_DIAGNOSTIC_CANDIDATES
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return;
        }
        if (view != item && view != avatar && view instanceof ViewGroup
                && view.getWidth() >= M3Theme.dp(context, 48f)
                && view.getHeight() >= M3Theme.dp(context, 24f)) {
            int textCount = countVisibleTextObjects(view, target, 0);
            int imageCount = countVisibleContentImages(view, avatar, 0);
            boolean interactive = view.isClickable() || view.isLongClickable()
                    || hasInteractiveContent(view, view, target, 0);
            boolean background = hasBackgroundSurface(view, avatar, 0);
            boolean targetInside = target == null || isDescendantOf(target, view);
            boolean avatarInside = isDescendantOf(avatar, view);
            String reason = cardCandidateRejection(item, view, target, avatar,
                    context, textCount, imageCount, background,
                    targetInside, avatarInside);
            android.util.Log.i("WeChatGlass", "CB candidate class="
                    + view.getClass().getName()
                    + " object=" + Integer.toHexString(System.identityHashCode(view))
                    + " id=0x" + Integer.toHexString(view.getId())
                    + " size=" + view.getWidth() + "x" + view.getHeight()
                    + " text=" + textCount + " image=" + imageCount
                    + " interactive=" + interactive + " surface=" + background
                    + " targetInside=" + targetInside
                    + " avatarInside=" + avatarInside + " result=" + reason);
            logged[0]++;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount()
                    && logged[0] < MAX_DIAGNOSTIC_CANDIDATES; i++) {
                logCardCandidateReasons(item, group.getChildAt(i), avatar, target,
                        context, depth + 1, logged);
            }
        }
    }

    private static String cardCandidateRejection(View item, View view, View target,
                                                 View avatar, Context context,
                                                 int textCount, int imageCount,
                                                 boolean background,
                                                 boolean targetInside,
                                                 boolean avatarInside) {
        if (avatarInside) return "contains-avatar";
        if (view.getWidth() < M3Theme.dp(context, 88f)
                || view.getHeight() < M3Theme.dp(context, 36f)) {
            return "too-small";
        }
        if (view.getWidth() > item.getWidth() * 96 / 100
                || view.getHeight() > item.getHeight() * 98 / 100) {
            return "too-large";
        }
        boolean cardContent = textCount >= 2;
        if (!cardContent) return "insufficient-content";
        if (imageCount > 2) return "too-many-images";
        if (!background) return "no-background";
        return "would-match";
    }

    private static String objectName(View view) {
        return view == null ? "-" : view.getClass().getName() + "#"
                + Integer.toHexString(System.identityHashCode(view)) + "/"
                + view.getWidth() + "x" + view.getHeight();
    }

    /**
     * The avatar is a ChattingAvatarImageView inside a small MaskLayout that
     * also contains its own ImageView as a sibling. Excluding only the avatar
     * view leaves that sibling image looking like message media, which made
     * every group text row look like a media row. Exclude the whole
     * avatar-sized host subtree instead.
     */
    private static boolean isAvatarChrome(View view, View avatar) {
        if (view == null || avatar == null) {
            return false;
        }
        if (view == avatar || isDescendantOf(view, avatar)) {
            return true;
        }
        View host = avatar.getParent() instanceof View ? (View) avatar.getParent() : null;
        if (host == null) {
            return false;
        }
        if (view == host || isDescendantOf(view, host)) {
            int slack = dp(12f);
            return host.getWidth() <= avatar.getWidth() + slack
                    && host.getHeight() <= avatar.getHeight() + slack;
        }
        return false;
    }

    private static boolean containsDiagnosticMedia(View view, View avatar, int depth) {
        if (view == null || isAvatarChrome(view, avatar) || depth > 18
                || isOurBubble(view)
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return false;
        }
        if (view.getWidth() > 0 && view.getHeight() > 0
                && (view instanceof android.widget.ImageView
                || view instanceof android.view.SurfaceView
                || view instanceof android.view.TextureView
                || isStickerView(view)
                || isVoiceMessageVisual(view))) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsDiagnosticMedia(group.getChildAt(i), avatar, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static View findMediaBubbleContainer(View item, View avatar,
                                                Context context) {
        View[] media = {null};
        long[] largestArea = {0L};
        findLargestMediaVisual(item, avatar, context, 0, media, largestArea);
        View visual = media[0];
        if (visual == null) {
            return null;
        }
        // A sticker sits inside an off-centre wrapper (RTChattingEmojiView wraps
        // a narrower, side-aligned ChattingEmojiView together with a progress
        // bar), so a bubble on that wrapper is too wide and sticks out past the
        // sticker. Anchor the bubble to the innermost sticker instead; the
        // outset, not the wrapper, supplies the room around it.
        if (isStickerView(visual)) {
            View inner = innermostSticker(visual);
            return inner != null ? inner : visual;
        }

        View best = null;
        int bestExtra = Integer.MAX_VALUE;
        // A container whose child fills it exactly leaves no room for the bubble
        // along that axis: the tail band is painted at the top of the bubble and
        // is then covered by the media, which is why such a bubble reads as
        // missing. Only containers with slack on both axes may own the bubble.
        int minSlackX = M3Theme.dp(context, 8f);
        int minSlackY = M3Theme.dp(context, 16f);
        View fallback = null;
        int fallbackExtra = Integer.MAX_VALUE;
        View current = visual.getParent() instanceof View
                ? (View) visual.getParent() : null;
        while (current != null && current != item) {
            boolean mirrorsVisual = current instanceof ViewGroup
                    && ((ViewGroup) current).getChildCount() == 1
                    && ((ViewGroup) current).getChildAt(0) == visual
                    && current.getWidth() == visual.getWidth()
                    && current.getHeight() == visual.getHeight();
            if (!mirrorsVisual && current instanceof ViewGroup && current != avatar
                    && !isDescendantOf(avatar, current)
                    && current.getWidth() >= visual.getWidth()
                    && current.getHeight() >= visual.getHeight()
                    && current.getWidth() <= item.getWidth() * 96 / 100
                    && current.getHeight() <= item.getHeight() * 98 / 100
                    && current.getWidth() - visual.getWidth()
                    <= M3Theme.dp(context, 120f)
                    && current.getHeight() - visual.getHeight()
                    <= M3Theme.dp(context, 120f)) {
                int extra = current.getWidth() - visual.getWidth()
                        + current.getHeight() - visual.getHeight();
                if (current.getWidth() - visual.getWidth() >= minSlackX
                        && current.getHeight() - visual.getHeight() >= minSlackY
                        && extra < bestExtra) {
                    best = current;
                    bestExtra = extra;
                }
                if (extra < fallbackExtra) {
                    fallback = current;
                    fallbackExtra = extra;
                }
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
        return best != null ? best : fallback != null ? fallback : visual;
    }

    private static boolean isTextLikeVisual(View view) {
        if (view == null) {
            return false;
        }
        String name = view.getClass().getName();
        return name.contains("MMNeat7extView") || name.contains("NeatTextView")
                || name.contains("X2CTextView") || name.contains("MMTextView");
    }

    private static void findLargestMediaVisual(View view, View avatar,
                                               Context context, int depth,
                                               View[] best, long[] bestArea) {
        if (view == null || isAvatarChrome(view, avatar) || depth > 20
                || isOurBubble(view)
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return;
        }
        int width = view.getWidth();
        int height = view.getHeight();
        boolean mediaVisual = false;
        if (width > 0 && height > 0) {
            if (view instanceof android.widget.ImageView) {
                mediaVisual = width >= M3Theme.dp(context, 72f)
                        && height >= M3Theme.dp(context, 56f);
            } else if (view instanceof android.view.SurfaceView
                    || view instanceof android.view.TextureView) {
                mediaVisual = width >= M3Theme.dp(context, 72f)
                        && height >= M3Theme.dp(context, 56f);
            } else if (isStickerView(view)) {
                mediaVisual = true;
            } else if (isVoiceMessageVisual(view)) {
                mediaVisual = width >= M3Theme.dp(context, 48f)
                        && height >= M3Theme.dp(context, 32f);
            } else if (!isTextLikeVisual(view)
                    && !(view instanceof ViewGroup) && !(view instanceof TextView)
                    && width >= M3Theme.dp(context, 120f)
                    && height >= M3Theme.dp(context, 72f)) {
                mediaVisual = true;
            }
        }
        if (mediaVisual) {
            long area = (long) width * height;
            if (area > bestArea[0]) {
                best[0] = view;
                bestArea[0] = area;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                findLargestMediaVisual(group.getChildAt(i), avatar, context,
                        depth + 1, best, bestArea);
            }
        }
    }

    private static int dp(float value) {
        return Math.round(value * android.content.res.Resources.getSystem()
                .getDisplayMetrics().density);
    }

    private static void roundAvatar(View avatar) {
        if (avatar == null || avatar.getWidth() <= 0 || avatar.getHeight() <= 0) {
            return;
        }
        boolean outlineChanged = false;
        if (avatar.getOutlineProvider() != CIRCLE_OUTLINE) {
            remember(avatar);
            avatar.setOutlineProvider(CIRCLE_OUTLINE);
            outlineChanged = true;
        }
        if (!avatar.getClipToOutline()) {
            remember(avatar);
            avatar.setClipToOutline(true);
            outlineChanged = true;
        }
        if (outlineChanged) {
            avatar.invalidateOutline();
        }
        if (avatar instanceof android.widget.ImageView) {
            android.widget.ImageView image = (android.widget.ImageView) avatar;
            android.graphics.drawable.Drawable drawable = image.getDrawable();
            if (drawable != null && !(drawable instanceof OvalClipDrawable)) {
                remember(avatar);
                image.setImageDrawable(new OvalClipDrawable(drawable));
            }
        }
    }

    /** Locate and clip the avatar object by its geometry inside this message row. */
    private static void roundChatAvatars(View item, View avatar) {
        if (avatar == null) {
            return;
        }
        roundAvatar(avatar);
        if (avatarChainDiag < 4
                && AVATAR_CHAIN_LOGGED.put(avatar, Boolean.TRUE) == null) {
            avatarChainDiag++;
            logAvatarObjectChain(item, avatar);
        }

    }

    /** Undoes the circular clip when the round-avatar setting is turned off. */
    private static void restoreAvatar(View avatar) {
        if (avatar == null) {
            return;
        }
        ViewState state = ORIGINAL.get(avatar);
        if (state == null) {
            return;
        }
        try {
            state.restore(avatar);
        } catch (Throwable ignored) {
        }
        ORIGINAL.remove(avatar);
    }

    /** Log object identity and geometry only; never inspect or emit chat text. */
    private static void logAvatarObjectChain(View item, View avatar) {
        if (!verboseDiagnostics) {
            return;
        }
        View current = avatar;
        int depth = 0;
        while (current != null && depth < 10) {
            int[] screen = new int[2];
            current.getLocationOnScreen(screen);
            View parent = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
            android.graphics.drawable.Drawable background = current.getBackground();
            String bg = "none";
            if (background instanceof android.graphics.drawable.ColorDrawable) {
                bg = "color:#" + Integer.toHexString(
                        ((android.graphics.drawable.ColorDrawable) background).getColor());
            } else if (background instanceof android.graphics.drawable.GradientDrawable) {
                bg = "gradient";
            } else if (background != null) {
                bg = "set alpha=" + background.getAlpha();
            }
            int children = current instanceof ViewGroup
                    ? ((ViewGroup) current).getChildCount() : 0;
            android.util.Log.i("WeChatGlass", "CB avatar chain depth=" + depth
                    + " object="
                    + Integer.toHexString(System.identityHashCode(current))
                    + " parent=" + (parent == null ? "none"
                    : Integer.toHexString(System.identityHashCode(parent)))
                    + " bounds=" + current.getLeft() + "," + current.getTop()
                    + "," + current.getWidth() + "x" + current.getHeight()
                    + " screen=" + screen[0] + "," + screen[1]
                    + " bg=" + bg
                    + " fg=" + (current.getForeground() != null)
                    + " clip=" + current.getClipToOutline()
                    + " oval=" + (current.getOutlineProvider() == CIRCLE_OUTLINE)
                    + " children=" + children);
            if (current == item) {
                break;
            }
            current = parent;
            depth++;
        }
    }

    private static int dp(float density, float value) {
        return Math.round(density * value);
    }

    /** Round rendered stickers in a visible message or sticker grid. */
    static void roundStickerPanel(View view, Context context) {
        roundStickers(view, context, 0, true);
    }

    /** First ImageView with a drawable inside a sticker wrapper. */
    private static android.widget.ImageView stickerImageView(View view, int depth) {
        if (view == null || depth > 3) {
            return null;
        }
        if (view instanceof android.widget.ImageView) {
            android.widget.ImageView image = (android.widget.ImageView) view;
            if (image.getDrawable() != null) {
                return image;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.ImageView found =
                        stickerImageView(group.getChildAt(i), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void roundStickers(View view, Context context, int depth) {
        roundStickers(view, context, depth, false);
    }

    private static void roundStickers(View view, Context context, int depth,
                                      boolean panelThumbnails) {
        if (view == null || depth > 16) {
            return;
        }
        boolean panelThumbnail = panelThumbnails
                && isPanelStickerThumbnail(view, context);
        if (isStickerView(view) || panelThumbnail) {
            // Softer corners than before: panel thumbnails 4dp, chat stickers 10dp.
            // With rounded corners off the sticker stays a plain square.
            final float radius = stickerRoundOn
                    ? M3Theme.dpF(context, panelThumbnail ? 4f : 10f) : 0f;
            boolean firstClip = ROUNDED_STICKERS.put(view, Boolean.TRUE) == null;

            // ImageViews are rounded through their drawable instead of clipToOutline.
            // clipToOutline would also clip the media bubble's grown background and
            // tail, which are drawn past the sticker's bounds — the same flag cannot
            // serve both, and this is what made the sticker corners turn square.
            // Animated drawables (GIF stickers) stay in the ImageView's own pipeline:
            // wrapping them adds a drawable layer on every frame and the animation
            // stutters, so those are rounded by the view outline instead.
            boolean roundedByDrawable = false;
            // Chat stickers are often a wrapper (RTChattingEmojiView) around an
            // ImageView; the drawable — and therefore the stroke — lives inside it.
            android.widget.ImageView image = stickerImageView(view, 0);
            if (image != null) {
                android.graphics.drawable.Drawable drawable = image.getDrawable();
                // Undo any animated wrap left over from older builds so playback
                // goes back to WeChat's own pipeline.
                if (drawable instanceof RoundedRectClipDrawable
                        && ((RoundedRectClipDrawable) drawable).getWrappedDrawable()
                        instanceof android.graphics.drawable.Animatable) {
                    android.graphics.drawable.Drawable inner =
                            ((RoundedRectClipDrawable) drawable).getWrappedDrawable();
                    remember(image);
                    image.setImageDrawable(inner);
                    drawable = inner;
                }
                boolean alreadyRounded = drawable instanceof RoundedRectClipDrawable
                        && ((RoundedRectClipDrawable) drawable).hasRadius(radius);
                boolean animated = drawable instanceof android.graphics.drawable.Animatable;
                // Never wrap animated drawables (GIF stickers): the extra layer
                // stalls playback. They fall back to the view-outline clip.
                if (drawable != null && !alreadyRounded && !animated) {
                    if (drawable instanceof RoundedRectClipDrawable) {
                        drawable = ((RoundedRectClipDrawable) drawable).getWrappedDrawable();
                    }
                    remember(image);
                    image.setImageDrawable(new RoundedRectClipDrawable(drawable, radius));
                    roundedByDrawable = true;
                }
            }

            if (roundedByDrawable) {
                if (view.getClipToOutline()) {
                    remember(view);
                    view.setClipToOutline(false);
                }
            } else {
                // Custom emoji views with no drawable to wrap fall back to the
                // outline clip.
                android.view.ViewOutlineProvider stickerOutline = STICKER_OUTLINES.get(view);
                if (stickerOutline == null) {
                    stickerOutline = new android.view.ViewOutlineProvider() {
                        @Override
                        public void getOutline(View target, android.graphics.Outline outline) {
                            outline.setRoundRect(0, 0, target.getWidth(), target.getHeight(), radius);
                        }
                    };
                    STICKER_OUTLINES.put(view, stickerOutline);
                }
                boolean outlineChanged = false;
                if (view.getOutlineProvider() != stickerOutline) {
                    remember(view);
                    view.setOutlineProvider(stickerOutline);
                    outlineChanged = true;
                }
                if (!view.getClipToOutline()) {
                    remember(view);
                    view.setClipToOutline(true);
                    outlineChanged = true;
                }
                if (outlineChanged) {
                    view.invalidateOutline();
                    view.invalidate();
                }
            }
            if (firstClip) {
                if (verboseDiagnostics) {
                    android.util.Log.i("WeChatGlass", "CB rounded sticker "
                            + (panelThumbnails ? "panel " : "message ")
                            + view.getClass().getName() + " " + view.getWidth()
                        + "x" + view.getHeight() + " drawable=" + roundedByDrawable);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                roundStickers(group.getChildAt(i), context, depth + 1,
                        panelThumbnails);
            }
        }
    }

    private static boolean isPanelStickerThumbnail(View view, Context context) {
        if (!(view instanceof android.widget.ImageView)
                || view.getVisibility() != View.VISIBLE
                || ((android.widget.ImageView) view).getDrawable() == null) {
            return false;
        }
        int minSide = M3Theme.dp(context, 44f);
        if (view.getWidth() < minSide || view.getHeight() < minSide) {
            return false;
        }
        float aspect = view.getWidth() / (float) view.getHeight();
        return aspect >= 0.62f && aspect <= 1.62f;
    }

    private static boolean isStickerView(View view) {
        if (view.getVisibility() != View.VISIBLE || view.getWidth() < dp(32)
                || view.getHeight() < dp(32)) {
            return false;
        }
        String name = view.getClass().getName();
        return name.contains("MMAnimateView")
                || name.contains("EmojiImageView")
                || name.contains("EmojiView")
                || name.contains("GifImageView");
    }

    /**
     * Voice messages use a dedicated ChattingRecordMvvmView wrapper. Their
     * duration text is the only text child, so the generic text-target search
     * either misses them or bubbles the duration alone.
     */
    private static boolean isVoiceMessageVisual(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return false;
        }
        String name = view.getClass().getName();
        return name.contains("ChattingRecordMvvmView")
                || name.contains("ChattingRecordView")
                || name.contains("ChattingVoiceView");
    }

    private static boolean containsVoiceVisual(View view, View avatar, int depth) {
        if (view == null || view == avatar || isDescendantOf(view, avatar)
                || depth > 20 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return false;
        }
        if (isVoiceMessageVisual(view) && view.getWidth() > 0 && view.getHeight() > 0) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsVoiceVisual(group.getChildAt(i), avatar, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The deepest sticker view under {@code view}, or {@code view} itself. */
    private static View innermostSticker(View view) {
        View best = view;
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (isStickerView(c)) {
                    View deeper = innermostSticker(c);
                    if (deeper != null) {
                        best = deeper;
                    }
                }
            }
        }
        return best;
    }

    private static boolean isOutgoingByAvatar(View avatar, int screen) {
        if (avatar == null) {
            return false;
        }
        int[] loc = new int[2];
        avatar.getLocationOnScreen(loc);
        return loc[0] + avatar.getWidth() / 2 > screen / 2;
    }

    private static View findAvatar(View item) {
        if (item == null || item.getWidth() <= 0) {
            return null;
        }
        AvatarSearch search = new AvatarSearch(item);
        findAvatar(item, search, 0);
        return search.best;
    }

    private static final class AvatarSearch {
        final int[] itemLocation = new int[2];
        final int itemWidth;
        final float density;
        View best;
        float bestScore = Float.MAX_VALUE;

        AvatarSearch(View item) {
            item.getLocationOnScreen(itemLocation);
            itemWidth = item.getWidth();
            density = item.getResources().getDisplayMetrics().density;
        }
    }

    private static void findAvatar(View view, AvatarSearch search, int depth) {
        if (view == null || depth > 24 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return;
        }
        if (view instanceof android.widget.ImageView
                && view.getWidth() > 0 && view.getHeight() > 0) {
            float width = view.getWidth();
            float height = view.getHeight();
            float sizeDp = (width + height) / (2f * search.density);
            float aspect = width / height;
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            float leftGapDp = (location[0] - search.itemLocation[0]) / search.density;
            float rightGapDp = (search.itemLocation[0] + search.itemWidth
                    - location[0] - width) / search.density;
            float edgeGapDp = Math.min(leftGapDp, rightGapDp);
            if (sizeDp >= 24f && sizeDp <= 70f
                    && aspect >= 0.84f && aspect <= 1.19f
                    && edgeGapDp >= -4f && edgeGapDp <= 64f) {
                float score = Math.abs(sizeDp - 40f)
                        + Math.abs(aspect - 1f) * 80f
                        + Math.max(0f, edgeGapDp) * 2f;
                if (score < search.bestScore) {
                    search.best = view;
                    search.bestScore = score;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                findAvatar(group.getChildAt(i), search, depth + 1);
            }
        }
    }

    private static View findBubbleTarget(View view, View item, View avatar,
                                        Context context, View best, int bestScore) {
        if (view == null || (avatar == null
                && !AntiRevokeHook.isRetainedRecallRow(item))) {
            // No avatar normally means a system notice (recall, time, 拍一拍…).
            // A retained anti-revoke row is the exception: WeChat may strip its
            // avatar while the original message content is still there.
            return best;
        }
        boolean neat = view.getClass().getName().contains("MMNeat7extView")
                || view.getClass().getName().contains("NeatTextView");
        if (neat && view.getVisibility() == View.VISIBLE
                && view.getWidth() > 0 && view.getHeight() > 0
                && isCompactMessageText(view, item, avatar, context)) {
            int score = bubbleTargetScore(view);
            if (score > bestScore) {
                best = view;
                bestScore = score;
            }
        }
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() > 0
                    && tv.getVisibility() == View.VISIBLE
                    && tv.getWidth() > 0 && tv.getHeight() > 0
                    && isCompactMessageText(tv, item, avatar, context)
                    && !isChromeText(cs.toString())
                    && !isSenderNameLabel(tv)) {
                int score = bubbleTargetScore(tv);
                if (score > bestScore) {
                    best = tv;
                    bestScore = score;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findBubbleTarget(group.getChildAt(i), item, avatar,
                        context, best, bestScore);
                if (found != null) {
                    best = found;
                    bestScore = bubbleTargetScore(found);
                }
            }
        }
        return best;
    }

    /**
     * Group chats print the sender's nickname above the bubble. It is a plain
     * {@link TextView} sitting next to the real content view (a MMNeat7extView /
     * emoji / image / video view), so it must never be treated as message text.
     */
    /** True when {@code group} holds the sender name next to the content view. */
    private static boolean containsSenderName(ViewGroup group, View target) {
        return containsSenderNameDeep(group, target, 0);
    }

    private static boolean containsSenderNameDeep(View view, View target, int depth) {
        if (view == null || view == target || depth > 10
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return false;
        }
        if (view instanceof TextView && isSenderNameLabel((TextView) view)) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsSenderNameDeep(group.getChildAt(i), target, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }
    private static boolean isSenderNameLabel(TextView candidate) {
        String own = candidate.getClass().getName();
        if (candidate.getId() == ID_SENDER_NAME) {
            return true;
        }
        if (own.contains("MMNeat7extView") || own.contains("NeatTextView")
                || own.contains("AnimImageView") || own.contains("ProgressBar")
                || own.contains("ChattingItemTranslate")) {
            return false;
        }
        android.view.ViewParent parent = candidate.getParent();
        if (!(parent instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) parent;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == candidate) {
                continue;
            }
            String name = child.getClass().getName();
            if (name.contains("MMNeat7extView") || name.contains("Emoji")
                    || name.contains("Image") || name.contains("Video")
                    || name.contains("Record") || name.contains("Voice")) {
                return true;
            }
        }
        return false;
    }
    private static boolean isCompactMessageText(View candidate, View item,
                                                View avatar, Context context) {
        if (candidate == item || candidate == avatar
                || isDescendantOf(candidate, avatar)) {
            return false;
        }
        int candidateWidth = candidate.getWidth();
        int candidateHeight = candidate.getHeight();
        View parent = candidate.getParent() instanceof View
                ? (View) candidate.getParent() : null;
        int depth = 0;
        while (parent != null && parent != item && depth++ < 10) {
            if (parent instanceof ViewGroup && parent != avatar
                    && !isDescendantOf(avatar, parent)
                    && parent.getWidth() >= candidateWidth
                    && parent.getHeight() >= candidateHeight
                    && parent.getWidth() <= item.getWidth()
                    && parent.getHeight() < item.getHeight() * 99 / 100
                    && parent.getWidth() - candidateWidth
                    <= M3Theme.dp(context, 160f)
                    && parent.getHeight() - candidateHeight
                    <= M3Theme.dp(context, 96f)) {
                return true;
            }
            parent = parent.getParent() instanceof View
                    ? (View) parent.getParent() : null;
        }
        return false;
    }

    private static int bubbleTargetScore(View view) {
        if (view == null) {
            return 0;
        }
        String name = view.getClass().getName();
        if (name.contains("MMNeat7extView") || name.contains("NeatTextView")) {
            int score = view.getWidth() * view.getHeight() * 2;
            return view.isClickable() || view.isLongClickable() ? score / 4 : score;
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            int score = view.getWidth() * Math.max(1, text == null ? 1 : text.length());
            return view.isClickable() || view.isLongClickable() ? score / 4 : score;
        }
        int score = view.getWidth() * view.getHeight() * 2;
        return view.isClickable() || view.isLongClickable() ? score / 4 : score;
    }

    /**
     * Only reshape a compact, simple text/call bubble. Rich message cards such
     * as transfers and red packets expose several text/image/action objects;
     * leave those objects and their ancestors entirely native.
     */
    private static String simpleBubbleFailure(View item, View bubble,
                                              View target, View avatar) {
        if (!isDescendantOf(target, bubble) || bubble.getWidth() <= 0
                || bubble.getHeight() <= 0) {
            return "target-not-in-sized-bubble";
        }
        int extra = dp(48f);
        if (bubble.getWidth() > target.getWidth() + dp(96f)
                || bubble.getHeight() > target.getHeight() + extra) {
            return "bubble-larger-than-target";
        }
        int textCount = countVisibleTextObjects(bubble, target, 0);
        if (textCount != 1) {
            return "bubble-text-count-" + textCount;
        }
        if (hasInteractiveContent(bubble, bubble, target, 0)) {
            return "nested-interactive-content";
        }

        View ancestor = bubble.getParent() instanceof View
                ? (View) bubble.getParent() : null;
        int depth = 0;
        while (ancestor != null && ancestor != item && depth++ < 8) {
            if (countVisibleTextObjects(ancestor, target, 0) > 2
                    || countVisibleContentImages(ancestor, avatar, 0) > 1) {
                return "ancestor-has-rich-content";
            }
            ancestor = ancestor.getParent() instanceof View
                    ? (View) ancestor.getParent() : null;
        }
        return null;
    }

    private static View findRichCardObject(View item, View avatar, View target,
                                          Context context) {
        return findRichCardObject(item, item, avatar, target, context, 0);
    }

    private static View findRichCardObject(View item, View view, View avatar,
                                          View target, Context context, int depth) {
        if (view == null || view == avatar || depth > 18
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return null;
        }
        boolean cardCandidate = view != item && view instanceof ViewGroup
                && !isDescendantOf(avatar, view)
                && view.getWidth() >= M3Theme.dp(context, 88f)
                && view.getHeight() >= M3Theme.dp(context, 36f)
                && view.getWidth() <= item.getWidth() * 96 / 100
                && view.getHeight() <= item.getHeight() * 98 / 100;
        if (cardCandidate) {
            int textCount = countVisibleTextObjects(view, target, 0);
            int imageCount = countVisibleContentImages(view, avatar, 0);
            boolean cardContent = textCount >= 2;
            cardCandidate = cardContent && imageCount <= 2
                    && hasBackgroundSurface(view, avatar, 0);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findRichCardObject(item, group.getChildAt(i), avatar,
                        target, context, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return cardCandidate ? view : null;
    }

    private static boolean hasBackgroundSurface(View view, View avatar, int depth) {
        if (view == null || view == avatar || depth > 16
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return false;
        }
        if (view.getBackground() != null) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasBackgroundSurface(group.getChildAt(i), avatar, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void styleRichCard(View card, View item, View textTarget,
                                      View avatar, Context context) {
        int screen = context.getResources().getDisplayMetrics().widthPixels;
        boolean outgoing;
        if (avatar != null) {
            outgoing = isOutgoingByAvatar(avatar, screen);
        } else {
            int[] loc = new int[2];
            card.getLocationOnScreen(loc);
            outgoing = loc[0] > screen - (loc[0] + card.getWidth());
        }

        // Transaction/red-packet cards always use the selected dark-palette
        // primary role, regardless of the current page brightness.
        M3ColorScheme cardScheme = M3ColorScheme.forContext(context, true);
        int color = bubbleColorValue;
        int textColor = readableTextColor(color);
        float radius = M3Theme.dpF(context, M3Shape.LARGE_INCREASED);
        float tail = M3Theme.dpF(context, 7f);
        BubbleDrawable shape = new BubbleDrawable(color, radius, tail, outgoing,
                bubbleTail);
        shape.setAnchor(card);
        shape.setGlass(bubbleGlass, bubbleGlassTint);
        shape.setGlassTintColor(bubbleGlassTintColor);
        clearAncestorBubbleBackgrounds(card, item, avatar);
        // Voice messages with a live transcript are one rich card. Their native
        // voice bubble is a 9-patch background on a TextView that also carries
        // the speaker icon as a compound drawable; strip that background so it
        // does not show through the glass card.
        if (containsVoiceTranslation(card, 0)) {
            View voiceBubble = findNativeVoiceBubble(card, 0);
            if (voiceBubble != null) {
                if (voiceBubble.getBackground() != null) {
                    remember(voiceBubble);
                    voiceBubble.setBackground(null);
                }
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                    voiceBubble.setBackgroundTintList(null);
                }
                if (verboseDiagnostics && VOICE_CHROME_LOGGED.put(card, Boolean.TRUE) == null) {
                    android.util.Log.i("WeChatGlass", "VOICE rich bubble="
                            + objectName(voiceBubble) + " card=" + objectName(card));
                }
            }
            // The transcript is a separate native card with its own 9-patch
            // bubble; remove that background too so only the glass card paints.
            clearVoiceTranslationBackgrounds(card, 0);
            clearVoiceAnimationBackgrounds(card, 0);
            ensureVoicePredraw(item, avatar);
        }
        BubbleDrawable previous = APPLIED.get(card);
        boolean alreadyApplied = previous != null && card.getBackground() == previous
                && previous.matches(color, radius, tail, outgoing, bubbleTail)
                && previous.glassMode() == bubbleGlass
                && previous.tintMode() == bubbleGlassTint;
        if (!alreadyApplied) {
            remember(card);
            card.setBackground(shape);
            OUR_BUBBLES.put(card, Boolean.TRUE);
            if (bubbleGlass) {
                ensureGlassLoop(card);
            }
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                card.setBackgroundTintList(null);
            }
            shape.setBounds(0, 0, card.getWidth(), card.getHeight());
            APPLIED.put(card, shape);
            if (card instanceof ViewGroup) {
                ((ViewGroup) card).setClipChildren(false);
            }
            if (card.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) card.getParent();
                remember(parent);
                parent.setClipChildren(false);
            }
        }
        applyCardTheme(card, card, avatar, textTarget, color, textColor, 0);
        styleRedPacketCard(card);
        logAppliedSurface("card", card);
    }

    /** True for the voice-transcript card (the voice row's transcript child). */
    private static boolean containsVoiceTranslation(View view, int depth) {
        if (view == null || depth > 12) {
            return false;
        }
        if (view.getClass().getName().contains("ChattingItemTranslate")) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (containsVoiceTranslation(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Event-driven guard for voice rows: pre-draw fires before the playback
     * animation view is drawn, so its native 9-patch never reaches the screen.
     */
    private static void ensureVoicePredraw(final View item, final View avatar) {
        if (item == null || VOICE_PREDRAW.containsKey(item)) {
            return;
        }
        android.view.ViewTreeObserver.OnPreDrawListener listener =
                new android.view.ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        if (!isVoiceRow(item, avatar)) {
                            removeVoicePredraw(item);
                            return true;
                        }
                        clearVoiceAnimationBackgrounds(item, 0);
                        clearVoiceTranslationBackgrounds(item, 0);
                        return true;
                    }
                };
        VOICE_PREDRAW.put(item, listener);
        item.getViewTreeObserver().addOnPreDrawListener(listener);
    }

    private static void removeVoicePredraw(View item) {
        if (item == null) {
            return;
        }
        android.view.ViewTreeObserver.OnPreDrawListener listener =
                VOICE_PREDRAW.remove(item);
        if (listener == null) {
            return;
        }
        try {
            item.getViewTreeObserver().removeOnPreDrawListener(listener);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isVoiceRow(View item, View avatar) {
        return containsVoiceVisual(item, avatar, 0)
                || containsVoiceTranslation(item, 0)
                || hasVoiceCompoundText(item, 0);
    }

    private static boolean hasVoiceCompoundText(View view, int depth) {
        if (view == null || depth > 12) {
            return false;
        }
        if (view instanceof TextView) {
            for (android.graphics.drawable.Drawable drawable
                    : ((TextView) view).getCompoundDrawables()) {
                if (drawable != null) {
                    return true;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasVoiceCompoundText(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * WeChat's voice playback view (AnimImageView) paints its own 9-patch
     * background when it becomes visible. Clear it on every pass; its animated
     * speaker drawable is a compound drawable and stays untouched.
     */
    private static void clearVoiceAnimationBackgrounds(View view, int depth) {
        if (view == null || depth > 12) {
            return;
        }
        if (view.getClass().getName().contains("AnimImageView")
                && !isOurBubble(view) && view.getBackground() != null) {
            remember(view);
            view.setBackground(null);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                view.setBackgroundTintList(null);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearVoiceAnimationBackgrounds(group.getChildAt(i), depth + 1);
            }
        }
    }

    /** The voice duration sits next to the bubble TextView as a text sibling. */
    private static boolean hasTextSibling(View view) {
        if (!(view.getParent() instanceof ViewGroup)) {
            return false;
        }
        ViewGroup parent = (ViewGroup) view.getParent();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View sibling = parent.getChildAt(i);
            if (sibling == view || !(sibling instanceof TextView)) {
                continue;
            }
            CharSequence text = ((TextView) sibling).getText();
            if (text != null && text.length() > 0) {
                return true;
            }
        }
        return false;
    }

    /** Removes the native 9-patch bubbles on the voice transcript card. */
    private static void clearVoiceTranslationBackgrounds(View view, int depth) {
        if (view == null || depth > 12) {
            return;
        }
        if (view.getClass().getName().contains("ChattingItemTranslate")
                && !isOurBubble(view) && view.getBackground() != null) {
            remember(view);
            view.setBackground(null);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                view.setBackgroundTintList(null);
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearVoiceTranslationBackgrounds(group.getChildAt(i), depth + 1);
            }
        }
    }

    /**
     * The native voice bubble: a TextView with a background and a compound
     * drawable (the speaker icon). The transcript's text view has no drawable.
     */
    private static View findNativeVoiceBubble(View view, int depth) {
        if (view == null || depth > 12) {
            return null;
        }
        // R.id.brp is the voice duration/bubble TextView in both the incoming
        // (vv) and outgoing (xe) voice layouts. Detecting it by id is stable
        // even when WeChat moves the speaker icon to AnimImageView during
        // playback or has already cleared the native 9-patch.
        if (view instanceof TextView && view.getId() == ID_VOICE_BUBBLE
                && view.getVisibility() == View.VISIBLE
                && view.getWidth() > 0 && view.getHeight() > 0) {
            return view;
        }
        if (view instanceof TextView && view.getVisibility() == View.VISIBLE
                && view.getBackground() != null) {
            android.graphics.drawable.Drawable[] drawables =
                    ((TextView) view).getCompoundDrawables();
            boolean hasIcon = false;
            for (android.graphics.drawable.Drawable drawable : drawables) {
                if (drawable != null) {
                    hasIcon = true;
                    break;
                }
            }
            if (hasIcon && hasTextSibling(view)) {
                return view;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findNativeVoiceBubble(group.getChildAt(i), depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Quote/reply rows carry their own rounded card inside the message
     * container. Painting the outer bubble leaves that inner card visible as a
     * second bubble, so flatten nested containers that have a background and
     * hold more than one text (the quote card) back to transparent.
     */
    /** White when the toggle is on, otherwise WeChat's native message colour. */
    private static void applyMessageTextColor(View target) {
        if (forceWhiteText) {
            Integer original = TEXT_ORIGINAL.get(target);
            if (original == null) {
                original = readTextColor(target);
                // A recycled row may still carry our white; remember native black
                // instead so turning the toggle off really restores it.
                if (original == null || original == 0xFFFFFFFF) {
                    original = 0xFF000000;
                }
                TEXT_ORIGINAL.put(target, original);
            }
            writeTextColor(target, 0xFFFFFFFF);
        } else {
            Integer original = TEXT_ORIGINAL.remove(target);
            if (original == null || original == 0xFFFFFFFF) {
                original = 0xFF000000;
            }
            writeTextColor(target, original);
        }
    }

    private static Integer readTextColor(View view) {
        if (view instanceof TextView) {
            return ((TextView) view).getCurrentTextColor();
        }
        try {
            Object value = view.getClass().getMethod("getCurrentTextColor").invoke(view);
            return value instanceof Integer ? (Integer) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeTextColor(View view, int color) {
        if (view instanceof TextView) {
            ((TextView) view).setTextColor(color);
            return;
        }
        try {
            view.getClass().getMethod("setTextColor", int.class).invoke(view, color);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Red packet cards put a PAG animation layer over the card icon, which is why
     * replacing the ImageView alone had no visible effect (and hit transfers
     * instead). Only cards that own a PAG layer are touched: the animation is
     * made invisible and the icon becomes the themed gift glyph.
     */
    private static void styleRedPacketCard(View card) {
        if (!redPacketIconOn) {
            restoreNativeRedPacket();
            return;
        }
        if (!hasPagLayer(card, 0)) {
            return;
        }
        hidePagLayer(card, 0);
        replaceCardIcon(card, 0);
    }

    /** Puts the PAG layer and the original icon back when the toggle is off. */
    private static void restoreNativeRedPacket() {
        if (PAG_HIDDEN.isEmpty() && ICON_ORIGINAL.isEmpty()) {
            return;
        }
        for (View view : PAG_HIDDEN.keySet()) {
            if (view != null) {
                view.setVisibility(View.VISIBLE);
            }
        }
        for (java.util.Map.Entry<android.widget.ImageView,
                android.graphics.drawable.Drawable> entry : ICON_ORIGINAL.entrySet()) {
            android.widget.ImageView image = entry.getKey();
            if (image != null) {
                image.setImageDrawable(entry.getValue());
            }
        }
        PAG_HIDDEN.clear();
        ICON_ORIGINAL.clear();
        CARD_ICONS.clear();
    }

    private static boolean hasPagLayer(View root, int depth) {
        if (root == null || depth > 6) {
            return false;
        }
        if (root.getClass().getName().contains("PAGView")) {
            return true;
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasPagLayer(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void hidePagLayer(View root, int depth) {
        if (root == null || depth > 6) {
            return;
        }
        if (root.getClass().getName().contains("PAGView")) {
            PAG_HIDDEN.put(root, Boolean.TRUE);
            if (root.getVisibility() != View.INVISIBLE) {
                root.setVisibility(View.INVISIBLE);
            }
            return;
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                hidePagLayer(group.getChildAt(i), depth + 1);
            }
        }
    }

    private static void replaceCardIcon(View root, int depth) {
        if (root == null || depth > 6) {
            return;
        }
        if (root instanceof android.widget.ImageView) {
            android.widget.ImageView image = (android.widget.ImageView) root;
            if (CARD_ICONS.containsKey(image)) {
                return;
            }
            int w = image.getWidth();
            int h = image.getHeight();
            if (w > 0 && h > 0 && w <= M3Theme.dp(image.getContext(), 48f)
                    && image.getDrawable() != null) {
                CARD_ICONS.put(image, Boolean.TRUE);
                ICON_ORIGINAL.put(image, image.getDrawable());
                // WeChat tints card icons with the bubble/text colour; a tint
                // would repaint the themed glyph black, so clear it first.
                image.setImageTintList(null);
                image.setColorFilter(null);
                image.setImageDrawable(new ThemedIconDrawable(0xFFFFFFFF));
            }
            return;
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                replaceCardIcon(group.getChildAt(i), depth + 1);
            }
        }
    }

    private static final java.util.WeakHashMap<View, Boolean> CARD_ICONS =
            new java.util.WeakHashMap<>();

    /**
     * Red-packet / transfer cards carry a small coloured glyph. Replace it with a
     * flat white silhouette: the original shape is rasterised and every colour is
     * forced to white, which is the simplest monochrome form of the icon.
     */
    private static void tintCardIcons(View root, Context context, int depth) {
        if (root == null || depth > 4) {
            return;
        }
        if (root instanceof android.widget.ImageView) {
            android.widget.ImageView image = (android.widget.ImageView) root;
            if (CARD_ICONS.containsKey(image)) {
                return;
            }
            int w = image.getWidth();
            int h = image.getHeight();
            int min = M3Theme.dp(context, 12f);
            int max = M3Theme.dp(context, 48f);
            if (w >= min && w <= max && h >= min && h <= max) {
                android.graphics.drawable.Drawable drawable = image.getDrawable();
                if (drawable != null) {
                    CARD_ICONS.put(image, Boolean.TRUE);
                    image.setImageDrawable(new ThemedIconDrawable(0xFFFFFFFF));
                }
            }
            return;
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                tintCardIcons(group.getChildAt(i), context, depth + 1);
            }
        }
    }

    private static android.graphics.drawable.Drawable whiteSilhouette(
            Context context, android.graphics.drawable.Drawable source, int size) {
        try {
            android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                    Math.max(1, size), Math.max(1, size),
                    android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
            android.graphics.drawable.Drawable copy = source.getConstantState() != null
                    ? source.getConstantState().newDrawable() : source;
            copy.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            copy.draw(canvas);
            canvas.drawColor(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
            return new android.graphics.drawable.BitmapDrawable(
                    context.getResources(), bitmap);
        } catch (Throwable t) {
            return source;
        }
    }

    private static final java.util.WeakHashMap<View, Boolean> CARD_DUMPED =
            new java.util.WeakHashMap<>();

    /** Diagnostic: prints a rich card's object tree once, to locate its icon. */
    private static void dumpRichCardTree(View root, int depth) {
        if (!verboseDiagnostics || root == null || depth > 5) {
            return;
        }
        if (depth == 0) {
            if (CARD_DUMPED.containsKey(root)) {
                return;
            }
            CARD_DUMPED.put(root, Boolean.TRUE);
        }
        StringBuilder sb = new StringBuilder("card[")
                .append(depth).append("] ")
                .append(root.getClass().getName())
                .append(" id=0x").append(Integer.toHexString(root.getId()))
                .append(' ').append(root.getWidth()).append('x').append(root.getHeight());
        android.graphics.drawable.Drawable bg = root.getBackground();
        if (bg != null) {
            sb.append(" bg=").append(bg.getClass().getSimpleName());
        }
        if (root instanceof android.widget.ImageView) {
            android.graphics.drawable.Drawable d =
                    ((android.widget.ImageView) root).getDrawable();
            sb.append(" img=").append(d == null ? "null" : d.getClass().getSimpleName());
        }
        android.util.Log.i("WeChatGlassCard", sb.toString());
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                dumpRichCardTree(group.getChildAt(i), depth + 1);
            }
        }
    }

    // ---------------------------------------------------------------------
    // Quote messages: the reply text and the quoted card are separate native
    // bubbles in WeChat's layout.  Style their lowest common ancestor as the
    // single outer bubble and flatten every native background underneath it.
    // ---------------------------------------------------------------------

    private static QuoteRecord quoteForItem(View item, View avatar, Context context) {
        if (item == null || avatar == null) {
            return null;
        }
        QuoteRecord record = QUOTE_RECORDS.get(item);
        if (isQuoteRecordValid(record, item)) {
            return record;
        }
        QUOTE_RECORDS.remove(item);
        View main = findMainNeatText(item, avatar);
        if (main == null) {
            return null;
        }
        View quote = findQuoteCard(item, main, avatar, context, 0);
        if (quote == null) {
            return null;
        }
        View outer = lowestCommonAncestor(main, quote);
        if (outer == null || outer == item || outer == avatar
                || isDescendantOf(avatar, outer)) {
            return null;
        }
        if (countVisibleTextObjects(outer, main, 0) < 2
                || countVisibleContentImages(outer, avatar, 0) > 2) {
            return null;
        }
        record = new QuoteRecord(outer, main, quote);
        QUOTE_RECORDS.put(item, record);
        return record;
    }

    private static boolean isQuoteRecordValid(QuoteRecord record, View item) {
        if (record == null || item == null || record.outer == null
                || record.mainText == null || record.quoteCard == null) {
            return false;
        }
        View outer = record.outer;
        return isDescendantOf(outer, item)
                && outer.getVisibility() == View.VISIBLE
                && outer.getAlpha() > 0f
                && isDescendantOf(record.mainText, outer)
                && isDescendantOf(record.quoteCard, outer)
                && countVisibleTextObjects(record.quoteCard, record.mainText, 0) > 0;
    }

    private static View findMainNeatText(View root, View avatar) {
        View[] best = new View[1];
        int[] bestScore = new int[1];
        findMainNeatText(root, avatar, best, bestScore, 0);
        return best[0];
    }

    private static void findMainNeatText(View view, View avatar, View[] best,
                                         int[] bestScore, int depth) {
        if (view == null || view == avatar || isDescendantOf(view, avatar)
                || depth > 18 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return;
        }
        String name = view.getClass().getName();
        if ((name.contains("MMNeat7extView") || name.contains("NeatTextView"))
                && view.getWidth() > 0 && view.getHeight() > 0) {
            int score = view.getWidth() * view.getHeight();
            if (view.getBackground() != null) {
                score *= 2;
            }
            if (score > bestScore[0]) {
                best[0] = view;
                bestScore[0] = score;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                findMainNeatText(group.getChildAt(i), avatar, best, bestScore, depth + 1);
            }
        }
    }

    /**
     * Finds a nested backgrounded card that holds the quoted preview.  It has
     * to be a ViewGroup; this deliberately skips standalone backgrounded
     * TextViews (WeChat uses one for small tail labels on normal messages).
     */
    private static View findQuoteCard(View view, View mainText, View avatar,
                                      Context context, int depth) {
        if (view == null || view == mainText || view == avatar
                || isDescendantOf(view, avatar) || isDescendantOf(view, mainText)
                || depth > 18 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return null;
        }
        if (!isDescendantOf(mainText, view)
                && view instanceof ViewGroup
                && view.getBackground() != null
                && view.getWidth() >= M3Theme.dp(context, 24f)
                && view.getHeight() >= M3Theme.dp(context, 16f)
                && countVisibleTextObjects(view, mainText, 0) >= 1) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findQuoteCard(group.getChildAt(i), mainText, avatar,
                        context, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static View lowestCommonAncestor(View first, View second) {
        if (first == null || second == null) {
            return null;
        }
        HashSet<View> ancestors = new HashSet<>();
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

    private static boolean styleQuoteBubble(QuoteRecord record, View item,
                                            View avatar, Context context) {
        if (record == null || record.outer == null) {
            return false;
        }
        View outer = record.outer;
        if (outer.getVisibility() != View.VISIBLE || outer.getAlpha() <= 0f
                || outer.getWidth() <= 0 || outer.getHeight() <= 0) {
            return false;
        }
        int screen = context.getResources().getDisplayMetrics().widthPixels;
        boolean outgoing = avatar != null ? isOutgoingByAvatar(avatar, screen)
                : outer.getLeft() > screen - outer.getRight();
        clearDescendantBubbleBackgrounds(outer, avatar, true, 0);
        clearAncestorBubbleBackgrounds(outer, item, avatar);
        int color = bubbleColorValue;
        float radius = M3Theme.dpF(context, M3Shape.LARGE_INCREASED);
        float tail = M3Theme.dpF(context, 7f);
        BubbleDrawable shape = new BubbleDrawable(color, radius, tail, outgoing,
                bubbleTail);
        shape.setAnchor(outer);
        shape.setGlass(bubbleGlass, bubbleGlassTint);
        shape.setGlassTintColor(bubbleGlassTintColor);
        BubbleDrawable previous = APPLIED.get(outer);
        boolean already = previous != null && outer.getBackground() == previous
                && previous.matches(color, radius, tail, outgoing, bubbleTail)
                && previous.glassMode() == bubbleGlass
                && previous.tintMode() == bubbleGlassTint
                && previous.glassTintColor() == bubbleGlassTintColor;
        if (!already) {
            remember(outer);
            outer.setBackground(shape);
            OUR_BUBBLES.put(outer, Boolean.TRUE);
            if (bubbleGlass) {
                ensureGlassLoop(outer);
            }
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                outer.setBackgroundTintList(null);
            }
            shape.setBounds(0, 0, outer.getWidth(), outer.getHeight());
            outer.invalidate();
            APPLIED.put(outer, shape);
            outer.setPadding(M3Theme.dp(context, 14f), M3Theme.dp(context, 10f),
                    M3Theme.dp(context, 14f), M3Theme.dp(context, 10f));
            outer.requestLayout();
            if (outer.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) outer.getParent();
                remember(parent);
                parent.setClipChildren(false);
            }
            if (outer instanceof ViewGroup) {
                remember(outer);
                ((ViewGroup) outer).setClipChildren(false);
            }
        }
        applyBubbleTextColors(outer, avatar, 0);
        logAppliedSurface("quote", outer);
        updateMessageTime(item, outer, avatar, context);
        return true;
    }

    private static void clearDescendantBubbleBackgrounds(View root, View avatar,
                                                         boolean includeImages,
                                                         int depth) {
        if (!(root instanceof ViewGroup) || depth > 18) {
            return;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            clearDescendantBubbleBackground(group.getChildAt(i), avatar,
                    includeImages, depth + 1);
        }
    }

    private static void clearDescendantBubbleBackground(View view, View avatar,
                                                        boolean includeImages,
                                                        int depth) {
        if (view == null || view == avatar || isDescendantOf(view, avatar)
                || depth > 18) {
            return;
        }
        boolean skip = false;
        if (view instanceof android.view.SurfaceView
                || view instanceof android.view.TextureView) {
            skip = true;
        } else if (view instanceof android.widget.ImageView) {
            android.widget.ImageView image = (android.widget.ImageView) view;
            // Small quote icons may own a background; real content images must
            // keep theirs.  A no-drawable ImageView is only a decorative layer.
            skip = !includeImages || image.getDrawable() != null;
        }
        if (!skip && view.getBackground() != null) {
            remember(view);
            view.setBackground(null);
        }
        if (!skip && view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearDescendantBubbleBackground(group.getChildAt(i), avatar,
                        includeImages, depth + 1);
            }
        }
    }

    /** Removes one of our bubbles and puts the view's native state back. */
    private static void restoreOurBubble(View view) {
        if (view == null) {
            return;
        }
        APPLIED.remove(view);
        OUR_BUBBLES.remove(view);
        ViewState original = ORIGINAL.remove(view);
        boolean restored = false;
        if (original != null) {
            try {
                original.restore(view);
                restored = true;
            } catch (Throwable ignored) {
            }
        }
        if (!restored) {
            try {
                view.setBackground(null);
                if (android.os.Build.VERSION.SDK_INT >= 21) {
                    view.setBackgroundTintList(null);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Group chats wrap the sender nickname and the message in nested
     * containers. Earlier passes could bubble that outer wrapper (the name is
     * then painted inside the bubble and the real content keeps its native
     * 9-patch). When the proper inner bubble is resolved, remove any of our
     * bubbles on its ancestors and on the nickname itself.
     */
    private static void clearLegacyGroupBubbles(View item, View target, View bubble,
                                                View avatar) {
        if (item == null || target == null) {
            return;
        }
        View current = target;
        while (current != null && current != item) {
            if (current != bubble && current != avatar
                    && !isDescendantOf(avatar, current) && isOurBubble(current)) {
                restoreOurBubble(current);
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
        clearSenderNameBubbles(item, item, avatar, 0);
    }

    /**
     * The nickname and the content live in nested containers. A nickname must
     * never carry our bubble, and any wrapper that contains it must not either.
     */
    private static void clearSenderNameBubbles(View view, View item, View avatar,
                                               int depth) {
        if (view == null || view == avatar || depth > 18
                || view.getVisibility() != View.VISIBLE) {
            return;
        }
        if (view instanceof TextView && view.getId() == ID_SENDER_NAME) {
            View current = view;
            while (current != null && current != item) {
                if (current != avatar && isOurBubble(current)) {
                    restoreOurBubble(current);
                }
                current = current.getParent() instanceof View
                        ? (View) current.getParent() : null;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearSenderNameBubbles(group.getChildAt(i), item, avatar, depth + 1);
            }
        }
    }

    private static void clearAncestorBubbleBackgrounds(View bubble, View item,
                                                       View avatar) {
        if (bubble == null || item == null || avatar == null) {
            return;
        }
        View current = bubble.getParent() instanceof View
                ? (View) bubble.getParent() : null;
        int depth = 0;
        while (current != null && current != item && depth++ < 18) {
            if (!isDescendantOf(avatar, current) && !isOurBubble(current)
                    && current.getBackground() != null) {
                remember(current);
                current.setBackground(null);
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
    }

    private static void applyBubbleTextColors(View view, View avatar, int depth) {
        if (view == null || view == avatar || isDescendantOf(view, avatar)
                || depth > 18 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return;
        }
        String name = view.getClass().getName();
        if (view instanceof TextView
                || name.contains("MMNeat7extView") || name.contains("NeatTextView")) {
            remember(view);
            try {
                applyMessageTextColor(view);
            } catch (Throwable ignored) {
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyBubbleTextColors(group.getChildAt(i), avatar, depth + 1);
            }
        }
    }

    private static void flattenNestedBubbles(View bubble, View content) {
        if (bubble instanceof ViewGroup) {
            flattenNested(bubble, content, 0);
        }
    }

    private static void flattenNested(View root, View content, int depth) {
        if (depth > 4 || !(root instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child == content) {
                continue;
            }
            String name = child.getClass().getSimpleName();
            if (name.contains("Image") || name.contains("Avatar")) {
                continue;
            }
            if (!(child instanceof TextView) && child.getBackground() != null
                    && countTextViews(child, 0) >= 2) {
                remember(child);
                child.setBackground(null);
            }
            flattenNested(child, content, depth + 1);
        }
    }

    private static int countTextViews(View view, int depth) {
        if (view == null || depth > 4) {
            return 0;
        }
        int count = view instanceof TextView ? 1 : 0;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                count += countTextViews(group.getChildAt(i), depth + 1);
            }
        }
        return count;
    }

    /** Removes the bubble painted on a media view (the setting was turned off). */
    private static void clearMediaBubble(View media) {
        if (media == null) {
            return;
        }
        if (media.getBackground() instanceof BubbleDrawable) {
            media.setBackground(null);
            media.invalidate();
        }
        APPLIED.remove(media);
    }

    private static void styleMediaBubble(View media, View item, View avatar,
                                         Context context) {
        int screen = context.getResources().getDisplayMetrics().widthPixels;
        boolean outgoing;
        if (avatar != null) {
            outgoing = isOutgoingByAvatar(avatar, screen);
        } else {
            int[] loc = new int[2];
            media.getLocationOnScreen(loc);
            outgoing = loc[0] > screen - (loc[0] + media.getWidth());
        }
        M3ColorScheme scheme = M3ColorScheme.forContext(context, true);
        int color = bubbleColorValue;
        float radius = M3Theme.dpF(context, M3Shape.LARGE_INCREASED);
        float tail = M3Theme.dpF(context, 7f);
        // The bubble is the media's own background, grown past the media's bounds
        // by ~5.9% on each side (≈ +25% area). No view is added to the row, so
        // WeChat's layout is untouched and the media stays exactly where it is —
        // this is what keeps it centred and stops the "shifted up" regression the
        // sibling-view approach introduced.
        float outsetX = media.getWidth() * 0.059f;
        float outsetY = media.getHeight() * 0.059f;
        BubbleDrawable shape = new BubbleDrawable(color, radius, tail, outgoing,
                outsetX, outsetY, bubbleTail);
        shape.setAnchor(media);
        shape.setGlass(bubbleGlass, bubbleGlassTint);
        shape.setGlassTintColor(bubbleGlassTintColor);
        clearMediaVisualBackgrounds(media, media, avatar, context, 0);
        boolean voiceMedia = containsVoiceVisual(media, avatar, 0);
        boolean voiceRow = voiceMedia || containsVoiceVisual(item, avatar, 0);
        if (voiceMedia) {
            // Voice rows often carry WeChat's own rounded background on a
            // child holder rather than on the ImageView-like visual. Strip the
            // whole voice subtree so the native bubble does not show through.
            clearVoiceChromeBackgrounds(media, avatar, 0);
        }
        if (voiceRow) {
            // The native voice bubble is a 9-patch background on
            // ChattingRecordMvvmView in some layouts and on an inner holder in
            // others. Clear from the actual voice visual in both directions,
            // and do not depend on an avatar being present.
            View voice = findVoiceVisual(item, avatar, 0);
            if (voice != null) {
                clearVoiceChromeBackgrounds(voice, avatar, 0);
                clearVoiceAncestorBackgrounds(voice, item, avatar);
            } else {
                clearVoiceAncestorBackgrounds(media, item, avatar);
            }
            clearVoiceAnimationBackgrounds(item, 0);
            ensureVoicePredraw(item, avatar);
            if (verboseDiagnostics && VOICE_CHROME_LOGGED.put(media, Boolean.TRUE) == null) {
                android.util.Log.i("WeChatGlass", "VOICE chrome media="
                        + objectName(media) + " voice=" + objectName(voice)
                        + " avatar=" + objectName(avatar));
            }
        }
        clearAncestorBubbleBackgrounds(media, item, avatar);
        // roundStickers re-enables clipToOutline every pass; it clips the grown
        // bubble (and the tail above the media) back to the media's bounds, so it
        // must be cleared here every pass, before the early-return below.
        if (media.getClipToOutline()) {
            remember(media);
            media.setClipToOutline(false);
        }
        View wrap = media.getParent() instanceof View ? (View) media.getParent() : null;
        if (wrap != null && wrap.getClipToOutline()) {
            remember(wrap);
            wrap.setClipToOutline(false);
        }
        BubbleDrawable previous = APPLIED.get(media);
        if (previous != null && media.getBackground() == previous
                && previous.matches(color, radius, tail, outgoing, outsetX, outsetY,
                        bubbleTail)
                && previous.glassMode() == bubbleGlass
                && previous.tintMode() == bubbleGlassTint
                && previous.glassTintColor() == bubbleGlassTintColor) {
            return;
        }
        remember(media);
        media.setBackground(shape);
        OUR_BUBBLES.put(media, Boolean.TRUE);
        if (bubbleGlass) {
            ensureGlassLoop(media);
        }
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            media.setBackgroundTintList(null);
        }
        shape.setBounds(0, 0, media.getWidth(), media.getHeight());
        media.invalidate();
        APPLIED.put(media, shape);
        unclipMediaAncestors(media, item);
        watchMedia(media, item, avatar, context);
        logAppliedSurface("media", media);
    }

    /** Lets the grown media bubble draw past its own bounds up to the row. */
    private static void unclipMediaAncestors(View media, View item) {
        // Unclip from the media up to and including the row, then one level
        // above it (the list) so the grown corners are never cut by a clip.
        View v = media;
        int guard = 0;
        while (v != null && guard++ < 8) {
            if (v instanceof ViewGroup && ((ViewGroup) v).getClipChildren()) {
                remember(v);
                ((ViewGroup) v).setClipChildren(false);
            }
            if (v == item) {
                android.view.ViewParent up = v.getParent();
                View list = up instanceof View ? (View) up : null;
                if (list instanceof ViewGroup && ((ViewGroup) list).getClipChildren()) {
                    remember(list);
                    ((ViewGroup) list).setClipChildren(false);
                }
                break;
            }
            android.view.ViewParent p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
    }

    /** Media containers we keep a layout watcher on, so bubbles re-apply on load. */
    private static final WeakHashMap<View, View.OnLayoutChangeListener> MEDIA_WATCHERS =
            new WeakHashMap<>();
    /** The media object each row currently has its bubble on; keyed by the row. */
    private static final WeakHashMap<View, View> MEDIA_TARGET = new WeakHashMap<>();
    /** The bubble ring view for each media object. */
    private static final WeakHashMap<View, View> MEDIA_BUBBLE = new WeakHashMap<>();
    /** The ring currently attached to each row (for recycled-row cleanup). */
    private static final WeakHashMap<View, View> ROW_BUBBLE = new WeakHashMap<>();
    /** Quote rows keep the main text and quoted card inside one outer bubble. */
    private static final WeakHashMap<View, QuoteRecord> QUOTE_RECORDS =
            new WeakHashMap<>();

    private static final class QuoteRecord {
        final View outer;
        final View mainText;
        final View quoteCard;

        QuoteRecord(View outer, View mainText, View quoteCard) {
            this.outer = outer;
            this.mainText = mainText;
            this.quoteCard = quoteCard;
        }
    }
    /** Our own ring views, so the media scans never mistake them for media. */
    private static final WeakHashMap<View, Boolean> OUR_BUBBLES = new WeakHashMap<>();

    private static boolean isOurBubble(View view) {
        return view != null
                && (OUR_BUBBLES.containsKey(view)
                || view.getBackground() instanceof BubbleDrawable);
    }

    private static String prop(String key) {
        try {
            Object v = Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class, String.class)
                    .invoke(null, key, "");
            return v instanceof String ? (String) v : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Cheap structure signature so a recycled row is re-dumped when re-bound. */
    private static String treeSignature(View view, int depth) {
        if (view == null || depth > 3) {
            return "";
        }
        StringBuilder signature = new StringBuilder();
        signature.append(view.getClass().getName()).append(':')
                .append(view.getId()).append(':')
                .append(view.getWidth()).append('x').append(view.getHeight()).append(';');
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                signature.append(treeSignature(group.getChildAt(i), depth + 1));
            }
        }
        return signature.toString();
    }

    /** Full subtree dump of a message row, gated by debug.wxglass.media.tree=1. */
    private static void dumpMediaTree(View view, int depth) {
        if (view == null || depth > 9) {
            return;
        }
        android.graphics.drawable.Drawable bg = view.getBackground();
        StringBuilder sb = new StringBuilder("MT ");
        for (int i = 0; i < depth; i++) {
            sb.append("  ");
        }
        sb.append(view.getClass().getSimpleName())
                .append(" id=0x").append(Integer.toHexString(view.getId()))
                .append(" pos=").append(view.getLeft()).append(',').append(view.getTop())
                .append(" ty=").append(view.getTranslationY())
                .append(' ').append(view.getWidth()).append('x').append(view.getHeight())
                .append(" vis=").append(view.getVisibility())
                .append(" clip=").append(view.getClipToOutline())
                .append(" bg=").append(bg == null ? "null"
                        : bg.getClass().getSimpleName() + "@"
                        + Integer.toHexString(System.identityHashCode(bg)));
        android.util.Log.i("WeChatGlass", sb.toString());
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) {
                dumpMediaTree(g.getChildAt(i), depth + 1);
            }
        }
    }

    /**
     * The media (image/video/sticker) is bound asynchronously: its container's
     * size — and sometimes the container object itself — changes after the poll
     * styled it, which is the timing window where a bubble applied to a
     * placeholder never covers the settled media. Re-assert the bubble the
     * moment the container lays out again, instead of waiting up to 600ms (or
     * missing a swapped view until the next pass).
     */
    private static void watchMedia(final View media, final View item,
                                   final View avatar, final Context context) {
        if (media == null || MEDIA_WATCHERS.containsKey(media)) {
            return;
        }
        View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                media.post(new Runnable() {
                    @Override
                    public void run() {
                        styleMediaBubble(media, item, avatar, context);
                    }
                });
            }
        };
        MEDIA_WATCHERS.put(media, listener);
        media.addOnLayoutChangeListener(listener);
    }

    private static void clearMediaVisualBackgrounds(View view, View root,
                                                     View avatar, Context context,
                                                     int depth) {
        if (view == null || view == avatar || isDescendantOf(view, avatar)
                || depth > 18 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return;
        }
        if (view != root && isMediaVisual(view, context)
                && view.getBackground() != null) {
            remember(view);
            view.setBackground(null);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearMediaVisualBackgrounds(group.getChildAt(i), root, avatar,
                        context, depth + 1);
            }
        }
    }

    /**
     * Remove the native voice-message chrome below the selected bubble
     * container. The speaker icon keeps its drawable; only view backgrounds
     * (WeChat's rounded voice bubble) are cleared.
     */
    private static void clearVoiceChromeBackgrounds(View view, View avatar, int depth) {
        if (view == null || view == avatar || depth > 18
                || isDescendantOf(view, avatar)) {
            return;
        }
        if (!isOurBubble(view) && view.getBackground() != null) {
            remember(view);
            view.setBackground(null);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                clearVoiceChromeBackgrounds(group.getChildAt(i), avatar, depth + 1);
            }
        }
    }

    /** First visible ChattingRecord/ChattingVoice visual inside the row. */
    private static View findVoiceVisual(View view, View avatar, int depth) {
        if (view == null || view == avatar || depth > 20
                || isDescendantOf(view, avatar)
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return null;
        }
        if (isVoiceMessageVisual(view) && view.getWidth() > 0 && view.getHeight() > 0) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findVoiceVisual(group.getChildAt(i), avatar, depth + 1);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Clears native voice backgrounds above the voice visual, up to the row. */
    private static void clearVoiceAncestorBackgrounds(View voice, View item, View avatar) {
        if (voice == null || item == null) {
            return;
        }
        View current = voice.getParent() instanceof View ? (View) voice.getParent() : null;
        int guard = 0;
        while (current != null && current != item && guard++ < 18) {
            if (!isDescendantOf(current, avatar) && !isOurBubble(current)
                    && current.getBackground() != null) {
                remember(current);
                current.setBackground(null);
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
    }

    /**
     * The custom bubble view currently applied to this row's message. Usually an
     * ancestor of the content; for media it can be a descendant instead, so fall
     * back to the largest applied bubble in the row.
     */
    static View appliedBubbleFor(View row, View anchor) {
        if (row == null) {
            return null;
        }
        View current = anchor;
        while (current != null) {
            if (APPLIED.containsKey(current)) {
                return current;
            }
            if (current == row) {
                break;
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
        View best = null;
        long bestArea = 0;
        java.util.ArrayDeque<View> stack = new java.util.ArrayDeque<>();
        stack.push(row);
        while (!stack.isEmpty()) {
            View view = stack.pop();
            if (APPLIED.containsKey(view)) {
                long area = (long) view.getWidth() * view.getHeight();
                if (area > bestArea) {
                    best = view;
                    bestArea = area;
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) {
                    stack.push(group.getChildAt(i));
                }
            }
        }
        return best;
    }

    /** Visual outset of an applied bubble, so callers can measure its real edge. */
    static float appliedOutsetX(View bubble) {
        BubbleDrawable drawable = bubble == null ? null : APPLIED.get(bubble);
        return drawable == null ? 0f : drawable.outsetX();
    }

    private static boolean isMediaVisual(View view, Context context) {
        if (isOurBubble(view)) {
            return false;
        }
        int width = view.getWidth();
        int height = view.getHeight();
        if (width <= 0 || height <= 0) {
            return false;
        }
        return view instanceof android.widget.ImageView
                && width >= M3Theme.dp(context, 72f)
                && height >= M3Theme.dp(context, 56f)
                || view instanceof android.view.SurfaceView
                && width >= M3Theme.dp(context, 72f)
                && height >= M3Theme.dp(context, 56f)
                || view instanceof android.view.TextureView
                && width >= M3Theme.dp(context, 72f)
                && height >= M3Theme.dp(context, 56f)
                || isStickerView(view);
    }

    private static void logAppliedSurface(String kind, View view) {
        if (!verboseDiagnostics || view == null) {
            return;
        }
        android.graphics.drawable.Drawable background = view.getBackground();
        android.graphics.drawable.Drawable foreground = android.os.Build.VERSION.SDK_INT < 23
                ? null : view.getForeground();
        String childState = "-";
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            StringBuilder children = new StringBuilder();
            for (int i = 0; i < group.getChildCount() && i < 8; i++) {
                View child = group.getChildAt(i);
                if (i > 0) children.append('|');
                android.graphics.drawable.Drawable childBg = child.getBackground();
                children.append(child.getClass().getSimpleName())
                        .append('@').append(child.getWidth()).append('x')
                        .append(child.getHeight()).append("/bg=")
                        .append(childBg == null ? "-" : childBg.getClass().getSimpleName())
                        .append("/vis=").append(child.getVisibility());
            }
            childState = children.toString();
        }
        String signature = kind + ":bg="
                + (background == null ? "-" : background.getClass().getSimpleName()
                + "@" + Integer.toHexString(System.identityHashCode(background)))
                + ",color=" + (background instanceof BubbleDrawable
                ? "#" + Integer.toHexString(((BubbleDrawable) background).fillColor()) : "-")
                + ",bounds=" + (background == null ? "-" : background.getBounds().toShortString())
                + ",fg=" + (foreground == null ? "-"
                : foreground.getClass().getSimpleName())
                + ",tint=" + (android.os.Build.VERSION.SDK_INT < 21
                || view.getBackgroundTintList() == null ? "-" : "set")
                + ",clip=" + view.getClipToOutline()
                + ",attached=" + view.isAttachedToWindow()
                + ",size=" + view.getWidth() + "x" + view.getHeight()
                + ",children=" + childState;
        if (signature.equals(APPLIED_DIAGNOSTICS.get(view))) {
            return;
        }
        APPLIED_DIAGNOSTICS.put(view, signature);
        android.util.Log.i("WeChatGlass", "CB applied " + signature);
    }

    private static void applyCardTheme(View view, View root, View avatar,
                                       View textTarget, int backgroundColor,
                                       int textColor, int depth) {
        if (view == null || view == avatar || depth > 18
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return;
        }
        if (view != root && view.getBackground() != null
                && android.os.Build.VERSION.SDK_INT >= 21) {
            android.content.res.ColorStateList tint = view.getBackgroundTintList();
            if (tint == null || tint.getDefaultColor() != backgroundColor) {
                remember(view);
                view.setBackgroundTintList(
                        android.content.res.ColorStateList.valueOf(backgroundColor));
            }
        }
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            if (text.getCurrentTextColor() != textColor) {
                remember(text);
                text.setTextColor(textColor);
            }
        } else if (view == textTarget) {
            remember(view);
            ViewState original = ORIGINAL.get(view);
            if (original != null && original.reflectedTextColor != null) {
                try {
                    view.getClass().getMethod("setTextColor", int.class)
                            .invoke(view, textColor);
                } catch (Throwable ignored) {
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyCardTheme(group.getChildAt(i), root, avatar, textTarget,
                        backgroundColor, textColor, depth + 1);
            }
        }
    }

    private static boolean isDescendantOf(View view, View ancestor) {
        View current = view;
        while (current != null) {
            if (current == ancestor) {
                return true;
            }
            current = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
        }
        return false;
    }

    private static int countVisibleTextObjects(View view, View target, int depth) {
        if (view == null || depth > 16 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return 0;
        }
        int count = 0;
        if (view == target) {
            count++;
        } else if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            if (text != null && text.length() > 0 && !isChromeText(text.toString())) {
                count++;
            }
        }
        if (count >= 3 || !(view instanceof ViewGroup)) {
            return count;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount() && count < 3; i++) {
            count += countVisibleTextObjects(group.getChildAt(i), target, depth + 1);
        }
        return Math.min(count, 3);
    }

    private static int countVisibleContentImages(View view, View avatar, int depth) {
        if (view == null || view == avatar || isDescendantOf(view, avatar) || depth > 16
                || view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0f) {
            return 0;
        }
        int count = view instanceof android.widget.ImageView
                && view.getWidth() > 0 && view.getHeight() > 0 ? 1 : 0;
        if (count >= 2 || !(view instanceof ViewGroup)) {
            return count;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount() && count < 2; i++) {
            count += countVisibleContentImages(group.getChildAt(i), avatar, depth + 1);
        }
        return Math.min(count, 2);
    }

    private static boolean hasInteractiveContent(View view, View root,
                                                  View target, int depth) {
        if (view == null || depth > 16 || view.getVisibility() != View.VISIBLE
                || view.getAlpha() <= 0f) {
            return false;
        }
        if (view != root && view != target
                && (view.isClickable() || view.isLongClickable())) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasInteractiveContent(group.getChildAt(i), root, target, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static View contentContainer(View item, TextView text) {
        View parent = text.getParent() instanceof View ? (View) text.getParent() : null;
        View best = parent;
        while (parent != null && parent != item) {
            String n = parent.getClass().getSimpleName();
            if (n.contains("Avatar") || n.contains("Mask") || n.contains("CheckBox")) {
                break;
            }
            if (parent.getWidth() > 0 && parent.getHeight() > 0) {
                best = parent;
            }
            parent = parent.getParent() instanceof View ? (View) parent.getParent() : null;
        }
        return best;
    }

    /** Prefer the text's tight parent, never the full-width bkj row. */
    private static View tightParent(TextView text, Context context, int screen) {
        View parent = text.getParent() instanceof View
                ? (View) text.getParent() : null;
        if (parent instanceof ViewGroup
                && parent.getWidth() > 0 && parent.getHeight() > 0
                && parent.getWidth() <= screen * 86 / 100
                && parent.getHeight() <= text.getHeight()
                + M3Theme.dp(context, 48f)) {
            return parent;
        }
        return text;
    }

    private static TextView findMessageText(View view) {
        return findBest(view, null, 0);
    }

    private static TextView findBest(View view, TextView best, int bestScore) {
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() > 0
                    && tv.getVisibility() == View.VISIBLE
                    && tv.getWidth() > 0 && tv.getHeight() > 0
                    && !isChromeText(cs.toString())) {
                int score = tv.getWidth() * Math.max(1, cs.length());
                if (score > bestScore) {
                    return tv;
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findBest(group.getChildAt(i), best, bestScore);
                if (found != null) {
                    best = found;
                    bestScore = found.getWidth() * Math.max(1,
                            found.getText() == null ? 1 : found.getText().length());
                }
            }
        }
        return best;
    }

    static boolean isChromeText(String s) {
        return s.matches("\\d{1,2}:\\d{2}") || s.matches("\\d{1,2}/\\d{1,2}")
                || s.contains("昨日") || s.contains("星期")
                || s.contains("メッセージはもうありません")
                || s.contains("以下は新しいメッセージです");
    }

    private static TextView findText(View view) {
        if (view instanceof TextView) {
            TextView tv = (TextView) view;
            CharSequence cs = tv.getText();
            if (cs != null && cs.length() > 0
                    && tv.getVisibility() == View.VISIBLE
                    && tv.getWidth() > 0 && tv.getHeight() > 0) {
                return tv;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = findText(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
