package org.telegram.ui.jerkgram.winter;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;

import org.telegram.messenger.JgPerformance;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.jerkgram.winter.WinterPlayer.*;
import org.telegram.messenger.R;
import org.telegram.ui.jerkgram.winter.WinterPolicy.Art;

// JG: Avatar-relative art. No changes to the avatar ImageReceiver or Telegram photo.
public final class WinterDecoration extends View implements ViewTreeObserver.OnPreDrawListener {
    public interface Expansion { float progress(); }
    public interface StoryRing { boolean visible(); }

    public static final class Visit {
        private final boolean cross = Utilities.random.nextBoolean();
        private long owner, target, hiddenUntil;
        private Art art = Art.OFF;
        private boolean entered, fromPhoto;
        private int lastTap = -1, lastAmbient = -1;

        private void select(long owner, long target, Art art) {
            if (this.owner == owner && this.target == target && this.art == art) return;
            this.owner = owner;
            this.target = target;
            this.art = art;
            entered = fromPhoto = false;
            hiddenUntil = 0;
            lastTap = lastAmbient = -1;
        }
    }

    private static final int STOPPED = -1, STILL = -2, BLANK = -3, PHOTO = -4;
    private static final float[] FROST = {0,.85f, .08f,.43f, .26f,.12f, .44f,0, .62f,0,
            .84f,.2f, 1,.65f, 1,1, .85f,.78f, .72f,.53f, .51f,.44f, .29f,.55f, .14f,.78f, 0,1};
    private final Visit visit;
    private final View avatar;
    private final Expansion expansion;
    private final StoryRing storyRing;
    private final WinterMotion motion;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF destination = new RectF(), hit = new RectF();
    private final Rect visible = new Rect();
    private final int[] avatarXY = new int[2], hostXY = new int[2];
    private final int slop, doubleSlop;
    private final Runnable tick = this::render;
    private final Runnable ambient = () -> react(false);
    private final Runnable single = this::singleTap;
    private final Runnable restore = this::restore;
    private final Runnable clean = this::cleanFrame;
    private WinterPlayer player;
    private Layout layout;
    private Bitmap front;
    private boolean fullyVisible, usable, failed, canAnimate, tracking, second, waiting;
    private float cx, cy, diameter, downX, downY, lastX, lastY;
    private long started, firstTapTime;
    private int sequence, phase = STOPPED, photoClip, photoFrame, delivered = -1, loops;

    public WinterDecoration(Context context, View avatar, Visit visit, Expansion expansion, StoryRing ring) {
        super(context);
        this.avatar = avatar;
        this.visit = visit;
        this.expansion = expansion;
        this.storyRing = ring;
        motion = new WinterMotion(this, this::powerChanged);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        doubleSlop = ViewConfiguration.get(context).getScaledDoubleTapSlop();
        setClickable(true);
        setLongClickable(true);
        setContentDescription(getString(R.string.JgWinterGesture));
        setVisibility(GONE);
    }

    public void bind(long owner, TLRPC.User user, boolean active) {
        if (!active) {
            motion.setActive(false);
            return;
        }
        long target = user == null || UserObject.isDeleted(user) || UserObject.isBot(user) ? 0 : user.id;
        Art art = target > 0 ? WinterSettings.resolve(owner, target, visit.cross) : Art.OFF;
        if (visit.art != art || visit.owner != owner || visit.target != target) {
            motion.setActive(false);
            visit.select(owner, target, art);
        }
        setVisibility(art == Art.OFF ? GONE : VISIBLE);
        motion.setActive(art != Art.OFF);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        motion.visibilityChanged();
    }

