package com.wechatglass;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.util.Map;

/**
 * One-shot UI/object snapshot written to logcat for the debug capture. Text is
 * omitted unless the user explicitly enabled the risky "include text" option.
 */
final class DebugSnapshot {

    private static final String TAG = "WeChatGlassDump";
    private static final int MAX_NODES = 260;
    private static final int MAX_DEPTH = 14;
    private static final int MAX_TEXT = 100;

    private DebugSnapshot() {
    }

    static void dump(Context context, boolean includeText) {
        if (!HookConfig.debugModeEnabled(context)) {
            android.util.Log.i(TAG, "snapshot ignored: debug mode off");
            return;
        }
        android.util.Log.i(TAG, "===== snapshot start includeText=" + includeText + " =====");
        Activity activity = currentActivity();
        if (activity == null) {
            android.util.Log.i(TAG, "no foreground activity");
            android.util.Log.i(TAG, "===== snapshot end =====");
            return;
        }
        android.util.Log.i(TAG, "activity=" + activity.getClass().getName()
                + " finishing=" + activity.isFinishing()
                + " xlogActive=" + DebugXlog.isActive(context));
        try {
            View decor = activity.getWindow() == null
                    ? null : activity.getWindow().getDecorView();
            if (decor == null) {
                android.util.Log.i(TAG, "decor=null");
            } else {
                dumpView(decor, 0, includeText, new int[]{0});
            }
        } catch (Throwable throwable) {
            android.util.Log.i(TAG, "snapshot failed: " + throwable);
        }
        android.util.Log.i(TAG, "===== snapshot end =====");
    }

    private static Activity currentActivity() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) {
                return null;
            }
            Field activitiesField = at.getDeclaredField("mActivities");
            activitiesField.setAccessible(true);
            Object value = activitiesField.get(thread);
            if (!(value instanceof Map)) {
                return null;
            }
            Activity fallback = null;
            for (Object record : ((Map<?, ?>) value).values()) {
                if (record == null) {
                    continue;
                }
                try {
                    Field pausedField = record.getClass().getDeclaredField("paused");
                    pausedField.setAccessible(true);
                    if (pausedField.getBoolean(record)) {
                        continue;
                    }
                    Field activityField = record.getClass().getDeclaredField("activity");
                    activityField.setAccessible(true);
                    Object activity = activityField.get(record);
                    if (activity instanceof Activity) {
                        fallback = (Activity) activity;
                    }
                } catch (Throwable ignored) {
                }
            }
            return fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void dumpView(View view, int depth, boolean includeText, int[] nodes) {
        if (view == null || depth > MAX_DEPTH || nodes[0] >= MAX_NODES) {
            return;
        }
        nodes[0]++;
        StringBuilder line = new StringBuilder();
        line.append("node=").append(nodes[0]);
        for (int i = 0; i < depth; i++) {
            line.append("  ");
        }
        line.append(' ').append(view.getClass().getName())
                .append(" id=").append(idName(view))
                .append(" vis=").append(visibility(view.getVisibility()))
                .append(" bounds=").append(view.getWidth()).append('x')
                .append(view.getHeight()).append('@')
                .append(view.getLeft()).append(',').append(view.getTop());
        if (view instanceof TextView) {
            TextView textView = (TextView) view;
            if (includeText) {
                line.append(" text=\"").append(oneLine(textView.getText())).append('"');
            } else {
                line.append(" text=<redacted>");
            }
        }
        if (includeText && view.getContentDescription() != null) {
            line.append(" desc=\"").append(oneLine(view.getContentDescription())).append('"');
        }
        mayLogPager(view, line);
        android.util.Log.i(TAG, line.toString());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                dumpView(group.getChildAt(i), depth + 1, includeText, nodes);
            }
        }
    }

    private static void mayLogPager(View view, StringBuilder line) {
        String name = view.getClass().getName();
        if (!name.contains("ViewPager")) {
            return;
        }
        try {
            Object current = view.getClass().getMethod("getCurrentItem").invoke(view);
            line.append(" pagerItem=").append(current);
        } catch (Throwable ignored) {
        }
    }

    private static String idName(View view) {
        int id = view.getId();
        if (id == View.NO_ID) {
            return "none";
        }
        try {
            return view.getResources().getResourceEntryName(id) + "/0x"
                    + Integer.toHexString(id);
        } catch (Throwable ignored) {
            return "0x" + Integer.toHexString(id);
        }
    }

    private static String visibility(int visibility) {
        if (visibility == View.VISIBLE) {
            return "V";
        }
        if (visibility == View.INVISIBLE) {
            return "I";
        }
        if (visibility == View.GONE) {
            return "G";
        }
        return String.valueOf(visibility);
    }

    private static String oneLine(CharSequence value) {
        if (value == null) {
            return "";
        }
        String text = value.toString().replace('\n', ' ').replace('\r', ' ').trim();
        if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT) + "…";
        }
        return text.replace('"', '\'');
    }
}
