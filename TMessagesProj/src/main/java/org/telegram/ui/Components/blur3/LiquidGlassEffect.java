package org.telegram.ui.Components.blur3;

import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;

import java.util.Arrays;

@RequiresApi(api = 33)
public class LiquidGlassEffect {

    private final RenderNode node;
    // the arrow costs the shader a lot: a shape without it keeps the plain one
    private final RuntimeShader plainShader;
    private RuntimeShader arrowShader;
    private RuntimeShader shader;
    private RenderEffect effect;

    /** The effects by the phase of the node on the grid of the downsample, they keep the uniforms they were made with. */
    private RenderEffect[] effectPool;
    private float[] effectPoolCenterX;
    private float[] effectPoolCenterY;

    private static volatile String plainCode, arrowCode;
    private static volatile boolean unsupported;

    private static String code(boolean arrow) {
        String text = arrow ? arrowCode : plainCode;
        if (text == null) {
            text = AndroidUtilities.readRes(arrow ? R.raw.liquid_glass_arrow_shader : R.raw.liquid_glass_shader);
            if (arrow) arrowCode = text;
            else plainCode = text;
        }
        return text;
    }

    public static boolean supported() { return !unsupported; }

    public static LiquidGlassEffect create(RenderNode node) {
        if (unsupported) return null;
        try {
            return new LiquidGlassEffect(node);
        } catch (IllegalArgumentException | IllegalStateException error) {
            unsupported = true;
            org.telegram.messenger.FileLog.e(error);
            return null;
        }
    }

    public LiquidGlassEffect(RenderNode node) {
        this.node = node;
        shader = plainShader = new RuntimeShader(code(false));
    }

    private int downsample;
    private float width, height;
    private float radiusLeftTop;
    private float radiusRightTop;
    private float radiusRightBottom;
    private float radiusLeftBottom;
    private float thickness;
    private float intensity;
    private float index;
    private int foregroundColor;
    private boolean interactionDirty;
    private float transition;

    public boolean setTransition(float strain) {
        if (Math.abs(transition - strain) < .0001f) return false;
        transition = strain;
        interactionDirty = true;
        return true;
    }

    private float touchX = .5f, touchY = .5f, motionX, motionY, pressure;

    public boolean setInteraction(float x, float y, float mx, float my, float p) {
        if (Math.abs(x-touchX) + Math.abs(y-touchY) + Math.abs(mx-motionX)
                + Math.abs(my-motionY) + Math.abs(p-pressure) < .0001f) return false;
        touchX=x; touchY=y; motionX=mx; motionY=my; pressure=p;
        interactionDirty = true;
        return true;
    }


    private float arrowHeight, arrowTipRadius, arrowFilletRadius, arrowStripe;
    private float arrowAxisX, arrowAxisY, arrowDirX, arrowDirY;
    private boolean arrowChanged;

    /**
     * An arrow on a side of the shape (a hint), see {@link org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable#setArrow}.
     * In the pixels of the screen: the point of the edge on the arrow's axis from the shape's center, the direction out of
     * it, the half width of the stripe of the edge the arrow changes.
     */
    public void setArrow(float axisX, float axisY, float dirX, float dirY, float height, float tipRadius, float filletRadius, float stripe) {
        if (arrowAxisX != axisX || arrowAxisY != axisY || arrowDirX != dirX || arrowDirY != dirY
                || arrowHeight != height || arrowTipRadius != tipRadius || arrowFilletRadius != filletRadius || arrowStripe != stripe) {
            arrowAxisX = axisX;
            arrowAxisY = axisY;
            arrowDirX = dirX;
            arrowDirY = dirY;
            arrowHeight = height;
            arrowTipRadius = tipRadius;
            arrowFilletRadius = filletRadius;
            arrowStripe = stripe;
            arrowChanged = true;
        }
    }

    public void clearArrow() {
        setArrow(0, 0, 0, 0, 0, 0, 0, 0);
    }

    /**
     * Sizes are of the shape on the screen, its rect {@code bodyX, bodyY} from the shape's origin (the arrow is out of it).
     * The node may be downsampled: {@code downsample} pixels of the screen in a pixel of it, its origin {@code nodeOffset}
     * away from the shape's. The shader works in the pixels of the node.
     */
    public void update(
        float width, float height,
        float bodyX, float bodyY,
        float radiusLeftTop, float radiusRightTop, float radiusRightBottom, float radiusLeftBottom,

        float thickness,
        float intensity,
        float index,
        int foregroundColor,

        float nodeOffsetX, float nodeOffsetY,
        int downsample
    ) {
        if (unsupported) return;
        try {
            updateUniforms(width, height, bodyX, bodyY, radiusLeftTop, radiusRightTop, radiusRightBottom,
                    radiusLeftBottom, thickness, intensity, index, foregroundColor, nodeOffsetX, nodeOffsetY, downsample);
        } catch (IllegalArgumentException | IllegalStateException error) {
            unsupported = true;
            org.telegram.messenger.FileLog.e(error);
        }
    }

