package com.wechatglass;

import android.content.Context;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.ListAdapter;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Forwards a long-press from the MD self-built conversation list to WeChat's
 * own conversation menu.
 *
 * <p>8.0.79 uses {@code ConversationListView} (AbsListView) while 8.0.81 uses
 * {@code ConversationRecyclerView}. The two paths are kept separate; neither
 * writes a database row. For the RecyclerView path the real WeChat long-click
 * listener is invoked with our row as the popup anchor, so the popup is not
 * covered by the MD page and appears where the user pressed.
 */
final class NativeConversationMenu {

    private static final String TAG = "WeChatGlassMenu";
    private static final int MAX_NATIVE_ROW_ATTEMPTS = 4;

    private NativeConversationMenu() {
    }

    static boolean open(AbsListView listView, ViewGroup recyclerView,
                        String username, View anchor) {
        if (username == null || username.isEmpty()) {
            return false;
        }
        if (listView != null && openAbsListView(listView, username)) {
            return true;
        }
        if (recyclerView != null) {
            return openRecyclerView(recyclerView, username, anchor);
        }
        return false;
    }

    /** 8.0.79 / old WeChat build: ListView + AdapterView.OnItemLongClickListener. */
    private static boolean openAbsListView(AbsListView list, String username) {
        try {
            ListAdapter adapter = list.getAdapter();
            if (adapter == null) {
                Log.i(TAG, "legacy list has no adapter user=" + user(username));
                return false;
            }
            int position = -1;
            for (int i = 0; i < adapter.getCount(); i++) {
                if (username.equals(HomeConversationFilter.talkerOf(adapter, i))) {
                    position = i;
                    break;
                }
            }
            if (position < 0) {
                Log.i(TAG, "legacy list has no row user=" + user(username));
                return false;
            }
            View row = list.getChildAt(position - list.getFirstVisiblePosition());
            if (row == null) {
                list.setSelection(position);
                row = list.getChildAt(position - list.getFirstVisiblePosition());
            }
            Object listener = readField(list, "mOnItemLongClickListener");
            if (listener instanceof AdapterView.OnItemLongClickListener) {
                boolean handled = ((AdapterView.OnItemLongClickListener) listener)
                        .onItemLongClick(list, row, position, adapter.getItemId(position));
                Log.i(TAG, "legacy long-click pos=" + position + " handled=" + handled);
                return handled;
            }
            Log.i(TAG, "legacy list has no long-click listener");
            return false;
        } catch (Throwable throwable) {
            Log.w(TAG, "legacy conversation menu failed", throwable);
            return false;
        }
    }

