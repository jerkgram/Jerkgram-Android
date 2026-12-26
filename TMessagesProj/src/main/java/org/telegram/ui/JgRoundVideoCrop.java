package org.telegram.ui;

import android.graphics.Canvas;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.MediaController;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.utils.settings.SharedSettings;

// JG: coordinates are relative to the short edge of the already edited, upright frame.
final class JgRoundVideoCrop {
    static final int MAX_MS = 60_000;
    private final Path mask = new Path();
    private final AnimatedFloat enter;
    private float lastProgress = -1;
    private final float width, height, shortEdge;
    private final int sourceWidth, sourceHeight;
    private final boolean swapped;
    private float diameter, centerX, centerY;
    private float zoom = 1, x, y;
    private float lastX, lastY, lastSpan, downX, downY;
    private boolean moved;

    JgRoundVideoCrop(View parent, VideoEditedInfo video) {
        enter = new AnimatedFloat(parent, 240, CubicBezierInterpolator.EASE_OUT_QUINT);
        enter.set(false, true);
        swapped = video.rotationValue == 90 || video.rotationValue == 270;
        sourceWidth = swapped ? video.originalHeight : video.originalWidth;
        sourceHeight = swapped ? video.originalWidth : video.originalHeight;
        width = sourceWidth * (video.cropState == null ? 1f : video.cropState.cropPw);
        height = sourceHeight * (video.cropState == null ? 1f : video.cropState.cropPh);
        shortEdge = Math.min(width, height);
    }

    void drawTransform(Canvas canvas, int w, int h, float cx, float cy) {
        float side = Math.min(w, h);
        if (side <= 0) return;
        centerX = cx;
        centerY = cy;
        float progress = enter.set(true);
        float fit = Math.min(w / width, h / height);
        if (diameter != side || progress != lastProgress) {
            diameter = side;
            lastProgress = progress;
            float radius = side * progress / 2;
            float halfW = radius + width * fit * (1f - progress) / 2;
            float halfH = radius + height * fit * (1f - progress) / 2;
            mask.rewind();
            mask.addRoundRect(-halfW, -halfH, halfW, halfH, radius, radius, Path.Direction.CW);
        }
        canvas.clipPath(mask);
        canvas.translate(x * side, y * side);
        float scale = 1f + (side * zoom / (shortEdge * fit) - 1f) * progress;
        canvas.scale(scale, scale);
    }

    void reset() {
        x = y = 0;
        zoom = 1;
    }

    private static float limit(float value, float bound) {
        return Math.max(-bound, Math.min(bound, value));
    }

    // Returns true only for a tap, so playback can still be paused while framing.
    boolean touch(MotionEvent event, int slop) {
        if (diameter <= 0) return false;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_CANCEL) {
            moved = true;
            return false;
        }
        if (action == MotionEvent.ACTION_UP) return !moved;
        int skip = action == MotionEvent.ACTION_POINTER_UP ? event.getActionIndex() : -1;
        int a = skip == 0 ? 1 : 0;
        int b = skip == 0 || skip == 1 ? 2 : 1;
        float px = event.getX(a), py = event.getY(a), span = 0;
        if (b < event.getPointerCount()) {
            float dx = event.getX(b) - px, dy = event.getY(b) - py;
            px += dx / 2;
            py += dy / 2;
            span = (float) Math.hypot(dx, dy);
        }
        if (action == MotionEvent.ACTION_DOWN) {
            downX = px;
            downY = py;
            moved = false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (!moved && Math.abs(px - downX) < slop && Math.abs(py - downY) < slop) return false;
            moved = true;
            float next = lastSpan > 0 && span > 0 ? Math.max(1f, Math.min(8f, zoom * span / lastSpan)) : zoom;
            float factor = next / zoom;
            x = limit(x * factor + (px - centerX - (lastX - centerX) * factor) / diameter, (width * next / shortEdge - 1) / 2);
            y = limit(y * factor + (py - centerY - (lastY - centerY) * factor) / diameter, (height * next / shortEdge - 1) / 2);
            zoom = next;
        } else {
            moved = true;
        }
        lastX = px;
        lastY = py;
        lastSpan = span;
        return false;
    }

    private static float viewportFraction(int side, int length) {
        float fraction = (float) side / length;
        // TextureRenderer truncates the product, which can otherwise lose a row or column.
        return length * fraction < side ? Math.nextUp(fraction) : fraction;
    }

    void apply(VideoEditedInfo video) {
        MediaController.CropState crop = video.cropState == null ? new MediaController.CropState() : video.cropState.clone();
        int side = SharedSettings.roundVideoOutputResolution.get().getSize();
        crop.cropPx += x * shortEdge / (sourceWidth * zoom * crop.cropScale);
        crop.cropPy += y * shortEdge / (sourceHeight * zoom * crop.cropScale);
        crop.cropScale *= zoom;
        // TextureRenderer multiplies the pre-crop dimensions by cropPw/Ph for its viewport.
        int w = Math.round(side * sourceWidth / shortEdge);
        int h = Math.round(side * sourceHeight / shortEdge);
        crop.cropPw = viewportFraction(side, w);
        crop.cropPh = viewportFraction(side, h);
        crop.transformWidth = crop.transformHeight = side;
        video.resultWidth = swapped ? h : w;
        video.resultHeight = swapped ? w : h;
        video.cropState = crop;
        video.roundVideo = true;
        video.muted = false;
        video.bitrate = SharedSettings.roundVideoVideoBitrate.get();
        long start = Math.max(0, video.startTime);
        long end = video.endTime < 0 ? video.originalDuration : video.endTime;
        end = Math.min(end, start + MAX_MS * 1000L);
        if (end < video.originalDuration) video.endTime = end;
        video.estimatedDuration = (end - start + 999) / 1000;
        video.estimatedSize = (video.bitrate + 128000L) * video.estimatedDuration / 8000;
    }
}