    private void updateUniforms(
        float width, float height,
        float bodyX, float bodyY,
        float radiusLeftTop, float radiusRightTop, float radiusRightBottom, float radiusLeftBottom,

        float thickness,
        float intensity,
        float index,
        int foregroundColor,

        float nodeOffsetX, float nodeOffsetY,
        int downsample
    ) {
        if (radiusLeftTop + radiusLeftBottom > height) {
            float a = radiusLeftTop / (radiusLeftTop + radiusLeftBottom);
            radiusLeftTop = height * a;
            radiusLeftBottom = height * (1.0f - a);
        }
        if (radiusRightTop + radiusRightBottom > height) {
            float a = radiusRightTop / (radiusRightTop + radiusRightBottom);
            radiusRightTop = height * a;
            radiusRightBottom = height * (1.0f - a);
        }

        if (
            interactionDirty ||
            this.downsample != downsample ||
            Math.abs(this.width - width) > 0.1f ||
            Math.abs(this.height - height) > 0.1f ||
            Math.abs(this.radiusLeftTop - radiusLeftTop) > 0.1f ||
            Math.abs(this.radiusRightTop - radiusRightTop) > 0.1f ||
            Math.abs(this.radiusRightBottom - radiusRightBottom) > 0.1f ||
            Math.abs(this.radiusLeftBottom - radiusLeftBottom) > 0.1f ||
            Math.abs(this.thickness - thickness) > 0.1f ||
            Math.abs(this.intensity - intensity) > 0.1f ||
            Math.abs(this.index - index) > 0.1f ||
            this.foregroundColor != foregroundColor ||
            arrowChanged
        ) {
            interactionDirty = false;
            arrowChanged = false;
            if (arrowHeight > 0) {
                if (arrowShader == null) {
                    arrowShader = new RuntimeShader(code(true));
                }
                shader = arrowShader;
            } else {
                shader = plainShader;
            }
            if (shader == plainShader) {
                shader.setFloatUniform("transition_strain", transition);
                shader.setFloatUniform("touch_point", touchX, touchY);
                shader.setFloatUniform("motion", motionX, motionY);
                shader.setFloatUniform("pressure", pressure);
            }
            this.foregroundColor = foregroundColor;

            final float a = Color.alpha(foregroundColor) / 255f;
            final float r = Color.red(foregroundColor) / 255f * a;
            final float g = Color.green(foregroundColor) / 255f * a;
            final float b = Color.blue(foregroundColor) / 255f * a;
            final float scale = 1f / downsample;

            this.downsample = downsample;
            this.width = width;
            this.height = height;
            this.radiusRightBottom = radiusRightBottom;
            this.radiusRightTop = radiusRightTop;
            this.radiusLeftBottom = radiusLeftBottom;
            this.radiusLeftTop = radiusLeftTop;
            this.thickness = thickness;

            shader.setFloatUniform("size", width / 2 * scale, height / 2 * scale);
            shader.setFloatUniform("radius", radiusRightBottom * scale, radiusRightTop * scale, radiusLeftBottom * scale, radiusLeftTop * scale);
            shader.setFloatUniform("thickness", thickness * scale);
            shader.setFloatUniform("refract_intensity", this.intensity = intensity);
            shader.setFloatUniform("refract_index", this.index = index);
            shader.setFloatUniform("foreground_color_premultiplied", r, g, b, a);
            if (shader == arrowShader) {
                shader.setFloatUniform("arrow", arrowHeight * scale, arrowTipRadius * scale, arrowFilletRadius * scale, arrowStripe * scale);
                shader.setFloatUniform("arrow_axis", arrowAxisX * scale, arrowAxisY * scale, arrowDirX, arrowDirY);
            }

            // and the last one for a node off the grid of the screen, e.g. a view on its way
            final int poolSize = Math.min(16, downsample * downsample) + 1;
            if (effectPool == null || effectPool.length != poolSize) {
                effectPool = new RenderEffect[poolSize];
                effectPoolCenterX = new float[poolSize];
                effectPoolCenterY = new float[poolSize];
            } else {
                Arrays.fill(effectPool, null);
            }
        }

        final float centerX = (bodyX + width / 2 - nodeOffsetX) / downsample;
        final float centerY = (bodyY + height / 2 - nodeOffsetY) / downsample;
        final boolean onGrid = nodeOffsetX == (int) nodeOffsetX && nodeOffsetY == (int) nodeOffsetY;
        final int effectIndex = onGrid
            ? (Math.floorMod((int) -nodeOffsetY, downsample) * downsample + Math.floorMod((int) -nodeOffsetX, downsample)) % (effectPool.length - 1)
            : effectPool.length - 1;
        RenderEffect phaseEffect = effectPool[effectIndex];
        if (phaseEffect == null || effectPoolCenterX[effectIndex] != centerX || effectPoolCenterY[effectIndex] != centerY) {
            shader.setFloatUniform("center", centerX, centerY);
            phaseEffect = RenderEffect.createRuntimeShaderEffect(shader, "img");
            effectPool[effectIndex] = phaseEffect;
            effectPoolCenterX[effectIndex] = centerX;
            effectPoolCenterY[effectIndex] = centerY;
        }
        if (effect != phaseEffect) {
            node.setRenderEffect(effect = phaseEffect);
        }
    }

}
