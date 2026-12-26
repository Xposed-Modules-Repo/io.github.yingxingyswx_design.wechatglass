package com.wechatglass;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.ListView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Classifies the rows of WeChat's home conversation list into 好友 / 群聊 / 微信
 * and decides which of them the list is allowed to show.
 *
 * <p>Nothing here reads storage, a database or message content: a row's
 * conversation object is already in memory (the adapter built it), and the only
 * field used is its username. The filtering itself is done by swapping the
 * ListView's adapter for {@link FilteredConversationAdapter}, so WeChat's own
 * rows, click handlers and unread counters are untouched.
 */
final class HomeConversationFilter {

    static final int FRIEND = 0;
    static final int GROUP = 1;
    static final int SYSTEM = 2;

    private static volatile int mode = FRIEND;
    private static volatile boolean unified;
    private static volatile FilteredConversationAdapter current;
    private static volatile boolean initialSelectionDone;

    // 8.0.81 native home: ConversationRecyclerView -> oq5.v adapter -> oq5.l data source.
    private static final String NATIVE_DATA_SOURCE_FIELD = "M";
    private static final int NATIVE_PAGE_SIZE = 80;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile WeakReference<Object> nativeAdapter;
    private static volatile boolean nativeRefreshScheduled;
    private static volatile boolean nativeFilterLogged;
    private static volatile boolean nativeSourceClassLogged;
    private static volatile boolean nativeAttachLogged;
    private static volatile boolean nativeHookLogged;
    private static volatile int nativeFilteredMode = -1;

    private HomeConversationFilter() {
    }

    static int mode() {
        return mode;
    }

    static boolean isUnified() {
        return unified;
    }

    static void setUnified(boolean next) {
        if (unified == next) {
            return;
        }
        unified = next;
        refresh();
        scheduleNativeRefresh();
    }

    static void setMode(int next) {
        if (next < FRIEND || next > SYSTEM || next == mode) {
            return;
        }
        android.util.Log.i("WeChatGlass", "HL mode " + mode + " -> " + next);
        mode = next;
        HomeCategoryPage page = HomeCategoryPage.current;
        if (page != null) {
            page.show(next);
        }
        refresh();
        scheduleNativeRefresh();
    }

