package org.telegram.ui.jerkgram;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.Components.blur3.LiquidGlassEffect;
import org.telegram.messenger.JgPerformance;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;

public final class JgMessageGlassRenderer {
    private Api31 gpu;

    public boolean draw(Canvas canvas, Path shape, Rect bounds, Paint nativeFill,
                        boolean dark, boolean ghost, boolean selected, boolean outgoing, int color,
                        GlassSource wallpaper, int originY, float radius) {
        return draw(canvas, shape, bounds, nativeFill, dark, ghost, selected, outgoing, color,
                wallpaper, originY, radius, false);
    }

    public boolean draw(Canvas canvas, Path shape, Rect bounds, Paint nativeFill,
                        boolean dark, boolean ghost, boolean selected, boolean outgoing, int color,
                        GlassSource wallpaper, int originY, float radius, boolean scrolling) {
        if (!canvas.isHardwareAccelerated()) return false;
        int quality = JgPerformance.tier();
        if (quality >= JgPerformance.LOW || Build.VERSION.SDK_INT < 31 || wallpaper == null
                || !SharedConfig.chatBlurEnabled() || bounds.isEmpty()
                || bounds.width() > canvas.getMaximumBitmapWidth() || bounds.height() > canvas.getMaximumBitmapHeight()
                || (long) bounds.width() * bounds.height() > (quality == JgPerformance.HIGH ? 4194304 : 1048576)) {
            release();
            return false;
        }
        boolean allowLiquid = quality == JgPerformance.HIGH && Build.VERSION.SDK_INT >= 33
                && LiquidGlassEffect.supported() && LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS);
        int scale = JgPerformance.downsample();
        if (gpu != null && (gpu.allowLiquid != allowLiquid || gpu.scale != scale)) release();
        if (gpu == null) gpu = new Api31(allowLiquid, scale);
        return gpu.draw(canvas, shape, bounds, nativeFill.getAlpha(), dark, ghost, selected,
                color, wallpaper, originY, radius, scrolling);
    }

    public void release() {
        if (gpu != null) gpu.release();
        gpu = null;
    }

    @RequiresApi(31)
    private static final class Api31 {
        private final boolean allowLiquid;
        private RenderNode background, surface;
        private LiquidGlassEffect liquid;
        private final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix lastMatrix = new Matrix();
        private Bitmap lastBitmap;
        private int lastGeneration, lastX, lastY, lastWidth, lastHeight;
        private boolean lastDark;
        private float blurRadius;
        private final int scale;
        private int surfaceWidth, surfaceHeight, surfaceStep;

        Api31(boolean allowLiquid, int scale) {
            this.scale = scale;
            this.allowLiquid = allowLiquid;
        }

        boolean draw(Canvas canvas, Path shape, Rect bounds, int alpha, boolean dark, boolean ghost,
                     boolean selected, int nativeColor, GlassSource wallpaper, int originY, float radius, boolean scrolling) {
            if (alpha == 0) return true;
            int material = dark ? (ghost ? 0xff20232a : 0xff353a46) : ColorUtils.blendARGB(nativeColor, Color.WHITE, .60f);
            if (ghost && !dark) material = ColorUtils.blendARGB(material, Color.BLACK, .24f);
            int opacity = Math.max(176, JgAppearance.panelAlpha());
            if (dark) {
                opacity = Math.min(255, opacity + (selected ? 20 : 0) + (ghost ? 48 : 0));
            } else if (selected) {
                opacity = Math.max(196, opacity);
            }
            int tintAlpha = (opacity * alpha + 127) / 255;
            if (tintAlpha < alpha) {
                float backdropAlpha = (alpha - tintAlpha) / (255f - tintAlpha);
                if (!drawBackdrop(canvas, shape, bounds, backdropAlpha, dark, wallpaper, originY, radius, scrolling)) {
                    return false;
                }
            }
            overlay.setColor(ColorUtils.setAlphaComponent(material, tintAlpha));
            canvas.drawPath(shape, overlay);
            return true;
        }

        private boolean drawBackdrop(Canvas canvas, Path shape, Rect bounds, float alpha, boolean dark,
                                     GlassSource wallpaper, int originY, float radius, boolean scrolling) {
            int width = bounds.width(), height = bounds.height();
            GlassSourceBitmap source = wallpaper instanceof GlassSourceBitmap ? (GlassSourceBitmap) wallpaper : null;
            Bitmap bitmap = source == null ? null : source.getBitmap();
            if (source != null && (bitmap == null || bitmap.isRecycled())) return false;
            final int x = bounds.left, y = bounds.top + originY;
            // The chat already owns a blurred, opaque crop. Moving it needs no per-cell recording.
            if (source != null && source.isPreBlurred() && alpha == 1f && (scrolling || !allowLiquid)) {
                int save = canvas.save();
                try {
                    canvas.clipPath(shape);
                    canvas.translate(0, -originY);
                    source.draw(canvas, x, y, x + width, y + height);
                } finally {
                    canvas.restoreToCount(save);
                }
                return true;
            }
            if (background == null) {
                background = new RenderNode("JgBubbleWallpaper");
                if (allowLiquid) {
                    surface = new RenderNode("JgBubbleGlass");
                    liquid = LiquidGlassEffect.create(surface);
                }
            }
            final int generation = bitmap == null ? 0 : bitmap.getGenerationId();
            float nextBlur = source != null && source.isPreBlurred() ? 0 : AndroidUtilities.dpf2(10);
            if (blurRadius != nextBlur) {
                background.setRenderEffect(nextBlur == 0 ? null
                        : RenderEffect.createBlurEffect(nextBlur / scale, nextBlur / scale, Shader.TileMode.CLAMP));
                blurRadius = nextBlur;
            }
            if (bitmap == null || lastBitmap != bitmap || generation != lastGeneration
                    || x != lastX || y != lastY || width != lastWidth || height != lastHeight
                    || dark != lastDark || !background.hasDisplayList() || !lastMatrix.equals(source.getMatrix())) {
                int backdropWidth = (width + scale - 1) / scale;
                int backdropHeight = (height + scale - 1) / scale;
                lastBitmap = null;
                background.setPosition(0, 0, backdropWidth, backdropHeight);
                Canvas recording = background.beginRecording(backdropWidth, backdropHeight);
                try {
                    recording.drawColor(dark ? 0xff11110b : 0xffeeeef4);
                    recording.scale(1f / scale, 1f / scale);
                    recording.translate(-x, -y);
                    wallpaper.draw(recording, x, y, x + width, y + height);
                } finally {
                    background.endRecording();
                }
                if (!background.hasDisplayList()) return false;
                if (bitmap != null) {
                    lastMatrix.set(source.getMatrix());
                    lastGeneration = generation;
                    lastX = x;
                    lastY = y;
                    lastWidth = width;
                    lastHeight = height;
                    lastDark = dark;
                    lastBitmap = bitmap;
                }
            }

            final long area = (long) width * height;
            final int step = area <= 262144 ? 1 : area <= 1048576 ? 2 : 4;
            if (liquid != null) {
                liquid.update(width, height, 0, 0, radius, radius, radius, radius,
                        Math.min(AndroidUtilities.dpf2(9), Math.min(width, height) / 5f), .75f, 1.5f, Color.TRANSPARENT, 0, 0, step);
                if (!LiquidGlassEffect.supported()) {
                    liquid = null;
                    surface.setRenderEffect(null);
                    surface.discardDisplayList();
                }
            }
            if (liquid != null && (!surface.hasDisplayList() || surfaceWidth != width
                    || surfaceHeight != height || surfaceStep != step)) {
                int w = (width + step - 1) / step, h = (height + step - 1) / step;
                surface.setPosition(0, 0, w, h);
                Canvas recording = surface.beginRecording(w, h);
                try {
                    recording.scale((float) scale / step, (float) scale / step);
                    recording.drawRenderNode(background);
                } finally {
                    surface.endRecording();
                }
                if (!surface.hasDisplayList()) return false;
                surfaceWidth = width;
                surfaceHeight = height;
                surfaceStep = step;
            }
            RenderNode output = liquid != null ? surface : background;
            int outputScale = liquid != null ? step : scale;
            output.setAlpha(alpha);
            int save = canvas.save();
            try {
                canvas.clipPath(shape); // Keep native tails, album corners and transition masks.
                canvas.translate(bounds.left, bounds.top);
                if (outputScale != 1) canvas.scale(outputScale, outputScale);
                canvas.drawRenderNode(output);
            } finally {
                canvas.restoreToCount(save);
            }
            return true;
        }

        void release() {
            lastBitmap = null;
            if (surface != null) {
                surface.setRenderEffect(null);
                surface.discardDisplayList();
            }
            if (background != null) {
                background.setRenderEffect(null);
                background.discardDisplayList();
            }
        }
    }
}
