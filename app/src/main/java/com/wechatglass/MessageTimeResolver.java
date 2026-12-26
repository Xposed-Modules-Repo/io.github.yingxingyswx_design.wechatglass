package com.wechatglass;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.Locale;

/**
 * Reads the message timestamp from the live row view/model graph.
 *
 * <p>This is the model-scanning half of the message-time feature. It only
 * walks views, tags, RecyclerView holders and their models; it does not create
 * or position labels, so the UI and its caches stay in
 * {@link ChatBubbleStyler}.
 */
final class MessageTimeResolver {

    private static final int MAX_TIME_GRAPH_OBJECTS = 160;

    private MessageTimeResolver() {
    }

    static final class TimeSearch {
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        long bestMillis;
        int bestRank = Integer.MAX_VALUE;
        int objectsVisited;
        String bestPath = "-";
        final ArrayList<String> modelPaths = new ArrayList<>();
        final ArrayList<String> timeFields = new ArrayList<>();

        void consider(long value, int depth, String path) {
            long millis = normalizeTimestamp(value);
            String lower = path.toLowerCase(Locale.ROOT);
            if ((lower.contains("time") || lower.contains("date")
                    || lower.contains("create") || lower.contains("send"))
                    && timeFields.size() < 12) {
                timeFields.add(path + (millis > 0 ? "=valid" : "=out-of-range"));
            }
            if (millis <= 0) {
                return;
            }
            int hint = lower.contains("createtime") ? 5
                    : lower.contains("msgtime") || lower.contains("sendtime") ? 4
                    : lower.contains("timestamp") || lower.contains("date") ? 3
                    : lower.contains("time") ? 2 : 0;
            int rank = depth * 10 - hint;
            if (rank < bestRank) {
                bestMillis = millis;
                bestRank = rank;
                bestPath = path;
            }
        }
    }

