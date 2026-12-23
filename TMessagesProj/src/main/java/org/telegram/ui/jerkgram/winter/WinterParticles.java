package org.telegram.ui.jerkgram.winter;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.JgPerformance;
import org.telegram.messenger.Utilities;

import java.util.Random;

import static org.telegram.ui.jerkgram.winter.WinterSettings.*;

// JG: Shared emitter for wallpaper, screen backgrounds and the settings sample.
// Snow branch adapted from Swiftgram SGNY, 04e310c425b89525d6b21afd64ce3045c21fb98e.
// Swiftgram SGNY lightning, 04e310c425b89525d6b21afd64ce3045c21fb98e.
final class WinterParticles {
    private final View host;
    final WinterMotion motion;
    private final Random random = new Random();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Runnable tick;
    private final float density;
    private final Stream flakes = new Stream(false);
    private final Stream planes = new Stream(true);
    private int width, height, generation;
    private long lastFrame;
    private boolean scheduled;

    WinterParticles(View host) {
        this.host = host;
        tick = () -> {
            scheduled = false;
            // Keep the preview's two native message cells out of the particle redraw.
            host.invalidate(0, 0, host.getWidth(), host.getHeight());
        };
        motion = new WinterMotion(host, this::configure);
        paint.setAlpha(148);
        density = host.getResources().getDisplayMetrics().density;
    }

    void setActive(boolean active) {
        boolean wasRunning = motion.running();
        motion.setActive(active && value(MODE) != 0);
        if (wasRunning && motion.running()) configure();
    }

    private void configure() {
        final int request = ++generation;
        host.removeCallbacks(tick);
        scheduled = false;
        lastFrame = 0;
        flakes.reset();
        planes.reset();
        host.invalidate();
        if (!motion.running() || motion.stopped) return;
        int mode = value(MODE);
        flakes.rate = WinterPolicy.snowRate(mode, value(SNOW), motion.saving, motion.reduced);
        planes.rate = WinterPolicy.flightRate(mode, value(FLIGHT), motion.saving, motion.reduced, motion.hot);
        boolean snow = flakes.rate > 0, flight = planes.rate > 0;
        if (!snow && !flight) return;
        int side = Math.max(24, Math.round(24 * density));
        Utilities.themeQueue.postRunnable(() -> {
            try {
                Bitmap a = snow ? WinterAssets.snow() : null;
                Bitmap b = flight ? WinterAssets.plane(side) : null;
                AndroidUtilities.runOnUIThread(() -> {
                    if (generation != request) return;
                    flakes.texture = a;
                    planes.texture = b;
                    host.invalidate();
                });
            } catch (Exception | OutOfMemoryError error) {
                FileLog.e(error);
            }
        });
    }

    void draw(Canvas canvas) {
        if (!motion.running() || (flakes.texture == null && planes.texture == null)) return;
        long now = SystemClock.uptimeMillis();
        boolean low = motion.saving || motion.hot || JgPerformance.tier() >= JgPerformance.LOW;
        if (lastFrame == 0 || width != host.getWidth() || height != host.getHeight()) {
            width = host.getWidth();
            height = host.getHeight();
            if (width <= 0 || height <= 0) return;
            flakes.warm(low ? 150 : 400);
            planes.warm(low ? 150 : 400);
            lastFrame = now;
        }
        float dt = Math.min(100, now - lastFrame) * .001f;
        lastFrame = now;
        flakes.render(canvas, dt);
        planes.render(canvas, dt);
        if (!scheduled) {
            scheduled = true;
            host.postOnAnimationDelayed(tick, low ? 45 : 24);
        }
    }

    private final class Stream {
        final boolean flight;
        Bitmap texture;
        float rate, births;
        int count;
        // x, y, vx, vy, spin, angle, scale, age
        float[] data;

        Stream(boolean flight) { this.flight = flight; }

        void reset() {
            data = null;
            count = 0;
            births = 0;
            texture = null;
        }

        void warm(int cap) {
            if (texture == null) return;
            count = 0;
            int capacity = Math.min(cap, (int) (rate * 55) + 1);
            data = new float[capacity * 8];
            int initial = Math.min(capacity / 2, Math.round(rate * Math.min(16, height / (density * 24))));
            for (int i = 0; i < initial; i++) spawn(true);
        }

        void spawn(boolean warm) {
            if (count >= data.length) return;
            int i = count;
            count += 8;
            float theta = random.nextFloat() * 6.283185f;
            float radius = (float) Math.sqrt(random.nextFloat());
            data[i] = warm ? random.nextFloat() * width : (float) Math.cos(theta) * radius * width * .75f;
            data[i + 1] = warm ? random.nextFloat() * height : ((float) Math.sin(theta) * radius * .5f - .125f) * height;
            float speed = random.nextFloat() * 3 - .5f;
            float direction = (random.nextFloat() - .5f) * 3.141593f;
            float age = warm ? 8 + random.nextFloat() * 26 : 0;
            data[i + 2] = (speed * (float) Math.cos(direction) + age * .33f) * density;
            data[i + 3] = (speed * (float) Math.sin(direction) + age) * density;
            data[i + 4] = -28.6f + (random.nextFloat() - .5f) * 114.4f;
            data[i + 5] = random.nextFloat() * 360;
            float size = flight ? .15f + (random.nextFloat() - .5f) * .5f : .04f + (random.nextFloat() - .5f) * .3f;
            data[i + 6] = Math.max(1.5f, Math.abs(size) * (flight ? 24 : 128)) * density / texture.getWidth();
            data[i + 7] = age;
        }

        void render(Canvas canvas, float dt) {
            if (texture == null) return;
            births += dt * rate;
            while (births >= 1) {
                spawn(false);
                births--;
            }
            float half = texture.getWidth() * .5f;
            for (int i = count - 8; i >= 0; i -= 8) {
                data[i + 2] += dt * .33f * density;
                data[i + 3] += dt * density;
                float x = data[i] += data[i + 2] * dt;
                float y = data[i + 1] += data[i + 3] * dt;
                float angle = data[i + 5] += data[i + 4] * dt;
                float scale = data[i + 6], r = half * scale;
                if ((data[i + 7] += dt) >= 55 || x > width + r || y > height + r) {
                    count -= 8;
                    if (i != count) System.arraycopy(data, count, data, i, 8);
                } else if (x >= -r && y >= -r) {
                    canvas.save();
                    canvas.translate(x, y);
                    canvas.rotate(angle);
                    canvas.scale(scale, scale);
                    canvas.drawBitmap(texture, -half, -half, paint);
                    canvas.restore();
                }
            }
        }
    }
}
