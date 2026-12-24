package com.wechatglass;

import android.util.Log;

/**
 * Turns noisy UI probes into a stable page state.
 *
 * <p>Signals can disagree while WeChat runs its open/close animations (for
 * example the pager is hidden before the chat fragment has attached). The
 * arbiter therefore keeps a stable state, requires two polls for weak
 * transitions, allows agreed strong signals through immediately, and never
 * changes state while the launcher is not the focused foreground window.
 */
final class UiStateArbiter {

    private static final String TAG = "WeChatGlassState";
    private static final int REQUIRED_TICKS = 2;
    private static final int SCORE_MARGIN = 2;
    private static final int HISTORY_SIZE = 16;

    private UiState stable = UiState.UNKNOWN;
    private UiState candidate = UiState.UNKNOWN;
    private int candidateTicks;
    private UiStateSnapshot lastSnapshot;
    private final UiStateSnapshot[] history = new UiStateSnapshot[HISTORY_SIZE];
    private int historyCount;
    private int historyHead;

    UiState update(UiStateSnapshot snapshot) {
        if (snapshot == null) {
            return stable;
        }
        lastSnapshot = snapshot;
        remember(snapshot);
        if (!snapshot.foreground()) {
            candidate = stable;
            candidateTicks = 0;
            return stable;
        }

        int home = snapshot.homeScore();
        int chat = snapshot.chatScore();
        UiState next = UiState.UNKNOWN;
        if (chat >= home + SCORE_MARGIN) {
            next = UiState.EMBEDDED_CHAT;
        } else if (home >= chat + SCORE_MARGIN) {
            next = UiState.HOME;
        }

        if (next == UiState.EMBEDDED_CHAT && snapshot.strongChat()) {
            return transition(next, snapshot, "strong-chat");
        }
        if (next == UiState.HOME && snapshot.strongHome()) {
            return transition(next, snapshot, "strong-home");
        }
        if (next == UiState.UNKNOWN) {
            if (candidate != UiState.UNKNOWN) {
                Log.d(TAG, "conflict " + snapshot.describe());
            }
            candidate = UiState.UNKNOWN;
            candidateTicks = 0;
            return stable;
        }
        if (next == candidate) {
            candidateTicks++;
        } else {
            candidate = next;
            candidateTicks = 1;
            Log.d(TAG, "candidate=" + next + " " + snapshot.describe());
        }
        if (candidateTicks >= REQUIRED_TICKS) {
            return transition(next, snapshot, "debounced");
        }
        return stable;
    }

    private UiState transition(UiState next, UiStateSnapshot snapshot, String why) {
        candidate = next;
        candidateTicks = 0;
        if (stable != next) {
            Log.i(TAG, "state " + stable + " -> " + next + " (" + why + ") "
                    + snapshot.describe());
            stable = next;
        }
        return stable;
    }

    private void remember(UiStateSnapshot snapshot) {
        history[historyHead] = snapshot;
        historyHead = (historyHead + 1) % HISTORY_SIZE;
        if (historyCount < HISTORY_SIZE) {
            historyCount++;
        }
    }

    UiState state() {
        return stable;
    }

    UiStateSnapshot lastSnapshot() {
        return lastSnapshot;
    }

    /** Compact recent history for diagnostics; oldest first. */
    String historyDump() {
        StringBuilder out = new StringBuilder();
        for (int i = historyCount; i > 0; i--) {
            int index = (historyHead - i + HISTORY_SIZE) % HISTORY_SIZE;
            UiStateSnapshot snapshot = history[index];
            if (snapshot == null) {
                continue;
            }
            if (out.length() > 0) {
                out.append(" | ");
            }
            out.append(snapshot.describe());
        }
        return out.toString();
    }
}
