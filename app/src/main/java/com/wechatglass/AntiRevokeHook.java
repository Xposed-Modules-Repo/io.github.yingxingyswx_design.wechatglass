package com.wechatglass;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Anti-revoke, adapted to WeChat 8.0.81.
 *
 * <p>Incoming messages are read only through WeChat's native MsgInfoStorage
 * (j9.S3). Before WeChat's revoke consumer rewrites the original row, the
 * module copies the original snapshot into its own SQLite table and
 * short-circuits that local rewrite.
 *
 * <p>All message types keep their original bubble, dim the bubble content to
 * 50% opacity, and get a separate red "（已撤回）" label outside the bubble on
 * the side facing the receiver. The label itself is also 50% opaque.
 *
 * <p>Only incoming recalls are intercepted; self-sent recalls and the network
 * server record are left to WeChat.
 */
final class AntiRevokeHook {

    private static final String TAG = "WeChatGlass";
    private static final String PROBE_TAG = "WeChatGlassAntiRevoke";
    private static final float RECALL_ALPHA = 0.5f;
    private static final String RECALL_SUFFIX = "（已撤回）";
    private static final int RECALL_RED = 0xFFE53935;
    private static final int LABEL_TEXT_SIZE_SP = 12;
    private static final int LABEL_GAP_DP = 4;

    private static final Map<View, String> BOUND_KEYS =
            Collections.synchronizedMap(new WeakHashMap<View, String>());
    private static final Map<View, Boolean> BOUND_SELF =
            Collections.synchronizedMap(new WeakHashMap<View, Boolean>());
    private static final Map<View, View> DIMMED_CONTENT =
            Collections.synchronizedMap(new WeakHashMap<View, View>());
    private static final Map<View, LabelState> LABELS =
            Collections.synchronizedMap(new WeakHashMap<View, LabelState>());
    private static final Map<View, HiddenState> HIDDEN_ROWS =
            Collections.synchronizedMap(new WeakHashMap<View, HiddenState>());
    private static final Runnable CONFIG_CHANGE = new Runnable() {
        @Override
        public void run() {
            refreshAllBound();
        }
    };

    private AntiRevokeHook() {
    }