    /** 8.0.81: ConversationRecyclerView. */
    private static boolean openRecyclerView(ViewGroup list, String username, View anchor) {
        try {
            Object adapter = call(list, "getAdapter");
            if (adapter == null) {
                Log.i(TAG, "recycler list has no adapter user=" + user(username));
                return false;
            }
            int header = intCall(list, "getHeaderViewsCount", 0);
            int footer = intCall(list, "getFooterViewsCount", 0);
            int itemCount = intCall(adapter, "getItemCount", -1);
            int dataCount = itemCount < 0 ? -1 : Math.max(0, itemCount - header - footer);
            int dataIndex = -1;
            if (dataCount > 0) {
                for (int i = 0; i < dataCount; i++) {
                    if (username.equals(HomeConversationFilter.talkerOf(adapter, i))) {
                        dataIndex = i;
                        break;
                    }
                }
            }
            if (dataIndex < 0) {
                Log.i(TAG, "recycler list has no row user=" + user(username)
                        + " list=" + list.getClass().getName()
                        + " adapter=" + adapter.getClass().getName()
                        + " header=" + header + " footer=" + footer
                        + " count=" + itemCount + " data=" + dataCount);
                return false;
            }
            int position = header + dataIndex;
            long itemId = longCall(adapter, "getItemId", 0L, position);
            Object wrapper = readField(adapter, "f421245n");
            Object listener = findLongClickListener(wrapper);
            if (listener == null) {
                wrapper = readField(adapter, "f494277n");
                listener = findLongClickListener(wrapper);
            }
            if (listener == null) {
                listener = findAdapterLongClickListener(adapter);
            }
            boolean accessibility = isAccessibilityEnabled(
                    anchor != null ? anchor.getContext() : list.getContext());
            boolean announce = anchor != null && hasWechatAnnounce(anchor);
            Log.i(TAG, "recycler menu user=" + user(username)
                    + " list=" + list.getClass().getSimpleName()
                    + " adapter=" + adapter.getClass().getSimpleName()
                    + " header=" + header + " dataIndex=" + dataIndex
                    + " pos=" + position + " itemId=" + itemId
                    + " wrapper=" + (wrapper == null ? "null"
                            : wrapper.getClass().getSimpleName())
                    + " listener=" + (listener == null ? "null"
                            : listener.getClass().getSimpleName())
                    + " anchor=" + (anchor != null) + " a11y=" + accessibility
                    + " kbq=" + announce);
            if (listener != null && anchor != null && (!accessibility || announce)) {
                try {
                    Method method = findOnItemLongClick(listener.getClass());
                    if (method != null) {
                        method.setAccessible(true);
                        Object result = method.invoke(listener, null, anchor, position, itemId);
                        boolean handled = result instanceof Boolean && (Boolean) result;
                        Log.i(TAG, "native menu anchor handled=" + handled
                                + " pos=" + position);
                        if (handled) {
                            return true;
                        }
                    }
                } catch (Throwable throwable) {
                    Log.w(TAG, "native menu anchor failed", throwable);
                }
            }
            return openNativeRow(list, position, username, dataIndex, header, 0);
        } catch (Throwable throwable) {
            Log.w(TAG, "recycler conversation menu failed", throwable);
            return false;
        }
    }

