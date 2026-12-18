package org.telegram.ui.jerkgram;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;

import org.telegram.messenger.AndroidUtilities;

public final class JgGlassEffect {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backdrop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect shaderBounds = new Rect();
    private boolean shadersReady, shaderGhost, shaderDark, shaderOutgoing;

    public void draw(Canvas canvas, Path path, Rect bounds, Paint nativeFill,
                     boolean dark, boolean ghost, boolean selected, Paint wallpaper) {
        draw(canvas, path, bounds, nativeFill, dark, ghost, selected, wallpaper, false);
    }

    public void draw(Canvas canvas, Path path, Rect bounds, Paint nativeFill,
                     boolean dark, boolean ghost, boolean selected, Paint wallpaper, boolean outgoing) {
        int alpha = nativeFill.getAlpha();
        if (wallpaper != null && wallpaper.getShader() != null) {
            backdrop.set(wallpaper);
            backdrop.setAlpha(alpha);
            try {
                canvas.drawPath(path, backdrop);
            } finally {
                backdrop.setShader(null);
            }
        }
        int opacity = dark ? Math.min(255, Math.max(176, JgAppearance.panelAlpha()) + (selected ? 20 : 0) + (ghost ? 48 : 0))
                : Math.max(selected ? 224 : 210, JgAppearance.panelAlpha());
        fill.set(nativeFill);
        if (dark) {
            fill.setShader(null);
            fill.setColor(ghost ? 0xff20232a : 0xff353a46);
        }
        fill.setAlpha(alpha * opacity / 255);
        canvas.drawPath(path, fill);
        fill.setShader(null);

        if (ghost && !dark) {
            shade.setColor(Color.BLACK);
            shade.setAlpha(48 * alpha / 255);
            canvas.drawPath(path, shade);
        }
        drawHighlights(canvas, path, bounds, alpha, dark, ghost, outgoing);
    }

    public void drawHighlights(Canvas canvas, Path path, Rect bounds, int alpha, boolean dark, boolean ghost) {
        drawHighlights(canvas, path, bounds, alpha, dark, ghost, false);
    }

    public void drawHighlights(Canvas canvas, Path path, Rect bounds, int alpha, boolean dark, boolean ghost, boolean outgoing) {
        prepare(bounds, dark, ghost, outgoing);
        if (!dark) {
            sheen.setAlpha(alpha);
            canvas.drawPath(path, sheen);
        }
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(AndroidUtilities.dpf2(dark ? 0.33f : 1.1f));
        rim.setAlpha(alpha);
        canvas.drawPath(path, rim);
    }

    private void prepare(Rect bounds, boolean dark, boolean ghost, boolean outgoing) {
        if (!shadersReady || !shaderBounds.equals(bounds) || shaderGhost != ghost || shaderDark != dark || shaderOutgoing != outgoing) {
            shaderBounds.set(bounds);
            shaderGhost = ghost;
            shaderDark = dark;
            shaderOutgoing = outgoing;
            shadersReady = true;
            if (!dark) {
                float height = Math.max(1, bounds.height());
                sheen.setShader(new LinearGradient(0, bounds.top, 0, bounds.top + Math.min(AndroidUtilities.dpf2(70), height * 0.55f),
                        Color.argb(ghost ? 18 : 64, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP));
            }
            int rimTop = dark ? 0x28ffffff : 0xe0ffffff;
            int rimBottom = dark ? 0x10ffffff : 0x90ffffff;
            if (ghost) {
                rimTop = dark ? 0x28ffffff : 0x64ffffff;
            }
            rim.setShader(new LinearGradient(bounds.left, bounds.top, bounds.right, bounds.bottom,
                    rimTop, rimBottom, Shader.TileMode.CLAMP));
        }
    }

}
