package com.wechatglass;

import android.content.Context;
import android.database.DataSetObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import com.wechatglass.m3.M3Theme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * A ListAdapter over WeChat's conversation adapter that exposes only the rows
 * matching the selected category.
 *
 * <p>This is a presentation adapter, not a data change: the inner adapter, its
 * list, its positions and its click handlers are untouched. Each visible
 * position is forwarded to the inner adapter with its original position, so the
 * row's view holder keeps the real index WeChat uses to open the right chat.
 * Rows that do not match are simply not handed to the ListView, which is why
 * they leave no blank slots behind.
 */
final class FilteredConversationAdapter extends BaseAdapter {

    private final BaseAdapter inner;
    private final DataSetObserver observer = new DataSetObserver() {
        @Override
        public void onChanged() {
            rebuild();
            notifyDataSetChanged();
        }

        @Override
        public void onInvalidated() {
            rebuild();
            notifyDataSetInvalidated();
        }
    };

    private static final int HEADER_PINNED = -1;
    private static final int HEADER_CHAT = -2;
    private static final int HEADER_GROUP = -3;
    private static final int HEADER_WECHAT = -4;
    private static final int HEADER_TAG_KEY = 0x7F0A7777;

    /** visible[i] = position in the inner adapter of the i-th shown row, or < 0 for section header. */
    private int[] visible = new int[0];
    /** Friends/groups with no conversation row; drawn by us, after the native rows. */
    private java.util.List<ConversationIndex.Entry> extras = new java.util.ArrayList<>();

    FilteredConversationAdapter(BaseAdapter inner) {
        this.inner = inner;
        inner.registerDataSetObserver(observer);
        rebuild();
    }

    void rebuild() {
        int count = inner.getCount();
        if (count <= 0) {
            // The adapter reports -1 before its data source is bound. Treat it
            // as empty; the next notify rebuilds with the real list.
            visible = new int[0];
            return;
        }
        if (HomeConversationFilter.isUnified()) {
            rebuildUnified(count);
            return;
        }
        int[] map = new int[count];
        int kept = 0;
        boolean verbose = rebuilds < 1;
        for (int i = 0; i < count; i++) {
            String talker = HomeConversationFilter.talkerOf(inner, i);
            boolean keep = talker == null || HomeConversationFilter.matches(talker);
            if (keep) {
                map[kept++] = i;
            }
            if (verbose) {
                android.util.Log.i("WeChatGlass", "HL item " + i + " " + talker
                        + " keep=" + (keep ? 1 : 0));
            }
        }
        visible = Arrays.copyOf(map, kept);
        if (rebuilds++ < 6) {
            android.util.Log.i("WeChatGlass", "HL rebuild count=" + count + " kept=" + kept);
        }
    }

