package org.telegram.messenger.analytics;

import java.util.*;
import java.io.IOException;
// JG: owner-confirmed iOS v3 semantics. All calls run on the analytics worker.
public final class AnalyticsSession implements AnalyticsConfig.Contract {
    private final AnalyticsQueue state;
    private long activeSince = -1, backgroundAt = -1;
    private long accumulated, lastSeen;
    private boolean exists, engaged;
    public AnalyticsSession(AnalyticsQueue state) {
        this.state = state;
        if (state != null) { accumulated = state.foregroundMillis; lastSeen = state.lastSeen; exists = state.sessionExists; engaged = state.engaged; }
    }
    public void foreground(long now, AnalyticsConfig.Recorder recorder) { foreground(now, System.currentTimeMillis(), recorder); }
    public void foreground(long now, long wall, AnalyticsConfig.Recorder recorder) {
        if (activeSince >= 0) return;
        long gap = backgroundAt >= 0 ? now - backgroundAt : wall - lastSeen;
        if (!exists || gap >= 1_800_000 || gap < 0) {
            exists = true; engaged = false; accumulated = 0;
            recorder.event(AnalyticsQueue.Name.session_started);
        }
        activeSince = now; lastSeen = wall;
        recorder.event(AnalyticsQueue.Name.app_opened); persist();
    }
    public void background(long now, AnalyticsConfig.Recorder recorder) {
        engagement(now, recorder);
        if (activeSince >= 0) accumulated += Math.max(0, now - activeSince);
        activeSince = -1; backgroundAt = now; lastSeen = System.currentTimeMillis(); persist();
    }
    public long engagementDeadline() { return engaged || activeSince < 0 ? -1 : activeSince + Math.max(0, 10_000 - accumulated); }
    public void engagement(long now, AnalyticsConfig.Recorder recorder) {
        if (!engaged && activeSince >= 0 && accumulated + Math.max(0, now - activeSince) >= 10_000) {
            engaged = true; recorder.event(AnalyticsQueue.Name.session_engaged);
        }
        if (activeSince >= 0) { accumulated += Math.max(0, now - activeSince); activeSince = now; }
        lastSeen = System.currentTimeMillis(); persist();
    }
    public Set<String> acknowledged(AnalyticsTransport.Reply r, List<AnalyticsQueue.Event> events) {
        Set<String> ids = new HashSet<>();
        if (r.status >= 200 && r.status < 300) for (AnalyticsQueue.Event e : events) ids.add(e.id);
        return ids;
    }
    private void persist() {
        if (state == null) return;
        state.foregroundMillis = accumulated; state.lastSeen = lastSeen; state.sessionExists = exists; state.engaged = engaged;
        try { state.persistSession(); } catch (IOException failure) { throw new IllegalStateException("Session persistence", failure); }
    }
}