    @Override protected void onDetachedFromWindow() {
        motion.detach();
        super.onDetachedFromWindow();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (motion != null) motion.visibilityChanged();
    }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        if (motion != null) motion.visibilityChanged();
    }

    private void powerChanged() {
        if (!motion.running()) {
            if (getViewTreeObserver().isAlive()) getViewTreeObserver().removeOnPreDrawListener(this);
            cancel();
            if (player != null) player.close();
            player = null;
            layout = null;
            front = null;
            usable = failed = false;
            invalidate();
            return;
        }
        canAnimate = !motion.stopped && !motion.reduced && !motion.hot;
        if (player == null) {
            getViewTreeObserver().addOnPreDrawListener(this);
            int side = Math.min(JgPerformance.tier() >= JgPerformance.LOW ? 288 : 512, dp(182));
            player = new WinterPlayer(this, side);
            player.open(visit.art);
        } else if (layout != null) {
            cancel();
            player.idle();
            front = null;
            invalidate();
        }
    }

    void ready() {
        destination.setEmpty();
        layout = player.layout;
        invalidate();
    }

    private void cancel() {
        sequence++;
        phase = STOPPED;
        removeCallbacks(tick);
        removeCallbacks(ambient);
        removeCallbacks(restore);
        removeCallbacks(clean);
        removeCallbacks(single);
        tracking = waiting = second = false;
    }

    private static float smooth(float v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }

    @Override public boolean onPreDraw() {
        if (layout == null || !motion.running()) return true;
        float progress = Math.max(0, Math.min(1, expansion.progress()));
        if (progress >= 1) visit.fromPhoto = true;
        if (progress <= 0) visit.fromPhoto = false;
        float newD = avatar.getWidth() * avatar.getScaleX();
        avatar.getLocationInWindow(avatarXY);
        getLocationInWindow(hostXY);
        float x = avatarXY[0] - hostXY[0] + newD / 2;
        float y = avatarXY[1] - hostXY[1] + newD / 2;
        if (x != cx || y != cy || diameter != newD || destination.isEmpty()) {
            diameter = newD;
            cx = x;
            cy = y;
            float k = diameter / 120;
            float side = layout.side * k;
            float left = cx - layout.anchorX * side / 512;
            float top = cy - layout.anchorY * side / 512;
            destination.set(left, top, left + side, top + side);
            hit.set(cx + k * layout.hit.left, cy + k * layout.hit.top,
                    cx + k * layout.hit.right, cy + k * layout.hit.bottom);
            invalidate();
        }
        float opacity = 0;
        fullyVisible = false;
        if (avatar.isShown() && diameter > dp(46) && progress < 1 && getLocalVisibleRect(visible)) {
            float s = destination.width() / 512;
            RectF m = layout.motion;
            float left = destination.left + m.left * s, right = destination.left + m.right * s;
            float top = destination.top + m.top * s, bottom = destination.top + m.bottom * s;
            fullyVisible = visible.left <= hit.left && visible.top <= hit.top
                    && visible.right >= hit.right && visible.bottom >= hit.bottom;
            float clearance = fullyVisible
                    ? Math.min(Math.min(left - visible.left, visible.right - right),
                            Math.min(top - visible.top, visible.bottom - bottom))
                    : Math.min(Math.min(right, visible.right) - Math.max(left, visible.left),
                            Math.min(bottom, visible.bottom) - Math.max(top, visible.top));
            opacity = smooth(clearance / dp(3)) * smooth((diameter - dp(46)) / dp(32)) * avatar.getAlpha();
            if (!animated()) opacity *= 1 - smooth(progress);
        }
        int alpha = Math.round(255 * opacity);
        if (paint.getAlpha() != alpha) {
            paint.setAlpha(alpha);
            invalidate();
        }
        usable = alpha > 0;
        if (!usable) {
            if (phase != STOPPED) {
                cancel();
                player.idle();
                front = null;
            }
        } else if (visit.hiddenUntil != 0 && phase != HIDE) {
            if (phase != BLANK) blank();
        } else if (progress > 0 && animated()) {
            int clip = visit.fromPhoto ? RESTORE : HIDE;
            int frame = Math.round((visit.fromPhoto ? 1 - progress : progress) * (layout.frames[clip] - 1));
            if (phase != PHOTO || clip != photoClip || frame != photoFrame) {
                if (phase != PHOTO) cancel();
                else if (clip != photoClip) sequence++;
                phase = PHOTO;
                photoClip = clip;
                photoFrame = frame;
                player.request(sequence, clip, frame);
            }
        } else if (phase == STOPPED || phase == PHOTO) {
            play(!visit.entered && progress == 0 ? ENTRY : IDLE);
        }
        return true;
    }

    private boolean animated() { return canAnimate && !failed; }

    private void play(int clip) {
        if (!usable || layout == null) return;
        sequence++;
        removeCallbacks(tick);
        removeCallbacks(ambient);
        removeCallbacks(restore);
        if (!animated()) {
            if (clip == HIDE) {
                blank();
                return;
            }
            phase = STILL;
            front = null;
            invalidate();
            return;
        }
        phase = clip;
        started = 0;
        delivered = -1;
        loops = 0;
        render();
    }

    private void render() {
        if (layout == null || !usable) return;
        if (phase == PHOTO) {
            player.request(sequence, photoClip, photoFrame);
            return;
        }
        if (phase < 0) return;
        int frames = layout.frames[phase];
        long elapsed = started == 0 ? 0 : Math.max(0, SystemClock.uptimeMillis() - started);
        int frame = Math.min(frames - 1, (int) (elapsed * layout.fps[phase] / 1000));
        if (frame == delivered) {
            if (frame == frames - 1) {
                if (phase == HIDE) {
                    blank();
                } else if (phase == IDLE && ++loops >= (motion.saving ? 10 : 5)) {
                    react(false);
                } else if (phase == IDLE) {
                    started = 0;
                    delivered = -1;
                    player.request(sequence, IDLE, 0);
                } else {
                    play(IDLE);
                }
            } else {
                postOnAnimation(tick);
            }
        } else {
            player.request(sequence, phase, frame);
        }
    }

    Bitmap deliver(int request, int clip, int frame, Bitmap bitmap) {
        if (request != sequence) {
            removeCallbacks(tick);
            if (phase >= 0 || phase == PHOTO) postOnAnimation(tick);
            return bitmap;
        }
        if (bitmap == null) {
            failed = true;
            front = null;
            if (phase == HIDE) blank();
            else phase = STILL;
            invalidate();
            return null;
        }
        Bitmap previous = front;
        front = bitmap;
        invalidate();
        if (phase == PHOTO) {
            if (photoFrame != frame) postOnAnimation(tick);
            return previous;
        }
        if (started == 0) {
            started = SystemClock.uptimeMillis();
            visit.entered = true;
            if (clip >= TAP && clip < HIDE) visit.lastTap = clip - TAP;
            if (clip >= AMBIENT && clip < TAP) visit.lastAmbient = clip - AMBIENT;
        }
        delivered = frame;
        if (phase == IDLE && layout.frames[IDLE] == 1) {
            postDelayed(ambient, motion.saving ? 30000 : 15000);
        } else {
            boolean low = motion.saving || JgPerformance.tier() >= JgPerformance.LOW;
            postOnAnimationDelayed(tick, low ? 23 : 0);
        }
        return previous;
    }

    private void react(boolean tap) {
        if (!animated() || !usable || phase < 0 || phase >= HIDE || (tap ? phase >= TAP : phase != IDLE)) return;
        int last = tap ? visit.lastTap : visit.lastAmbient;
        boolean ordered = visit.art == Art.CROSS || visit.art == Art.WIRED
                || visit.art == Art.KASUMI || visit.art == Art.ARGENT2;
        int index = ordered ? (last + 1) % 3 : last < 0 ? Utilities.random.nextInt(3)
                : (last + 1 + Utilities.random.nextInt(2)) % 3;
        play((tap ? TAP : AMBIENT) + index);
    }

    private void blank() {
        cancel();
        phase = BLANK;
        front = null;
        player.idle();
        if (visit.hiddenUntil == 0) visit.hiddenUntil = -1;
        if (visit.hiddenUntil > 0) postDelayed(restore, Math.max(0, visit.hiddenUntil - SystemClock.elapsedRealtime()));
        invalidate();
    }

    private void cleanFrame() {
        if (phase == BLANK && visit.hiddenUntil < 0 && usable) {
            visit.hiddenUntil = SystemClock.elapsedRealtime() + 5000;
            postDelayed(restore, 5000);
        }
    }

    private void restore() {
        if (phase != BLANK) return;
        visit.hiddenUntil = 0;
        play(RESTORE);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!usable || layout == null) return;
        if (phase == BLANK) {
            if (visit.hiddenUntil < 0) {
                removeCallbacks(clean);
                postOnAnimation(clean);
            }
        } else if (front != null || !animated() || phase != ENTRY && phase != RESTORE) {
            canvas.drawBitmap(front != null ? front : layout.poster, null, destination, paint);
        }
    }

    private boolean acceptsTouch() {
        return usable && fullyVisible && paint.getAlpha() >= 240 && (phase == STILL || phase >= 0 && phase < HIDE);
    }

    private boolean contains(float x, float y) {
        if (!acceptsTouch() || !hit.contains(x, y)) return false;
        if (visit.art == Art.FROST) {
            float u = (x - hit.left) / hit.width(), v = (y - hit.top) / hit.height();
            boolean inside = false;
            for (int i = 0, j = FROST.length - 2; i < FROST.length; j = i, i += 2) {
                float a = FROST[i + 1], b = FROST[j + 1];
                if ((a > v) != (b > v) && u < FROST[i] + (FROST[j] - FROST[i]) * (v - a) / (b - a)) inside = !inside;
            }
            if (!inside) return false;
        }
        if (storyRing.visible() && Math.abs(Math.hypot(x - cx, y - cy) - diameter / 2 + dp(2)) < dp(5)) {
            if (visit.art != Art.ARGENT2 || !destination.contains(x, y)) return false;
            Bitmap image = front == null ? layout.poster : front;
            int px = (int) ((x - destination.left) * image.getWidth() / destination.width());
            int py = (int) ((y - destination.top) * image.getHeight() / destination.height());
            return (image.getPixel(Math.min(px, image.getWidth() - 1),
                    Math.min(py, image.getHeight() - 1)) >>> 24) >= 128;
        }
        return true;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return (event.getActionMasked() == MotionEvent.ACTION_HOVER_EXIT || contains(event.getX(), event.getY()))
                && super.dispatchHoverEvent(event);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX(), y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!contains(x, y)) return false;
                tracking = true;
                downX = x;
                downY = y;
                second = waiting && event.getEventTime() - firstTapTime <= ViewConfiguration.getDoubleTapTimeout()
                        && Math.hypot(x - lastX, y - lastY) <= doubleSlop;
                if (second) {
                    removeCallbacks(single);
                    waiting = false;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.hypot(x - downX, y - downY) > slop) tracking = false;
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                tracking = false;
                break;
            case MotionEvent.ACTION_UP:
                if (tracking && contains(x, y)) {
                    if (second) {
                        performLongClick();
                    } else {
                        lastX = x;
                        lastY = y;
                        firstTapTime = event.getEventTime();
                        waiting = true;
                        removeCallbacks(single);
                        postDelayed(single, ViewConfiguration.getDoubleTapTimeout());
                    }
                }
                tracking = false;
                break;
        }
        return true;
    }

    private void singleTap() {
        waiting = false;
        performClick();
    }

    @Override public boolean performClick() {
        if (!acceptsTouch()) return false;
        super.performClick();
        react(true);
        return true;
    }

    @Override public boolean performLongClick() {
        if (!acceptsTouch()) return false;
        removeCallbacks(single);
        waiting = false;
        visit.hiddenUntil = -1;
        play(HIDE);
        return true;
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setVisibleToUser(acceptsTouch());
        if (!acceptsTouch()) return;
        int[] screen = new int[2];
        getLocationOnScreen(screen);
        info.setBoundsInScreen(new Rect((int) hit.left + screen[0], (int) hit.top + screen[1],
                (int) hit.right + screen[0], (int) hit.bottom + screen[1]));
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
    }
}
