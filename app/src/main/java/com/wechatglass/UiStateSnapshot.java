package com.wechatglass;

/**
 * Immutable multi-signal snapshot for one LauncherUI poll.
 *
 * <p>Signals come from different kinds of facts: the framework's window and
 * lifecycle state, the already-held pager object's visibility, the visible
 * chat fragment found through the activity's FragmentManager, and our own chat
 * hook state. The arbiter combines them; this class only records them.
 */
final class UiStateSnapshot {

    final long atMs;
    final boolean windowFocused;
    final boolean launcherResumed;
    final boolean pagerPresent;
    final boolean pagerShown;
    final int tabIndex;
    final boolean chatFragmentPresent;
    final boolean chatHookAttached;
    final boolean decorShown;
    final boolean homeChromeShown;

    UiStateSnapshot(long atMs, boolean windowFocused, boolean launcherResumed,
                    boolean pagerPresent, boolean pagerShown, int tabIndex,
                    boolean chatFragmentPresent, boolean chatHookAttached,
                    boolean decorShown, boolean homeChromeShown) {
        this.atMs = atMs;
        this.windowFocused = windowFocused;
        this.launcherResumed = launcherResumed;
        this.pagerPresent = pagerPresent;
        this.pagerShown = pagerShown;
        this.tabIndex = tabIndex;
        this.chatFragmentPresent = chatFragmentPresent;
        this.chatHookAttached = chatHookAttached;
        this.decorShown = decorShown;
        this.homeChromeShown = homeChromeShown;
    }

    /** Only a focused, resumed, visible launcher may change the stable state. */
    boolean foreground() {
        return windowFocused && launcherResumed && decorShown;
    }

    int homeScore() {
        int score = 0;
        if (pagerPresent && pagerShown) {
            score += 4;
        }
        if (pagerPresent && tabIndex >= 0) {
            score += 1;
        }
        if (pagerPresent && !chatFragmentPresent) {
            score += 1;
        }
        return score;
    }

    int chatScore() {
        int score = 0;
        if (pagerPresent && !pagerShown) {
            score += 4;
        }
        if (chatFragmentPresent) {
            score += 3;
        }
        if (chatHookAttached) {
            score += 1;
        }
        return score;
    }

    boolean strongChat() {
        return pagerPresent && !pagerShown && chatFragmentPresent;
    }

    boolean strongHome() {
        return pagerPresent && pagerShown && !chatFragmentPresent;
    }

    String describe() {
        String pager = !pagerPresent ? "absent" : (pagerShown ? "shown" : "hidden");
        return "{focused=" + windowFocused
                + " resumed=" + launcherResumed
                + " decor=" + decorShown
                + " pager=" + pager
                + " tab=" + tabIndex
                + " chatFragment=" + chatFragmentPresent
                + " chatHook=" + chatHookAttached
                + " homeChrome=" + homeChromeShown
                + " scoreHome=" + homeScore()
                + " scoreChat=" + chatScore()
                + " strongHome=" + strongHome()
                + " strongChat=" + strongChat()
                + "}";
    }
}