    static void install(ClassLoader cl) {
        hookDeclaredMethod(cl, "o61.u", "d", 6, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                handleRevoke(cl, param);
            }
        });
        hookDeclaredMethod(cl, "kr5.g", "h", 6, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                handleMessageBound(param);
            }
        });
        HookConfig.addOnChange(CONFIG_CHANGE);
    }

    private static void hookDeclaredMethod(ClassLoader cl, String className,
                                           String methodName, int paramCount,
                                           XC_MethodHook hook) {
        try {
            Class<?> cls = XposedHelpers.findClass(className, cl);
            for (Method method : cls.getDeclaredMethods()) {
                if (method.getName().equals(methodName)
                        && method.getParameterCount() == paramCount) {
                    XposedBridge.hookMethod(method, hook);
                    XposedBridge.log(TAG + " anti-revoke hook: " + className
                            + "." + methodName + "/" + paramCount);
                    return;
                }
            }
            XposedBridge.log(TAG + " anti-revoke hook target missing: "
                    + className + "." + methodName + "/" + paramCount);
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " anti-revoke hook failed: " + className
                    + "." + methodName + " " + throwable);
        }
    }

    /** o61.u.d(talker, msgSvrId, p0, replaceMsg, ...) is the 8.0.81 revoke consumer. */
    private static void handleRevoke(ClassLoader cl, XC_MethodHook.MethodHookParam param) {
        try {
            Object[] args = param.args;
            if (args == null || args.length < 3 || !(args[0] instanceof String)
                    || !(args[1] instanceof Number)) {
                return;
            }
            String talker = (String) args[0];
            long svrId = ((Number) args[1]).longValue();
            Context context = AntiRevokeStore.context();
            if (context == null || !HookConfig.antiRevokeEnabled(context)) {
                return;
            }
            Object message = readMessage(cl, talker, svrId);
            if (message == null) {
                android.util.Log.w(PROBE_TAG, "revoke message not found " + talker
                        + "/" + svrId);
                return;
            }
            Object isSend = XposedHelpers.callMethod(message, "C0");
            if (Boolean.TRUE.equals(isSend)) {
                // Keep the sender's own recall scene path working normally.
                return;
            }
            long msgId = asLong(XposedHelpers.callMethod(message, "getMsgId"));
            int type = asInt(XposedHelpers.callMethod(message, "getType"));
            long createTime = asLong(XposedHelpers.callMethod(message, "getCreateTime"));
            String content = String.valueOf(XposedHelpers.callMethod(message, "j"));
            AntiRevokeStore.setContext(context);
            boolean saved = AntiRevokeStore.remember(context, talker, svrId,
                    msgId, type, content, createTime, false);
            if (!saved) {
                android.util.Log.w(PROBE_TAG,
                        "snapshot save failed, leaving WeChat native revoke path");
                return;
            }
            String key = AntiRevokeStore.key(talker, svrId);
            refreshBound(key);
            // Keep the original message row; only the local message rewrite is
            // skipped. No WeChat database table is written by this module.
            param.setResult(null);
            android.util.Log.i(PROBE_TAG, "kept recalled message: " + key);
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " anti-revoke before failed: " + throwable);
        }
    }

    private static Object readMessage(ClassLoader cl, String talker, long svrId) {
        if (talker == null || talker.isEmpty() || svrId == 0L) {
            return null;
        }
        // 8.0.81's revoke path obtains the message through the messenger
        // foundation service.  o61.i9.b() is only the message-send logic and
        // does not expose the storage used here.
        Object service = XposedHelpers.callStaticMethod(
                XposedHelpers.findClass("jr0.i1", cl), "v",
                XposedHelpers.findClass("gt3.c4", cl));
        Object storage = XposedHelpers.callMethod(service, "ik");
        return XposedHelpers.callMethod(storage, "S3", talker, svrId);
    }

    /** After 8.0.81's MvvmChattingItem binds a row. */
    private static void handleMessageBound(XC_MethodHook.MethodHookParam param) {
        try {
            if (param.args == null || param.args.length < 2) {
                return;
            }
            View row = itemView(param.args[0]);
            if (row == null) {
                return;
            }
            Context context = row.getContext();
            if (context == null) {
                return;
            }
            AntiRevokeStore.setContext(context);
            ChatBubbleStyler.markRowDirty(row, context);
            Object message = messageFromItem(param.args[1]);
            if (message == null) {
                return;
            }
            String talker = String.valueOf(XposedHelpers.callMethod(message, "N0"));
            long svrId = asLong(XposedHelpers.callMethod(message, "G0"));
            boolean self = Boolean.TRUE.equals(
                    XposedHelpers.callMethod(message, "C0"));
            String key = AntiRevokeStore.key(talker, svrId);
            BOUND_KEYS.put(row, key);
            BOUND_SELF.put(row, self);
            clearRecallStyle(row);
            boolean enabled = HookConfig.antiRevokeEnabled(context);
            boolean recalled = !self
                    && AntiRevokeStore.isRecalled(context, talker, svrId);
            if (!recalled) {
                showRow(row);
                return;
            }
            if (!enabled) {
                // Turning the feature off must make previously preserved
                // recalled rows disappear from the chat page. The module's
                // SQLite snapshot is intentionally kept for re-enabling.
                hideRow(row);
                return;
            }
            showRow(row);
            if (!applyRecallStyle(row, self)) {
                hideRow(row);
            }
        } catch (Throwable throwable) {
            XposedBridge.log(TAG + " anti-revoke bind failed: " + throwable);
        }
    }

    /** True for an incoming recall row that this module is intentionally keeping. */
    static boolean isRetainedRecallRow(View row) {
        if (row == null) {
            return false;
        }
        Context context = row.getContext();
        if (context == null || !HookConfig.antiRevokeEnabled(context)) {
            return false;
        }
        String key = BOUND_KEYS.get(row);
        return key != null && !Boolean.TRUE.equals(BOUND_SELF.get(row))
                && AntiRevokeStore.isRecalledKey(context, key);
    }

    private static void refreshBound(String key) {
        List<View> rows = new ArrayList<>();
        synchronized (BOUND_KEYS) {
            for (Map.Entry<View, String> entry : BOUND_KEYS.entrySet()) {
                if (key.equals(entry.getValue())) {
                    rows.add(entry.getKey());
                }
            }
        }
        for (final View row : rows) {
            row.post(new Runnable() {
                @Override
                public void run() {
                    String current = BOUND_KEYS.get(row);
                    if (!key.equals(current)) {
                        return;
                    }
                    updateRow(row, key);
                }
            });
        }
    }

    /** Re-evaluates every bound chat row after a live config change. */
    private static void refreshAllBound() {
        List<View> rows = new ArrayList<>();
        synchronized (BOUND_KEYS) {
            rows.addAll(BOUND_KEYS.keySet());
        }
        for (final View row : rows) {
            row.post(new Runnable() {
                @Override
                public void run() {
                    String key = BOUND_KEYS.get(row);
                    if (key != null) {
                        updateRow(row, key);
                    }
                }
            });
        }
    }

    private static void updateRow(View row, String key) {
        Context context = row.getContext();
        if (context == null) {
            return;
        }
        boolean enabled = HookConfig.antiRevokeEnabled(context);
        boolean self = Boolean.TRUE.equals(BOUND_SELF.get(row));
        boolean recalled = !self
                && AntiRevokeStore.isRecalledKey(context, key);
        clearRecallStyle(row);
        if (!recalled) {
            showRow(row);
            return;
        }
        if (enabled) {
            showRow(row);
            if (!applyRecallStyle(row, self)) {
                hideRow(row);
            }
        } else {
            hideRow(row);
        }
    }

    private static void hideRow(View row) {
        if (!HIDDEN_ROWS.containsKey(row)) {
            HiddenState state = new HiddenState(row.getLayoutParams(),
                    row.getMinimumHeight());
            HIDDEN_ROWS.put(row, state);
            ViewGroup.LayoutParams lp = row.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams margin = (ViewGroup.MarginLayoutParams) lp;
                margin.height = 0;
                margin.topMargin = 0;
                margin.bottomMargin = 0;
                row.setLayoutParams(margin);
            } else if (lp != null) {
                lp.height = 0;
                row.setLayoutParams(lp);
            }
            row.setMinimumHeight(0);
        }
        row.setVisibility(View.GONE);
        row.requestLayout();
    }

    private static void showRow(View row) {
        HiddenState state = HIDDEN_ROWS.remove(row);
        if (state == null) {
            return;
        }
        ViewGroup.LayoutParams lp = row.getLayoutParams();
        if (state.margin && lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margin = (ViewGroup.MarginLayoutParams) lp;
            margin.height = state.height;
            margin.topMargin = state.topMargin;
            margin.bottomMargin = state.bottomMargin;
            row.setLayoutParams(margin);
        } else if (lp != null) {
            lp.height = state.height;
            row.setLayoutParams(lp);
        }
        row.setMinimumHeight(state.minHeight);
        row.setVisibility(View.VISIBLE);
        row.requestLayout();
    }

    private static View itemView(Object holder) {
        if (holder == null) {
            return null;
        }
        try {
            Object view = XposedHelpers.getObjectField(holder, "itemView");
            return view instanceof View ? (View) view : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object messageFromItem(Object item) {
        if (item == null) {
            return null;
        }
        // Runtime field names, not JADX's display renames:
        // nr5.d.d -> us5.a, us5.a.b -> com.tencent.mm.storage.i9.
        // Keep the JADX names as a fallback for other builds of 8.0.81.
        Object params = readField(item, "d");
        if (params == null) {
            params = readField(item, "f406478d");
        }
        if (params == null) {
            return null;
        }
        Object message = readField(params, "b");
        if (message == null) {
            message = readField(params, "f508156b");
        }
        return message;
    }

    private static Object readField(Object object, String name) {
        if (object == null || name == null) {
            return null;
        }
        Class<?> type = object.getClass();
        while (type != null) {
            try {
                java.lang.reflect.Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(object);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean applyRecallStyle(View row, boolean self) {
        View content = findMessageContent(row);
        if (content == null || !hasVisibleMessageContent(content, 0)) {
            android.util.Log.i(PROBE_TAG, "hiding empty recalled row content="
                    + (content == null ? "null" : content.getClass().getName()));
            return false;
        }
        View previous = DIMMED_CONTENT.put(row, content);
        if (previous != null && previous != content) {
            previous.setAlpha(1f);
        }
        content.setAlpha(RECALL_ALPHA);
        attachRecallLabel(row, self, content);
        return true;
    }

    /**
     * WeChat can replace a recalled message's content with an empty container
     * while the row itself is still recycled. Treat text/images/media as
     * content, but a bare background/empty ViewGroup as a placeholder.
     * ImageViews count even while their bitmap is still loading.
     */
    private static boolean hasVisibleMessageContent(View view, int depth) {
        if (view == null || depth > 18 || view.getVisibility() != View.VISIBLE) {
            return false;
        }
        if (view instanceof TextView) {
            CharSequence text = ((TextView) view).getText();
            return text != null && text.length() > 0;
        }
        if (view instanceof android.widget.ImageView
                || view instanceof android.view.SurfaceView
                || view instanceof android.view.TextureView) {
            return true;
        }
        // WeChat text bubbles use NeatTextView / MMNeat7extView, which extend
        // View (not TextView) and draw their text themselves. Any visible
        // custom leaf View is content; only a bare View or an empty container
        // is a placeholder.
        if (!(view instanceof ViewGroup) && view.getClass() != View.class) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            if (group.getChildCount() == 0) {
                return false;
            }
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasVisibleMessageContent(group.getChildAt(i), depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void clearRecallStyle(View row) {
        View content = DIMMED_CONTENT.remove(row);
        if (content != null) {
            content.setAlpha(1f);
        }
        LabelState label = LABELS.remove(row);
        if (label != null) {
            try {
                row.getViewTreeObserver().removeOnPreDrawListener(label.listener);
            } catch (Throwable ignored) {
            }
            ViewGroup parent = label.label.getParent() instanceof ViewGroup
                    ? (ViewGroup) label.label.getParent() : null;
            if (parent != null) {
                parent.removeView(label.label);
            }
        }
    }

    private static View findMessageContent(View row) {
        Object tag = row.getTag();
        if (tag != null) {
            try {
                Object main = XposedHelpers.callMethod(tag, "getMainContainerView");
                if (main instanceof View) {
                    return (View) main;
                }
            } catch (Throwable ignored) {
            }
        }
        return findTaggedChild(row);
    }

    private static View findTaggedChild(View root) {
        if (root == null) {
            return null;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                Object tag = child.getTag();
                if (child.getVisibility() == View.VISIBLE && tag != null
                        && tag.getClass().getName()
                        .startsWith("com.tencent.mm.ui.chatting.viewitems")) {
                    return child;
                }
                View found = findTaggedChild(child);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void attachRecallLabel(View row, boolean self, View anchor) {
        if (!(row instanceof ViewGroup) || LABELS.containsKey(row)) {
            return;
        }
        ViewGroup rowGroup = (ViewGroup) row;
        TextView label = new TextView(row.getContext());
        label.setText(RECALL_SUFFIX);
        label.setTextColor(RECALL_RED);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, LABEL_TEXT_SIZE_SP);
        label.setIncludeFontPadding(false);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setAlpha(RECALL_ALPHA);
        rowGroup.addView(label, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);

        final LabelState state = new LabelState(row, label, anchor, self);
        state.listener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                positionRecallLabel(state);
                return true;
            }
        };
        LABELS.put(row, state);
        row.getViewTreeObserver().addOnPreDrawListener(state.listener);
    }

    private static void positionRecallLabel(LabelState state) {
        View row = state.row;
        if (!row.isAttachedToWindow() || row.getWidth() == 0) {
            return;
        }
        View anchor = state.anchor;
        if (!anchor.isAttachedToWindow() || anchor.getWidth() == 0) {
            anchor = findMessageContent(row);
            if (anchor == null) {
                return;
            }
            state.anchor = anchor;
        }
        int labelWidth = state.label.getMeasuredWidth();
        int labelHeight = state.label.getMeasuredHeight();
        if (labelWidth == 0 || labelHeight == 0) {
            return;
        }
        row.getLocationOnScreen(state.rowLocation);
        anchor.getLocationOnScreen(state.anchorLocation);
        // The custom bubble can paint past the content view (media/voice
        // bubbles use an outset), so measure the bubble's visual edge instead
        // of the inner content when one has been applied.
        View bubble = ChatBubbleStyler.appliedBubbleFor(row, anchor);
        View sideView = bubble != null ? bubble : anchor;
        float outsetX = bubble != null ? ChatBubbleStyler.appliedOutsetX(bubble) : 0f;
        int sideX = state.anchorLocation[0];
        int sideWidth = anchor.getWidth();
        if (sideView != anchor) {
            sideView.getLocationOnScreen(state.bubbleLocation);
            sideX = state.bubbleLocation[0];
            sideWidth = sideView.getWidth();
        }
        float anchorLeft = sideX - state.rowLocation[0] - outsetX;
        float anchorRight = sideX - state.rowLocation[0] + sideWidth + outsetX;
        float anchorBottom = state.anchorLocation[1] - state.rowLocation[1]
                + anchor.getHeight();
        float gap = dp(row.getContext(), LABEL_GAP_DP);
        float rowRightLimit = row.getWidth() - labelWidth;
        float targetX = state.self
                ? (anchorLeft - gap - labelWidth)
                : (anchorRight + gap);
        targetX = Math.max(0f, Math.min(targetX, rowRightLimit));
        float targetY = anchorBottom - labelHeight;
        targetY = Math.max(0f, Math.min(targetY, row.getHeight() - labelHeight));
        if (state.label.getTranslationX() != targetX) {
            state.label.setTranslationX(targetX);
        }
        if (state.label.getTranslationY() != targetY) {
            state.label.setTranslationY(targetY);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static int asInt(Object value) {
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private static long asLong(Object value) {
        return value instanceof Number ? ((Number) value).longValue() : 0L;
    }

    private static final class HiddenState {
        final int height;
        final int topMargin;
        final int bottomMargin;
        final int minHeight;
        final boolean margin;

        HiddenState(ViewGroup.LayoutParams params, int minHeight) {
            this.minHeight = minHeight;
            if (params instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams marginParams =
                        (ViewGroup.MarginLayoutParams) params;
                this.height = marginParams.height;
                this.topMargin = marginParams.topMargin;
                this.bottomMargin = marginParams.bottomMargin;
                this.margin = true;
            } else {
                this.height = params == null
                        ? ViewGroup.LayoutParams.WRAP_CONTENT : params.height;
                this.topMargin = 0;
                this.bottomMargin = 0;
                this.margin = false;
            }
        }
    }

    private static final class LabelState {
        final View row;
        final TextView label;
        View anchor;
        final boolean self;
        final int[] rowLocation = new int[2];
        final int[] anchorLocation = new int[2];
        final int[] bubbleLocation = new int[2];
        ViewTreeObserver.OnPreDrawListener listener;

        LabelState(View row, TextView label, View anchor, boolean self) {
            this.row = row;
            this.label = label;
            this.anchor = anchor;
            this.self = self;
        }
    }
}
