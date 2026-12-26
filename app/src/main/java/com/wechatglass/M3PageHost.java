package com.wechatglass;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;

/**
 * Mounts the three self-built M3E pages inside WeChat's own tab pages.
 *
 * <p>The pager already exposes the page objects as children; each page is a
 * {@code FrostedContentView}. We look for the native list object inside that
 * page and insert our page right above it, so ViewPager keeps owning layout,
 * scrolling and page recycling. Native pages are never hidden or detached, so
 * their adapters stay alive as the data and click source.
 */
final class M3PageHost {

    private static final String TAG = "WeChatGlassPages";
    private static final int TAG_PINNED = 0x7e0a0001;

    private final Activity activity;
    private View pager;
    private final M3PageBase[] pages = new M3PageBase[4];
    private int current = -1;
    /** Only the newest show() request may keep a retry chain alive. */
    private int requestId;

    M3PageHost(Activity activity, View pager) {
        this.activity = activity;
        this.pager = pager;
    }

    /** WeChat can replace the LauncherUI pager when a native page rebuilds. */
    void setPager(View newPager) {
        if (newPager == null || newPager == pager) {
            return;
        }
        if (HookConfig.debugModeEnabled(activity)) {
            android.util.Log.i(TAG, "MD pager rebind old="
                    + Integer.toHexString(System.identityHashCode(pager))
                    + " new=" + Integer.toHexString(System.identityHashCode(newPager)));
        }
        pager = newPager;
        current = -1;
        requestId++;
    }

    /** Called on every tab change; also retries until the page is populated. */
    void show(int tab) {
        if (pager == null || activity == null) {
            return;
        }
        final int id = ++requestId;
        // The three pages are part of the Material Design experiment: with the
        // switch off, WeChat's own pages must stay untouched.
        if (HookConfig.nativeList(activity)) {
            hideAll();
            current = -1;
            return;
        }
        current = tab;
        for (int i = 1; i <= 3; i++) {
            if (i != tab && pages[i] != null && pages[i].getVisibility() != View.GONE) {
                pages[i].setVisibility(View.GONE);
            }
        }
        if (tab < 1 || tab > 3) {
            return;
        }
        if (!mount(tab)) {
            retry(tab, 0, id);
        }
    }

    private void hideAll() {
        for (int i = 1; i <= 3; i++) {
            if (pages[i] != null && pages[i].getVisibility() != View.GONE) {
                pages[i].setVisibility(View.GONE);
            }
        }
    }

    private void retry(final int tab, final int attempt, final int id) {
        if (attempt > 24 || current != tab || id != requestId) {
            return;
        }
        activity.getWindow().getDecorView().postDelayed(new Runnable() {
            @Override
            public void run() {
                if (current == tab && id == requestId) {
                    if (!mount(tab)) {
                        retry(tab, attempt + 1, id);
                    }
                }
            }
        }, 250L);
    }