    /**
     * Last-resort path: bring the real RecyclerView row into view and call its
     * own long-click listener. This is also the accessibility path, where the
     * native row is required for WeChat's announceView behaviour.
     */
    private static boolean openNativeRow(final ViewGroup list, final int position,
                                         final String username, final int dataIndex,
                                         final int header, final int attempt) {
        if (!list.isAttachedToWindow()) {
            Log.i(TAG, "native row skipped; list detached pos=" + position);
            return false;
        }
        View row = findNativeRow(list, position);
        if (row == null) {
            if (attempt == 0) {
                try {
                    call(list, "scrollToPosition", position);
                } catch (Throwable ignored) {
                }
            }
            if (attempt < MAX_NATIVE_ROW_ATTEMPTS) {
                long delay = attempt == 0 ? 60L : 120L;
                list.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        openNativeRow(list, position, username, dataIndex, header,
                                attempt + 1);
                    }
                }, delay);
                return true;
            }
            Log.i(TAG, "native row missing pos=" + position + " header=" + header
                    + " data=" + dataIndex);
            return false;
        }
        if (!rowMatches(row, username)) {
            Log.i(TAG, "native row username mismatch pos=" + position
                    + " tag=" + (row.getTag() == null ? "null"
                            : row.getTag().getClass().getName()));
            return false;
        }
        boolean handled = row.performLongClick();
        Log.i(TAG, "native row long-click pos=" + position
                + " row=" + row.getClass().getSimpleName()
                + " tag=" + (row.getTag() == null ? "null"
                        : row.getTag().getClass().getSimpleName())
                + " handled=" + handled);
        return handled;
    }

    private static View findNativeRow(ViewGroup list, int position) {
        try {
            Object holder = call(list, "findViewHolderForAdapterPosition", position);
            if (holder != null) {
                Object itemView = readField(holder, "itemView");
                if (itemView instanceof View) {
                    return (View) itemView;
                }
            }
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            int childPosition = intCall(list, "getChildAdapterPosition", -1, child);
            if (childPosition == position) {
                return child;
            }
        }
        return null;
    }

    /**
     * The native holder is a zt5.s in 8.0.81; its username field is used by
     * WeChat's own long-click code. If that shape is absent, trust the adapter
     * position instead of guessing from text.
     */
    private static boolean rowMatches(View row, String username) {
        Object tag = row.getTag();
        if (tag == null) {
            return true;
        }
        Object value = readField(tag, "f567639n");
        if (value instanceof String && !((String) value).isEmpty()) {
            return username.equals(value);
        }
        return true;
    }

    /**
     * Finds the actual business listener behind
     * ConversationRecyclerView.setOnItemLongClickListener. The adapter stores
     * a small wrapper (p16.y); the wrapper points at WeChat's x3 listener.
     */
    private static Object findLongClickListener(Object wrapper) {
        if (wrapper == null) {
            return null;
        }
        if (findOnItemLongClick(wrapper.getClass()) != null) {
            return wrapper;
        }
        for (Class<?> type = wrapper.getClass(); type != null
                && type != Object.class; type = type.getSuperclass()) {
            Field[] fields;
            try {
                fields = type.getDeclaredFields();
            } catch (Throwable ignored) {
                continue;
            }
            for (Field field : fields) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(wrapper);
                    if (value != null && value != wrapper
                            && findOnItemLongClick(value.getClass()) != null) {
                        return value;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /**
     * Last-resort listener discovery for 8.0.81 builds whose long-click wrapper
     * field name differs from the two known builds. Only one level of adapter
     * fields is inspected; this cannot walk message data or a database graph.
     */
    private static Object findAdapterLongClickListener(Object adapter) {
        for (Class<?> type = adapter.getClass(); type != null
                && type != Object.class; type = type.getSuperclass()) {
            Field[] fields;
            try {
                fields = type.getDeclaredFields();
            } catch (Throwable ignored) {
                continue;
            }
            for (Field field : fields) {
                if (Modifier.isStatic(field.getModifiers())
                        || field.getType().isPrimitive()) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(adapter);
                    Object listener = findLongClickListener(value);
                    if (listener != null) {
                        Log.i(TAG, "adapter listener field="
                                + type.getSimpleName() + "." + field.getName());
                        return listener;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    private static boolean hasWechatAnnounce(View anchor) {
        try {
            int id = Ui.wechatId(anchor.getContext(), "kbq", 0);
            return id > 0 && anchor.findViewById(id) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Method findOnItemLongClick(Class<?> type) {
        for (Class<?> cursor = type; cursor != null && cursor != Object.class;
                cursor = cursor.getSuperclass()) {
            try {
                return cursor.getDeclaredMethod("onItemLongClick",
                        AdapterView.class, View.class, int.class, long.class);
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static boolean isAccessibilityEnabled(Context context) {
        if (context == null) {
            return false;
        }
        // Match x3's own AccUtil check when it is reachable; its accessibility
        // branch expects a native row (R.id.kbq), not our own row.
        try {
            Class<?> type = Class.forName("com.tencent.mm.accessibility.uitl.AccUtil",
                    false, context.getClassLoader());
            Object instance = type.getField("INSTANCE").get(null);
            Object result = type.getMethod("isAccessibilityEnabled").invoke(instance);
            if (result instanceof Boolean && (Boolean) result) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        try {
            AccessibilityManager manager = (AccessibilityManager)
                    context.getSystemService(Context.ACCESSIBILITY_SERVICE);
            return manager != null
                    && (manager.isEnabled() || manager.isTouchExplorationEnabled());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object readField(Object target, String name) {
        if (target == null) {
            return null;
        }
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    private static Object call(Object target, String name, Object... args) {
        if (target == null) {
            return null;
        }
        try {
            return de.robv.android.xposed.XposedHelpers
                    .callMethod(target, name, args);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int intCall(Object target, String name, int fallback,
                               Object... args) {
        Object value = call(target, name, args);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    private static long longCall(Object target, String name, long fallback,
                                 Object... args) {
        Object value = call(target, name, args);
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    private static String user(String username) {
        return username == null ? "-"
                : "u" + Integer.toHexString(username.hashCode());
    }
}
