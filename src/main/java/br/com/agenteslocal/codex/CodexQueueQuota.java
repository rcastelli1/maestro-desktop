package br.com.agenteslocal.codex;

import br.com.agenteslocal.codex.CodexUsageService.UsageSnapshot;
import br.com.agenteslocal.codex.CodexUsageService.Window;

/** Persisted account-wide hold for work awaiting a Codex usage window. */
public final class CodexQueueQuota {
    private static final long UNKNOWN_RESET_BACKOFF = 120_000;

    private boolean blocked;
    private long resetsAt;
    private long lastFailureAt;

    public boolean blocked() { return blocked; }
    public long resetsAt() { return resetsAt; }

    public boolean holdAfterFailure(long now, long reportedReset) {
        boolean newlyBlocked = !blocked;
        blocked = true;
        lastFailureAt = now;
        if (reportedReset > now) resetsAt = Math.max(resetsAt, reportedReset);
        return newlyBlocked;
    }

    public boolean observe(UsageSnapshot snapshot, long requestedAt, long now) {
        if (snapshot == null || requestedAt < lastFailureAt) return false;
        Window shortWindow = snapshot.shortWindow();
        Window weeklyWindow = snapshot.weeklyWindow();
        if (shortWindow == null && weeklyWindow == null) return false;
        boolean previouslyBlocked = blocked;
        long previousReset = resetsAt;
        if (exhausted(shortWindow) || exhausted(weeklyWindow)) {
            blocked = true;
            long reset = Math.max(resetOf(shortWindow), resetOf(weeklyWindow));
            // Keep a later deadline provided by the rejection, even if the usage read is narrower.
            resetsAt = Math.max(lastFailureAt == 0 ? 0 : resetsAt, reset);
        } else if (blocked && canRelease(now)) {
            blocked = false;
            resetsAt = 0;
            lastFailureAt = 0;
        }
        return blocked != previouslyBlocked || resetsAt != previousReset;
    }

    public void resetRedeemed() {
        resetsAt = 0;
        lastFailureAt = 0;
    }

    public long pollInterval(long now) {
        if (blocked && resetsAt > 0 && now >= resetsAt) return 15_000;
        return UNKNOWN_RESET_BACKOFF;
    }

    private boolean canRelease(long now) {
        if (lastFailureAt == 0) return true;
        if (resetsAt > 0) return now >= resetsAt;
        return now - lastFailureAt >= UNKNOWN_RESET_BACKOFF;
    }

    private static boolean exhausted(Window window) {
        return window != null && window.usedPercent() >= 100;
    }

    private static long resetOf(Window window) {
        if (!exhausted(window) || window.resetsAt() == null) return 0;
        return window.resetsAt() * 1_000;
    }
}
