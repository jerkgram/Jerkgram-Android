package org.telegram.ui.jerkgram;

import android.graphics.Canvas;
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
import org.telegram.utils.glass.source.GlassSource;

// JG: owned by a CELL, never by Telegram's shared MessageDrawable. Recording another
// message into a shared RenderNode would replace earlier bubbles in the same frame.
public final class JgMessageGlassRenderer {
    private Api31 gpu;

    public boolean draw(Canvas canvas, Path shape, Rect bounds, Paint nativeFill,
                        boolean dark, boolean ghost, boolean selected, boolean outgoing, int color,
                        GlassSource wallpaper, int originY, float radius) {
        if (Build.VERSION.SDK_INT < 31 || !canvas.isHardwareAccelerated() || wallpaper == null
                || !SharedConfig.chatBlurEnabled() || bounds.isEmpty()) return false;
        // JG: existing cells must honor a runtime energy/effects toggle without waiting for recycling.
        boolean allowLiquid = Build.VERSION.SDK_INT >= 33 && LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS);
        if (gpu != null && (gpu.liquid != null) != allowLiquid) release();
        if (gpu == null) gpu = new Api31(allowLiquid);
        gpu.draw(canvas, shape, bounds, nativeFill.getAlpha(), dark, ghost, selected, outgoing,
                color, wallpaper, originY, radius);
        return true;
    }

    public void release() {
        if (gpu != null) gpu.release();
        gpu = null;
    }

    @RequiresApi(31)
    private static final class Api31 {
        private final RenderNode background = new RenderNode("JgBubbleWallpaper");
        private final RenderNode surface = new RenderNode("JgBubbleGlass");
        private final LiquidGlassEffect liquid;
        private final Paint overlay = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float blurRadius;
        // JG: only the blurred backdrop is downsampled; shape, text and refraction keep native coordinates.
        private static final int BACKDROP_SCALE = 4;
        private int surfaceWidth, surfaceHeight, surfaceTint;
        private boolean surfaceRecorded;

        Api31(boolean allowLiquid) {
            liquid = allowLiquid ? new LiquidGlassEffect(surface) : null;
        }

        void draw(Canvas canvas, Path shape, Rect bounds, int alpha, boolean dark, boolean ghost,
                  boolean selected, boolean outgoing, int nativeColor, GlassSource wallpaper,
                  int originY, float radius) {
            int width = bounds.width(), height = bounds.height();
            // JG: both themes use the restored day renderer; only the material palette changes.
            float nextBlur = AndroidUtilities.dpf2(10);
            if (blurRadius != nextBlur) {
                blurRadius = nextBlur;
                background.setRenderEffect(RenderEffect.createBlurEffect(nextBlur / BACKDROP_SCALE, nextBlur / BACKDROP_SCALE, Shader.TileMode.CLAMP));
            }
            int backdropWidth = (width + BACKDROP_SCALE - 1) / BACKDROP_SCALE;
            int backdropHeight = (height + BACKDROP_SCALE - 1) / BACKDROP_SCALE;
            background.setPosition(0, 0, backdropWidth, backdropHeight);
            surface.setPosition(0, 0, width, height);
            Canvas recording = background.beginRecording(backdropWidth, backdropHeight);
            try {
                recording.drawColor(dark ? 0xff11110b : 0xffeeeef4);
                recording.scale(1f / BACKDROP_SCALE, 1f / BACKDROP_SCALE);
                recording.translate(-bounds.left, -bounds.top - originY);
                wallpaper.draw(recording, bounds.left, bounds.top + originY,
                        bounds.right, bounds.bottom + originY);
            } finally {
                background.endRecording();
            }
            // JG: graphite remains visible over black wallpaper; retained messages stay darker.
            // Keep the same recipe in the direct album path; day stays unchanged.
            int material = dark ? (ghost ? 0xff20232a : 0xff353a46) : ColorUtils.blendARGB(nativeColor, Color.WHITE, .60f);
            if (ghost && !dark) material = ColorUtils.blendARGB(material, Color.BLACK, .24f);
            int baseAlpha = selected ? 196 : 176;
            int tint = ColorUtils.setAlphaComponent(material, dark ? Math.min(255, Math.max(176, JgAppearance.panelAlpha()) + (selected ? 20 : 0) + (ghost ? 48 : 0))
                    : Math.max(baseAlpha, JgAppearance.panelAlpha()));
            if (liquid != null) {
                liquid.update(width, height, 0, 0, radius, radius, radius, radius,
                        Math.min(AndroidUtilities.dpf2(9), Math.min(width, height) / 5f), .75f, 1.5f, tint, 0, 0, 1);
            }
            // JG: parent display lists retain the child RenderNode, not a snapshot of its pixels.
            // Re-recording the live wallpaper above updates it without re-recording this wrapper.
            if (!surfaceRecorded || surfaceWidth != width || surfaceHeight != height || surfaceTint != tint) {
                recording = surface.beginRecording(width, height);
                try {
                    int saveBackground = recording.save();
                    recording.scale(BACKDROP_SCALE, BACKDROP_SCALE);
                    recording.drawRenderNode(background);
                    recording.restoreToCount(saveBackground);
                    if (liquid == null) {
                        overlay.setColor(tint);
                        recording.drawRect(0, 0, width, height, overlay);
                    }
                } finally {
                    surface.endRecording();
                }
                surfaceWidth = width; surfaceHeight = height; surfaceTint = tint;
                surfaceRecorded = true;
            }
            surface.setAlpha(alpha / 255f);
            int save = canvas.save();
            try {
                canvas.clipPath(shape); // Keep native tails, album corners and transition masks.
                canvas.translate(bounds.left, bounds.top);
                canvas.drawRenderNode(surface);
            } finally {
                canvas.restoreToCount(save);
            }
        }

        void release() {
            background.discardDisplayList();
            surface.discardDisplayList();
        }
    }
}
