package org.telegram.messenger.analytics;

// JG: Android process visibility, deliberately separate from iOS session semantics.
// Caller coalesces a real stop/start handoff before calling settleBackground().
public final class AnalyticsVisibility {
    private int started;
    private boolean foreground;
    public boolean start() {
        started++;
        if (foreground) return false;
        foreground = true;
        return true;
    }
    public boolean stop(boolean changingConfigurations) {
        started = Math.max(0, started - 1);
        return started == 0 && !changingConfigurations;
    }
    public boolean settleBackground() {
        if (started != 0 || !foreground) return false;
        foreground = false;
        return true;
    }
}