    /** Cheaply detects RecyclerView rebinding without traversing model fields. */
    static int bindingSignature(View root) {
        if (root == null) {
            return 0;
        }
        long signature = 0x9e3779b97f4a7c15L;
        ArrayList<View> pending = new ArrayList<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty() && visited < 256) {
            View view = pending.remove(pending.size() - 1);
            visited++;
            signature = signature * 31 + view.getId();
            signature = signature * 31 + view.getClass().getName().hashCode();
            signature = signature * 31 + System.identityHashCode(view.getTag());
            if (view instanceof TextView) {
                CharSequence text = ((TextView) view).getText();
                signature = signature * 31 + (text == null ? 0 : text.hashCode());
            }
            Class<?> type = view.getClass();
            while (type != null && type != Object.class
                    && !"com.tencent.mm.mvvm.MvvmView".equals(type.getName())) {
                type = type.getSuperclass();
            }
            if (type != null && type != Object.class) {
                try {
                    Object model = view.getClass().getMethod("getViewModel").invoke(view);
                    signature = signature * 31 + System.identityHashCode(model);
                } catch (Throwable ignored) {
                }
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                signature = signature * 31 + group.getChildCount();
                for (int i = group.getChildCount() - 1; i >= 0; i--) {
                    pending.add(group.getChildAt(i));
                }
            }
        }
        signature = signature * 31 + visited;
        return (int) (signature ^ (signature >>> 32));
    }

    /** Scans a row's MVVM view models, holder and view tags into {@code search}. */
    static void scanItem(View item, TimeSearch search) {
        collectMvvmViewModels(item, search, 0);
        collectMessageTime(item, search);
    }

    private static void collectMvvmViewModels(View view, TimeSearch search, int depth) {
        if (view == null || depth > 18
                || search.objectsVisited >= MAX_TIME_GRAPH_OBJECTS) {
            return;
        }
        Class<?> cursor = view.getClass();
        boolean mvvmView = false;
        while (cursor != null && cursor != Object.class) {
            if ("com.tencent.mm.mvvm.MvvmView".equals(cursor.getName())) {
                mvvmView = true;
                break;
            }
            cursor = cursor.getSuperclass();
        }
        if (mvvmView) {
            try {
                Object model = view.getClass().getMethod("getViewModel").invoke(view);
                if (model != null) {
                    scanTimeObject(model, search, 0,
                            "viewModel:" + view.getClass().getName(), true);
                }
            } catch (Throwable ignored) {
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectMvvmViewModels(group.getChildAt(i), search, depth + 1);
            }
        }
    }

    private static void collectMessageTime(View item, TimeSearch search) {
        collectTimeFromView(item, search, 0);
        View current = item;
        View recyclerChild = item;
        while (current != null) {
            if (isRecyclerViewObject(current)) {
                try {
                    java.lang.reflect.Method getHolder = current.getClass().getMethod(
                            "getChildViewHolder", View.class);
                    Object holder = getHolder.invoke(current, recyclerChild);
                    scanTimeObject(holder, search, 0, "holder", true);
                } catch (Throwable ignored) {
                }
                break;
            }
            View parent = current.getParent() instanceof View
                    ? (View) current.getParent() : null;
            if (parent == null) {
                break;
            }
            recyclerChild = current;
            current = parent;
        }
    }

    private static boolean isRecyclerViewObject(View view) {
        Class<?> type = view == null ? null : view.getClass();
        while (type != null && type != Object.class) {
            if ("androidx.recyclerview.widget.RecyclerView".equals(type.getName())) {
                return true;
            }
            type = type.getSuperclass();
        }
        return false;
    }

    private static void collectTimeFromView(View view, TimeSearch search, int depth) {
        if (view == null || depth > 16 || search.objectsVisited >= MAX_TIME_GRAPH_OBJECTS) {
            return;
        }
        scanTimeObject(view.getTag(), search, 0, "view.tag", true);
        scanTimeObject(view, search, 0, "view." + view.getClass().getName(), true);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                collectTimeFromView(group.getChildAt(i), search, depth + 1);
            }
        }
    }

    private static void scanTimeObject(Object value, TimeSearch search, int depth,
                                       String path, boolean root) {
        if (value == null || depth > 8 || search.objectsVisited >= MAX_TIME_GRAPH_OBJECTS) {
            return;
        }
        if (value instanceof Number) {
            search.consider(((Number) value).longValue(), depth, path);
            return;
        }
        if (value instanceof Date) {
            search.consider(((Date) value).getTime(), depth, path);
            return;
        }
        if (value instanceof Calendar) {
            search.consider(((Calendar) value).getTimeInMillis(), depth, path);
            return;
        }
        Class<?> type = value.getClass();
        if (type.isPrimitive() || value instanceof CharSequence || value instanceof Boolean
                || value instanceof Character || value instanceof Enum
                || value instanceof Class || value instanceof Context
                || value instanceof Drawable
                || value instanceof View && !root) {
            return;
        }
        if (search.seen.put(value, Boolean.TRUE) != null) {
            return;
        }
        search.objectsVisited++;
        if (type.isArray()) {
            int length = Math.min(Array.getLength(value), 24);
            for (int i = 0; i < length; i++) {
                scanTimeObject(Array.get(value, i), search, depth + 1,
                        path + "[" + i + "]", false);
            }
            return;
        }
        if (value instanceof Iterable) {
            int count = 0;
            for (Object entry : (Iterable<?>) value) {
                if (count >= 24) break;
                scanTimeObject(entry, search, depth + 1, path + "[]", false);
                count++;
            }
            return;
        }
        if (value instanceof java.util.Map) {
            int count = 0;
            for (Object entry : ((java.util.Map<?, ?>) value).values()) {
                if (count >= 24) break;
                scanTimeObject(entry, search, depth + 1, path + "{}", false);
                count++;
            }
            return;
        }
        String className = type.getName();
        boolean supportedClass = isApplicationModelClass(className)
                || className.startsWith("androidx.recyclerview.widget.RecyclerView$");
        if (!supportedClass && !root) {
            return;
        }
        if (supportedClass && search.modelPaths.size() < 16) {
            String modelPath = path + "<" + className + ">";
            if (!search.modelPaths.contains(modelPath)) {
                search.modelPaths.add(modelPath);
            }
        }
        scanTimestampGetters(value, search, depth, path);
        Class<?> cursor = type;
        int fieldCount = 0;
        while (cursor != null && cursor != Object.class && fieldCount < 48
                && search.objectsVisited < MAX_TIME_GRAPH_OBJECTS) {
            String ownerName = cursor.getName();
            if (!(isApplicationModelClass(ownerName)
                    || ownerName.startsWith("androidx.recyclerview.widget.RecyclerView$"))) {
                break;
            }
            Field[] fields;
            try {
                fields = cursor.getDeclaredFields();
            } catch (Throwable ignored) {
                break;
            }
            ArrayList<Field> orderedFields = new ArrayList<>();
            Collections.addAll(orderedFields, fields);
            Collections.sort(orderedFields, new Comparator<Field>() {
                @Override
                public int compare(Field left, Field right) {
                    return fieldScanPriority(right) - fieldScanPriority(left);
                }
            });
            for (Field field : orderedFields) {
                if (fieldCount++ >= 48 || Modifier.isStatic(field.getModifiers())) continue;
                try {
                    field.setAccessible(true);
                    Object child = field.get(value);
                    String childPath = path + "." + field.getName();
                    if (child instanceof Number) {
                        search.consider(((Number) child).longValue(), depth + 1, childPath);
                    } else if (child instanceof Date) {
                        search.consider(((Date) child).getTime(), depth + 1, childPath);
                    } else if (child instanceof Calendar) {
                        search.consider(((Calendar) child).getTimeInMillis(), depth + 1, childPath);
                    } else {
                        scanTimeObject(child, search, depth + 1, childPath, false);
                    }
                } catch (Throwable ignored) {
                }
            }
            cursor = cursor.getSuperclass();
        }
    }

    private static boolean isApplicationModelClass(String name) {
        return name != null && !name.startsWith("java.")
                && !name.startsWith("javax.") && !name.startsWith("android.")
                && !name.startsWith("androidx.") && !name.startsWith("kotlin.")
                && !name.startsWith("kotlinx.") && !name.startsWith("dalvik.")
                && !name.startsWith("sun.") && !name.startsWith("org.");
    }

    private static int fieldScanPriority(Field field) {
        String name = field.getName().toLowerCase(Locale.ROOT);
        String type = field.getType().getName().toLowerCase(Locale.ROOT);
        int score = 0;
        if (name.contains("create") || name.contains("send") || name.contains("time")) score += 12;
        if (name.contains("msg") || name.contains("message") || name.contains("item")
                || name.contains("data") || name.contains("model") || name.contains("info")
                || name.contains("param") || name.contains("record")) score += 5;
        if (type.contains("storage.e9") || type.contains("msginfo")
                || type.contains("ym5.") || type.contains("fo5.")) score += 12;
        if (type.contains("context") || type.contains("activity")
                || type.contains("manager") || type.contains("controller")) score -= 12;
        return score;
    }

    private static void scanTimestampGetters(Object value, TimeSearch search,
                                             int depth, String path) {
        String[] names = {"getCreateTime", "getMsgTime", "getSendTime", "getTimestamp"};
        for (String name : names) {
            try {
                java.lang.reflect.Method method = value.getClass().getMethod(name);
                if (method.getParameterTypes().length != 0) continue;
                Class<?> resultType = method.getReturnType();
                if (resultType != long.class && resultType != Long.class
                        && resultType != int.class && resultType != Integer.class
                        && !Date.class.isAssignableFrom(resultType)) continue;
                Object result = method.invoke(value);
                if (result instanceof Number) {
                    search.consider(((Number) result).longValue(), depth + 1,
                            path + "." + name + "()");
                } else if (result instanceof Date) {
                    search.consider(((Date) result).getTime(), depth + 1,
                            path + "." + name + "()");
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static long normalizeTimestamp(long value) {
        long now = System.currentTimeMillis();
        long lowerSeconds = 946684800L;
        long upperSeconds = now / 1000L + 86400L;
        if (value >= lowerSeconds && value <= upperSeconds) {
            return value * 1000L;
        }
        long lowerMillis = 946684800000L;
        long upperMillis = now + 86400000L;
        if (value >= lowerMillis && value <= upperMillis) {
            return value;
        }
        if (value >= lowerMillis * 1000L && value <= upperMillis * 1000L) {
            return value / 1000L;
        }
        return 0L;
    }
}