    private boolean mount(int tab) {
        View root = pageRoot(tab);
        if (root == null) {
            logMount(tab, null, null, null, pages[tab], false, false);
            return false;
        }
        View nativeList = findList(root);
        ViewGroup container;
        if (root instanceof ViewGroup) {
            // Cover the whole page, not just the list container: the native
            // page keeps its own header strip above the list, which showed as a
            // grey band on 发现.
            container = (ViewGroup) root;
        } else if (nativeList != null && nativeList.getParent() instanceof ViewGroup) {
            container = (ViewGroup) nativeList.getParent();
        } else {
            logMount(tab, root, nativeList, null, pages[tab], false, false);
            return false;
        }
        M3PageBase page = pages[tab];
        if (page == null) {
            page = create(tab);
            if (page == null) {
                logMount(tab, root, nativeList, container, null, false, false);
                return false;
            }
            pages[tab] = page;
        }
        if (page.getParent() != container) {
            if (page.getParent() instanceof ViewGroup) {
                ((ViewGroup) page.getParent()).removeView(page);
            }
            int index = nativeList == null || nativeList.getParent() != container
                    ? container.getChildCount()
                    : container.indexOfChild(nativeList) + 1;
            container.addView(page, index, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        page.setVisibility(View.VISIBLE);
        page.bringToFront();
        pinToPageTop(page, root);
        boolean refreshed = nativeList != null && refresh(tab, root);
        boolean intact = page.getParent() == container
                && page.isAttachedToWindow()
                && root.isAttachedToWindow()
                && container.isAttachedToWindow()
                && page.getVisibility() == View.VISIBLE;
        logMount(tab, root, nativeList, container, page, refreshed, intact);
        return refreshed && intact;
    }

    private void logMount(int tab, View root, View list, View container,
                          M3PageBase page, boolean refreshed, boolean intact) {
        if (!HookConfig.debugModeEnabled(activity)) {
            return;
        }
        android.util.Log.i(TAG, "MD_MOUNT tab=" + tab
                + " refreshed=" + refreshed
                + " intact=" + intact
                + " pager=" + Integer.toHexString(System.identityHashCode(pager))
                + " root=" + Integer.toHexString(System.identityHashCode(root))
                + " list=" + Integer.toHexString(System.identityHashCode(list))
                + " container=" + Integer.toHexString(System.identityHashCode(container))
                + " page=" + Integer.toHexString(System.identityHashCode(page))
                + " pageParent=" + Integer.toHexString(System.identityHashCode(
                        page == null ? null : page.getParent()))
                + " pageAttached=" + (page != null && page.isAttachedToWindow())
                + " rootAttached=" + (root != null && root.isAttachedToWindow()));
    }

    /**
     * WeChat gives the 通讯录 / 发现 content a top margin the height of its
     * ActionBar. That bar is hidden here and the M3 page draws its own large
     * title, so the margin only left a band of the native page colour above
     * the page (and pushed its title down). Clear the offset between the tab
     * page and our page, now and whenever WeChat lays the page out again.
     */
    private void pinToPageTop(final View page, final View root) {
        clearTopOffset(page, root);
        if (Boolean.TRUE.equals(page.getTag(TAG_PINNED))) {
            return;
        }
        page.setTag(TAG_PINNED, Boolean.TRUE);
        page.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if (v.getVisibility() == View.VISIBLE && v.getParent() != null) {
                    final View pageRoot = pageRootOf(v);
                    if (pageRoot != null) {
                        v.post(new Runnable() {
                            @Override
                            public void run() {
                                clearTopOffset(page, pageRoot);
                            }
                        });
                    }
                }
            }
        });
    }

    /** The pager child that holds {@code view}. */
    private View pageRootOf(View view) {
        View cur = view;
        while (cur != null && cur.getParent() instanceof View) {
            if (cur.getParent() == pager) {
                return cur;
            }
            cur = (View) cur.getParent();
        }
        return null;
    }

    private static void clearTopOffset(View page, View root) {
        View cur = page.getParent() instanceof View ? (View) page.getParent() : null;
        while (cur != null) {
            ViewGroup.LayoutParams lp = cur.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams
                    && ((ViewGroup.MarginLayoutParams) lp).topMargin > 0) {
                ((ViewGroup.MarginLayoutParams) lp).topMargin = 0;
                cur.setLayoutParams(lp);
            }
            if (cur.getPaddingTop() > 0) {
                cur.setPadding(cur.getPaddingLeft(), 0,
                        cur.getPaddingRight(), cur.getPaddingBottom());
            }
            if (cur == root) {
                break;
            }
            cur = cur.getParent() instanceof View ? (View) cur.getParent() : null;
        }
    }

    private boolean refresh(int tab, View root) {
        M3PageBase page = pages[tab];
        if (page instanceof M3GridPage) {
            return ((M3GridPage) page).bind(root);
        }
        if (page instanceof M3ContactsPage) {
            ((M3ContactsPage) page).refresh(root);
            return true;
        }
        return true;
    }

    private M3PageBase create(int tab) {
        switch (tab) {
            case 1:
                return new M3ContactsPage(activity, label("通讯录", "連絡先", "Contacts"));
            case 2:
                return new M3GridPage(activity, label("发现", "発見", "Discover"),
                        M3GridPage.DISCOVER);
            case 3:
                return new M3GridPage(activity, label("我", "自分", "Me"), M3GridPage.ME);
            default:
                return null;
        }
    }

    /** Page titles are ours (not from WeChat), so they follow the UI language. */
    private String label(String zh, String ja, String en) {
        String language = "zh";
        try {
            language = activity.getResources().getConfiguration()
                    .getLocales().get(0).getLanguage();
        } catch (Throwable ignored) {
        }
        if ("ja".equals(language)) {
            return ja;
        }
        if ("zh".equals(language)) {
            return zh;
        }
        return en;
    }

    private View pageRoot(int tab) {
        if (!(pager instanceof ViewGroup)) {
            return null;
        }
        ViewGroup group = (ViewGroup) pager;
        if (tab < group.getChildCount()) {
            return group.getChildAt(tab);
        }
        return null;
    }

    private static View findList(View root) {
        if (root instanceof android.widget.AbsListView) {
            return root;
        }
        if (root.getClass().getName().contains("RecyclerView")) {
            return root;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findList(group.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    void destroy() {
        for (int i = 1; i <= 3; i++) {
            M3PageBase page = pages[i];
            if (page != null && page.getParent() instanceof ViewGroup) {
                ((ViewGroup) page.getParent()).removeView(page);
            }
            pages[i] = null;
        }
    }

    /**
     * Opens WeChat's 服务 page by clicking its native row in the 我 page list,
     * the same path M3GridPage uses for its 服务 card.
     */
    boolean openMeService(int returnTab) {
        View root = pageRoot(3);
        if (root == null) {
            return false;
        }
        View listView = findList(root);
        if (!(listView instanceof android.widget.AbsListView)) {
            return false;
        }
        android.widget.AbsListView list = (android.widget.AbsListView) listView;
        android.widget.ListAdapter adapter = list.getAdapter();
        if (adapter == null) {
            return false;
        }
        for (int pos = 0; pos < adapter.getCount(); pos++) {
            Object item = adapter.getItem(pos);
            if (!M3GridPage.isServiceTitle(M3GridPage.titleOf(item))) {
                continue;
            }
            int first = list.getFirstVisiblePosition();
            View row = list.getChildAt(pos - first);
            try {
                boolean opened = list.performItemClick(row != null ? row : list, pos,
                        adapter.getItemId(pos));
                if (opened) {
                    HomeGlassHook.onServiceOpening(returnTab);
                }
                return opened;
            } catch (Throwable throwable) {
                android.util.Log.w("WeChatGlassPages", "open service click failed", throwable);
                return false;
            }
        }
        return false;
    }
}
