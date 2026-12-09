package org.telegram.ui.Components.blur3;

// JG: bounded, deterministic damped spring; units are normalized surface coordinates.
// Substeps keep the same dynamics at 60/120 Hz without allocating per frame.
public final class LiquidSpring {
    public float value, velocity, target;
    public void step(float seconds) {
        if (!Float.isFinite(seconds) || seconds <= 0) return;
        float remaining = Math.min(seconds, .064f);
        while (remaining > 0) {
            float dt = Math.min(remaining, 1f / 240f);
            velocity += (240f * (target - value) - 23f * velocity) * dt;
            value += velocity * dt;
            remaining -= dt;
        }
        if (!active()) { value = target; velocity = 0; }
    }
    public boolean active() { return Math.abs(value - target) > .0005f || Math.abs(velocity) > .005f; }
    public void reset() { value = velocity = target = 0; }
}