    private void rebuildUnified(int count) {
        List<Integer> pinned = new ArrayList<>();
        List<Integer> chats = new ArrayList<>();
        List<Integer> groups = new ArrayList<>();
        List<Integer> wechats = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String talker = HomeConversationFilter.talkerOf(inner, i);
            if (HomeConversationFilter.isPinned(inner, i)) {
                pinned.add(i);
            } else if (talker != null && HomeConversationFilter.isGroup(talker)) {
                groups.add(i);
            } else if (talker != null && HomeConversationFilter.isSystem(talker)) {
                wechats.add(i);
            } else {
                chats.add(i);
            }
        }
        int total = pinned.size() + chats.size() + groups.size() + wechats.size()
                + (pinned.isEmpty() ? 0 : 1)
                + (chats.isEmpty() ? 0 : 1)
                + (groups.isEmpty() ? 0 : 1)
                + (wechats.isEmpty() ? 0 : 1);
        int[] map = new int[total];
        int idx = 0;
        idx = appendSection(map, idx, HEADER_PINNED, pinned);
        idx = appendSection(map, idx, HEADER_CHAT, chats);
        idx = appendSection(map, idx, HEADER_GROUP, groups);
        idx = appendSection(map, idx, HEADER_WECHAT, wechats);
        visible = map;
        if (rebuilds++ < 6) {
            android.util.Log.i("WeChatGlass", "HL unified rebuild count=" + count
                    + " total=" + total);
        }
    }

    private static int appendSection(int[] out, int idx, int headerCode, List<Integer> items) {
        if (items.isEmpty()) {
            return idx;
        }
        out[idx++] = headerCode;
        for (int i = 0; i < items.size(); i++) {
            out[idx++] = items.get(i);
        }
        return idx;
    }

    private int rebuilds;

    void detach() {
        try {
            inner.unregisterDataSetObserver(observer);
        } catch (Throwable ignored) {
        }
    }

    BaseAdapter inner() {
        return inner;
    }

    private int real(int position) {
        if (position < 0) {
            return 0;
        }
        if (position >= visible.length) {
            return Math.max(0, inner.getCount() - 1);
        }
        return visible[position];
    }

    @Override
    public int getCount() {
        return visible.length;
    }

    @Override
    public Object getItem(int position) {
        int row = position >= 0 && position < visible.length ? visible[position] : 0;
        if (row < 0) {
            return null;
        }
        return HomeConversationFilter.itemOf(inner, real(position));
    }

    @Override
    public long getItemId(int position) {
        int row = position >= 0 && position < visible.length ? visible[position] : 0;
        if (row < 0) {
            return row;
        }
        return inner.getItemId(real(position));
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        int row = position >= 0 && position < visible.length ? visible[position] : 0;
        if (row < 0) {
            return buildSectionHeader(row, convertView, parent.getContext());
        }
        View reusable = convertView != null && Boolean.TRUE.equals(convertView.getTag(HEADER_TAG_KEY))
                ? null : convertView;
        // Hand the inner adapter its own position: the view holder it tags is
        // what WeChat's click handler reads, so tapping a row still opens the
        // conversation that row shows.
        return inner.getView(real(position), reusable, parent);
    }

    private View buildSectionHeader(int headerCode, View convertView, Context context) {
        TextView header;
        if (convertView instanceof TextView
                && Boolean.TRUE.equals(convertView.getTag(HEADER_TAG_KEY))) {
            header = (TextView) convertView;
        } else {
            header = new TextView(context);
            header.setTag(HEADER_TAG_KEY, Boolean.TRUE);
            header.setPadding(M3Theme.dp(context, 16f), M3Theme.dp(context, 14f),
                    M3Theme.dp(context, 16f), M3Theme.dp(context, 4f));
            header.setBackgroundColor(Color.TRANSPARENT);
            header.setTextSize(14f);
            header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        header.setTextColor(M3Theme.colors(context).onSurfaceVariant);
        header.setText(headerTitle(headerCode));
        return header;
    }

    private static String headerTitle(int headerCode) {
        switch (headerCode) {
            case HEADER_PINNED:
                return "置顶";
            case HEADER_CHAT:
                return "聊天";
            case HEADER_GROUP:
                return "群聊";
            case HEADER_WECHAT:
                return "微信";
            default:
                return "";
        }
    }

    @Override
    public int getItemViewType(int position) {
        int row = position >= 0 && position < visible.length ? visible[position] : 0;
        if (row < 0) {
            return Math.max(1, inner.getViewTypeCount());
        }
        return inner.getItemViewType(real(position));
    }

    @Override
    public int getViewTypeCount() {
        return Math.max(1, inner.getViewTypeCount()) + 1;
    }

    @Override
    public boolean hasStableIds() {
        return inner.hasStableIds();
    }

    @Override
    public boolean isEmpty() {
        return getCount() == 0;
    }

    @Override
    public boolean areAllItemsEnabled() {
        return !HomeConversationFilter.isUnified();
    }

    @Override
    public boolean isEnabled(int position) {
        return position >= 0 && position < visible.length && visible[position] >= 0;
    }
}