    /**
     * Hooks installed on 8.0.81's conversation data source. A 30-row first page
     * is filtered down to one category, so the query is widened before it runs.
     */
    static void beforeNativeLoad(Object dataSource, Object request) {
        if (!nativeHookLogged) {
            nativeHookLogged = true;
            android.util.Log.i("WeChatGlass", "HL native hook g ds="
                    + (dataSource == null ? "null" : dataSource.getClass().getName())
                    + " req=" + (request == null ? "null" : request.getClass().getName()));
        }
        if (!isNativeDataSource(dataSource) || request == null) {
            return;
        }
        syncUnified(dataSource);
        try {
            String field = pageSizeField(dataSource);
            if (field == null) {
                return;
            }
            int size = de.robv.android.xposed.XposedHelpers
                    .getIntField(request, field);
            if (size < NATIVE_PAGE_SIZE) {
                de.robv.android.xposed.XposedHelpers
                        .setIntField(request, field, NATIVE_PAGE_SIZE);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Filters the list returned by iq5.e.g(n0). This is the native home's
     * conversation source; other iq5.e subclasses are left exactly as WeChat
     * built them.
     */
    static void filterNativeResult(Object dataSource, Object result) {
        if (!isNativeDataSource(dataSource)) {
            if (!nativeSourceClassLogged) {
                nativeSourceClassLogged = true;
                android.util.Log.i("WeChatGlass", "HL native ds class="
                        + (dataSource == null ? "null" : dataSource.getClass().getName()));
            }
            return;
        }
        if (result == null) {
            return;
        }
        syncUnified(dataSource);
        try {
            Field field = findListField(result.getClass());
            if (field == null) {
                return;
            }
            field.setAccessible(true);
            Object value = field.get(result);
            if (!(value instanceof List)) {
                return;
            }
            List<?> source = (List<?>) value;
            ArrayList<Object> kept = new ArrayList<>(source.size());
            for (Object item : source) {
                String talker = nativeTalker(item);
                if (talker == null || matches(talker)) {
                    kept.add(item);
                }
            }
            field.set(result, kept);
            nativeFilteredMode = mode;
            if (!nativeFilterLogged) {
                nativeFilterLogged = true;
                android.util.Log.i("WeChatGlass", "HL native filter mode=" + mode
                        + " source=" + source.size() + " kept=" + kept.size());
            }
        } catch (Throwable throwable) {
            android.util.Log.w("WeChatGlass", "HL native filter failed", throwable);
        }
    }

    /** Called from HomeGlassHook with the RecyclerView that backs the home tab. */
    static void attachNative(ViewGroup list) {
        if (list == null) {
            return;
        }
        try {
            Object adapter = de.robv.android.xposed.XposedHelpers
                    .callMethod(list, "getAdapter");
            if (adapter == null) {
                return;
            }
            Object dataSource = adapterDataSource(adapter);
            if (!nativeAttachLogged) {
                nativeAttachLogged = true;
                android.util.Log.i("WeChatGlass", "HL native attach list="
                        + list.getClass().getName() + " adapter="
                        + adapter.getClass().getName()
                        + " ds=" + (dataSource == null
                                ? "null" : dataSource.getClass().getName()));
            }
            if (!isNativeDataSource(dataSource)) {
                return;
            }
            boolean wasUnified = unified;
            syncUnified(dataSource);
            if (wasUnified != unified) {
                scheduleNativeRefresh();
            }
            Object previous = nativeAdapter == null ? null : nativeAdapter.get();
            if (previous != adapter) {
                nativeAdapter = new WeakReference<>(adapter);
            }
            // The normal source load is already filtered by the iq5.e hook.
            // Only reload when the mode changed while the native list was not
            // attached (e.g. the user grouped in Material mode, then switched
            // back to native design).
            if (nativeFilteredMode >= 0 && nativeFilteredMode != mode) {
                scheduleNativeRefresh();
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isNativeDataSource(Object dataSource) {
        if (dataSource == null) {
            return false;
        }
        String name = dataSource.getClass().getName();
        if ("oq5.l".equals(name) || "eu5.m".equals(name)) {
            return true;
        }
        // The two known classes are just subclasses of the hooked data-source
        // bases. Accept any subclass so a differently-obfuscated 8.0.81 build
        // still gets the filter instead of silently falling back to native.
        for (Class<?> type = dataSource.getClass(); type != null;
                type = type.getSuperclass()) {
            String current = type.getName();
            if ("zt5.e".equals(current) || "iq5.e".equals(current)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the data source despite field-name drift. The known builds expose
     * it as {@code M}; an unknown 8.0.81 build may rename it.
     */
    private static Object adapterDataSource(Object adapter) {
        if (adapter == null) {
            return null;
        }
        Object direct = readField(adapter, NATIVE_DATA_SOURCE_FIELD);
        if (isNativeDataSource(direct)) {
            return direct;
        }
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
                    if (isNativeDataSource(value)) {
                        return value;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return direct;
    }

    /**
     * The native data source extends a base carrying the activity context. Use
     * the object graph (a Context-typed field) instead of hard-coding the field
     * name, so both 8.0.81 builds work.
     */
    private static void syncUnified(Object dataSource) {
        if (dataSource == null) {
            return;
        }
        Context context = null;
        Class<?> type = dataSource.getClass();
        while (type != null && context == null) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())
                        || !Context.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(dataSource);
                    if (value instanceof Context) {
                        context = (Context) value;
                        break;
                    }
                } catch (Throwable ignored) {
                }
            }
            type = type.getSuperclass();
        }
        if (context == null) {
            return;
        }
        unified = HookConfig.unifiedList(context);
    }

    private static String pageSizeField(Object dataSource) {
        if (dataSource == null) {
            return null;
        }
        String name = dataSource.getClass().getName();
        if ("eu5.m".equals(name)) {
            return "f567602d";
        }
        if ("oq5.l".equals(name)) {
            return "f338596d";
        }
        return null;
    }

    private static Field findListField(Class<?> type) {
        Class<?> current = type;
        while (current != null) {
            for (Field field : current.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())
                        && List.class.isAssignableFrom(field.getType())) {
                    return field;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static String nativeTalker(Object item) {
        if (item == null) {
            return null;
        }
        try {
            Object direct = de.robv.android.xposed.XposedHelpers
                    .callMethod(item, "w");
            if (direct instanceof String) {
                return (String) direct;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object conv = null;
            for (String field : new String[]{"f338494d", "f567500d"}) {
                conv = readField(item, field);
                if (conv != null) {
                    break;
                }
            }
            String talker = conversationTalker(conv);
            if (talker != null) {
                return talker;
            }
        } catch (Throwable ignored) {
        }
        // Field-name drift fallback: find a field that behaves like the
        // conversation model (exposes e1()/f1() returning the talker).
        try {
            for (Class<?> type = item.getClass(); type != null
                    && type != Object.class; type = type.getSuperclass()) {
                for (Field field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())
                            || field.getType().isPrimitive()) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(item);
                    if (value == null || value instanceof String) {
                        continue;
                    }
                    String talker = conversationTalker(value);
                    if (talker != null && !talker.isEmpty()) {
                        return talker;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String conversationTalker(Object conv) {
        if (conv == null) {
            return null;
        }
        for (String method : new String[]{"f1", "e1"}) {
            try {
                Object talker = de.robv.android.xposed.XposedHelpers
                        .callMethod(conv, method);
                if (talker instanceof String) {
                    return (String) talker;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void scheduleNativeRefresh() {
        if (nativeRefreshScheduled) {
            return;
        }
        nativeRefreshScheduled = true;
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                nativeRefreshScheduled = false;
                refreshNativeNow();
            }
        }, 80L);
    }

    private static void refreshNativeNow() {
        WeakReference<Object> ref = nativeAdapter;
        Object adapter = ref == null ? null : ref.get();
        if (adapter == null) {
            return;
        }
        try {
            Object list = readField(adapter, "I");
            if (list == null) {
                return;
            }
            // ConcurrentMvvmList.f(list, q1, int, Object) submits RefreshAll.
            for (Method method : list.getClass().getMethods()) {
                if (!Modifier.isStatic(method.getModifiers())
                        || !"f".equals(method.getName())
                        || method.getParameterTypes().length != 4) {
                    continue;
                }
                method.setAccessible(true);
                method.invoke(null, list, null, 1, null);
                return;
            }
        } catch (Throwable throwable) {
            android.util.Log.w("WeChatGlass", "HL native refresh failed", throwable);
        }
    }

    private static Object readField(Object target, String name) {
        Field field = findField(target == null ? null : target.getClass(), name);
        if (field == null) {
            return null;
        }
        try {
            field.setAccessible(true);
            return field.get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    /** Rebuilds the visible set and lets the ListView relayout. */
    static void refresh() {
        FilteredConversationAdapter adapter = current;
        if (adapter == null) {
            return;
        }
        try {
            adapter.rebuild();
            adapter.notifyDataSetChanged();
        } catch (Throwable ignored) {
        }
    }

    /** Whether the filtered adapter is installed on the home list. */
    static boolean active() {
        return current != null;
    }

    /** Whether the native 8.0.81 RecyclerView adapter is attached/filterable. */
    static boolean nativeActive() {
        WeakReference<Object> ref = nativeAdapter;
        return ref != null && ref.get() != null;
    }

    /**
     * Wraps the home ListView's conversation adapter once. Returns whether the
     * list is (now) filtered; if WeChat uses a different adapter shape this
     * leaves the list exactly as it was.
     */
    static boolean attach(ListView listView) {
        if (listView == null) {
            return current != null;
        }
        try {
            unified = HookConfig.unifiedList(listView.getContext());
            android.widget.ListAdapter adapter =
                    (android.widget.ListAdapter) listView.getAdapter();
            if (adapter == null) {
                return false;
            }
            // The home list carries header rows (logged-in devices, TaskBar).
            // ListView wraps its adapter in HeaderViewListAdapter for them; we
            // wrap only the conversation adapter and let ListView put its own
            // header wrapper back around ours.
            android.widget.ListAdapter conversations = adapter;
            if (adapter instanceof android.widget.HeaderViewListAdapter) {
                conversations = ((android.widget.HeaderViewListAdapter) adapter)
                        .getWrappedAdapter();
            }
            if (conversations instanceof FilteredConversationAdapter) {
                return true;
            }
            if (!(conversations instanceof android.widget.BaseAdapter)) {
                return false;
            }
            if (!WxNames.isHomeAdapter(conversations.getClass().getName())) {
                return false;
            }
            // Replacing the adapter resets ListView's scroll state, which on
            // the home page jumps the list up into the pull-down mini-program
            // panel. Remember where it was and put it back.
            int firstVisible = listView.getFirstVisiblePosition();
            int topOffset = 0;
            android.view.View firstChild = listView.getChildAt(0);
            if (firstChild != null) {
                topOffset = firstChild.getTop() - listView.getPaddingTop();
            }
            FilteredConversationAdapter wrapper =
                    new FilteredConversationAdapter(
                            (android.widget.BaseAdapter) conversations);
            listView.setAdapter(wrapper);
            current = wrapper;
            final int headerCount = listView.getHeaderViewsCount();
            if (firstVisible > 0 || topOffset != 0) {
                final int restorePosition = firstVisible;
                final int restoreTop = topOffset;
                listView.post(new Runnable() {
                    @Override
                    public void run() {
                        int count = listView.getCount();
                        int position = Math.max(0, Math.min(restorePosition, count - 1));
                        listView.setSelectionFromTop(position, restoreTop);
                    }
                });
            } else if (headerCount > 0 && !initialSelectionDone) {
                // The home list's first header is the TaskBar mini-program
                // panel. A reset adapter starts at position 0, which renders
                // that panel for a frame and then snaps back — the visible
                // "flash into the mini-program page". Park on the first
                // conversation synchronously, before the next layout.
                if (listView.getCount() > headerCount) {
                    listView.setSelectionFromTop(headerCount, 0);
                    initialSelectionDone = true;
                }
            }
            android.util.Log.i("WeChatGlass",
                    "HL filter adapter attached: " + conversations.getClass().getName()
                            + " headers=" + listView.getHeaderViewsCount()
                            + " visible=" + wrapper.getCount()
                            + " first=" + firstVisible);
            return true;
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlass", "HL filter adapter failed", throwable);
            return false;
        }
    }

    static void detach() {
        FilteredConversationAdapter adapter = current;
        current = null;
        if (adapter != null) {
            adapter.detach();
        }
    }

    static Object itemOf(Object adapter, int position) {
        try {
            return de.robv.android.xposed.XposedHelpers
                    .callMethod(adapter, "getItem", position);
        } catch (Throwable ignored) {
            return null;
        }
    }

    static String talkerOf(Object adapter, int position) {
        Object conversation = itemOf(adapter, position);
        if (conversation == null) {
            return null;
        }
        // field_username is WeChat's unobfuscated storage column; f1() was the
        // 8.0.79 getter and no longer exists on 8.0.80, which left the native
        // list unfiltered in every category.
        try {
            Object username = de.robv.android.xposed.XposedHelpers
                    .getObjectField(conversation, "field_username");
            if (username instanceof String) {
                return (String) username;
            }
        } catch (Throwable ignored) {
        }
        try {
            Object username = de.robv.android.xposed.XposedHelpers
                    .callMethod(conversation, "f1");
            return username instanceof String ? (String) username : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean isPinned(Object adapter, int position) {
        Object conversation = itemOf(adapter, position);
        if (conversation == null) {
            return false;
        }
        try {
            long flag = de.robv.android.xposed.XposedHelpers
                    .getLongField(conversation, "field_flag");
            return (flag & 0x4000000000000000L) != 0L;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean matches(String talker) {
        if (unified || talker == null || talker.isEmpty()) {
            return true;
        }
        boolean group = isGroup(talker);
        boolean system = isSystem(talker);
        switch (mode) {
            case GROUP:
                return group;
            case SYSTEM:
                return system && !group;
            case FRIEND:
            default:
                return !group && !system;
        }
    }

    /** 群聊：普通群、折叠群聊入口。 */
    static boolean isGroup(String talker) {
        String t = talker.toLowerCase(Locale.ROOT);
        return t.endsWith("@chatroom")
                || t.endsWith("@im.chatroom")
                || t.equals("@placeholder_foldgroup");
    }

    /**
     * 微信自带会话：文件传输助手、微信团队、微信支付、公众号/服务号、系统通知等。
     * Anything not matched here is treated as a friend chat — defaulting to
     * visible is the safe direction.
     */
    static boolean isSystem(String talker) {
        String t = talker.toLowerCase(Locale.ROOT);
        if (t.startsWith("gh_")) {
            return true; // 公众号 / 服务号
        }
        if (t.indexOf('@') > 0) {
            // @openim, @app, @finder, @placeholder_* … — every @-suffixed
            // session except a real group chatroom is a WeChat-owned surface.
            return !isGroup(t);
        }
        switch (t) {
            case "filehelper":          // 文件传输助手
            case "weixin":              // 微信团队
            case "weixinpay":
            case "wxpay":               // 微信支付
            case "fmessage":            // 朋友推荐
            case "medianote":           // 语音记事本
            case "floatbottle":         // 漂流瓶
            case "bottle":
            case "qqmail":              // QQ邮箱提醒
            case "newsapp":             // 腾讯新闻
            case "notifymessage":       // 服务通知
            case "tmessage":            // 模板消息
            case "mphelper":            // 公众平台助手
            case "brandsessionholder":  // 订阅号会话
            case "brandservicesessionholder": // 服务号会话
            case "service_officialaccounts":  // 服务号聚合入口
            case "officialaccounts":
            case "qqfriend":
            case "qqsync":
            case "qmessage":
            case "voipapp":
            case "voicevoipapp":
            case "exmail_tool":
            case "weibo":
            case "shake_message":
                return true;
            default:
                return false;
        }
    }
}
