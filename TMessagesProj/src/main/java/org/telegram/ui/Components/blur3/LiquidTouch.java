package org.telegram.ui.Components.blur3;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

// JG: observe dispatch, never replace listeners or consume Telegram gestures.
public final class LiquidTouch {
    private LiquidTouch() {}
    @SuppressWarnings("unchecked")
    public static void bind(View view, BlurredBackgroundDrawable drawable) {
        int key = org.telegram.messenger.R.id.jg_liquid_drawables;
        ArrayList<WeakReference<BlurredBackgroundDrawable>> refs =
                (ArrayList<WeakReference<BlurredBackgroundDrawable>>) view.getTag(key);
        if (refs == null) {
            refs = new ArrayList<>(); view.setTag(key, refs);
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View v) { transition(v, true); }
                @Override public void onViewDetachedFromWindow(View v) { transition(v, false); }
            });
        }
        for (int i = refs.size() - 1; i >= 0; i--) if (refs.get(i).get() == null) refs.remove(i);
        refs.add(new WeakReference<>(drawable));
        drawable.setInteractionView(view);
        if (view.isAttachedToWindow()) drawable.onVisibilityChange(true);
    }
    @SuppressWarnings("unchecked")
    private static void transition(View view, boolean visible) {
        Object tag = view.getTag(org.telegram.messenger.R.id.jg_liquid_drawables);
        if (!(tag instanceof ArrayList)) return;
        for (WeakReference<BlurredBackgroundDrawable> ref :
                (ArrayList<WeakReference<BlurredBackgroundDrawable>>) tag) {
            BlurredBackgroundDrawable drawable = ref.get();
            if (drawable != null) drawable.onVisibilityChange(visible);
        }
    }
    public static void transitionProgress(android.graphics.drawable.Drawable drawable, float progress) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && drawable instanceof BlurredBackgroundDrawable) {
            ((BlurredBackgroundDrawable) drawable).setTransitionProgress(progress);
        }
    }

    // JG: discover hit surfaces once on DOWN. MOVE must not walk an entire chat/list.
    private static final class Gesture {
        final ArrayList<WeakReference<View>> targets = new ArrayList<>();
        final android.graphics.Matrix transform = new android.graphics.Matrix();
        final float[] point = new float[2];
    }

    public static void dispatch(View root, MotionEvent event) {
        final int key = org.telegram.messenger.R.id.jg_liquid_gesture;
        Gesture gesture = (Gesture) root.getTag(key);
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (gesture == null) {
                gesture = new Gesture();
                root.setTag(key, gesture);
            }
            // A new gesture also cancels an interrupted stream before rebuilding hit targets.
            for (WeakReference<View> ref : gesture.targets) {
                View view = ref.get();
                if (view != null) notify(view, MotionEvent.ACTION_CANCEL, 0, 0);
            }
            gesture.targets.clear();
            if (android.os.Build.VERSION.SDK_INT < 33 || !org.telegram.ui.jerkgram.JgAppearance.enabled()
                    || !org.telegram.messenger.LiteMode.isEnabled(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS)) return;
            collect(root, event.getX(), event.getY(), gesture);
        }
        if (gesture == null || gesture.targets.isEmpty()) return;
        for (int i = gesture.targets.size() - 1; i >= 0; i--) {
            View target = gesture.targets.get(i).get();
            if (target == null) {
                gesture.targets.remove(i);
                continue;
            }
            if (!target.isAttachedToWindow() || !target.isShown()
                    || target.getRootView() != root.getRootView()) {
                notify(target, MotionEvent.ACTION_CANCEL, 0, 0);
                gesture.targets.remove(i);
                continue;
            }
            gesture.transform.reset();
            root.transformMatrixToGlobal(gesture.transform);
            target.transformMatrixToLocal(gesture.transform);
            gesture.point[0] = event.getX();
            gesture.point[1] = event.getY();
            gesture.transform.mapPoints(gesture.point);
            notify(target, action, gesture.point[0], gesture.point[1]);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_DOWN) gesture.targets.clear();
    }

    @SuppressWarnings("unchecked")
    private static void notify(View view, int action, float x, float y) {
        Object tag = view.getTag(org.telegram.messenger.R.id.jg_liquid_drawables);
        if (!(tag instanceof ArrayList)) return;
        ArrayList<WeakReference<BlurredBackgroundDrawable>> refs =
                (ArrayList<WeakReference<BlurredBackgroundDrawable>>) tag;
        for (int i = refs.size() - 1; i >= 0; i--) {
            BlurredBackgroundDrawable drawable = refs.get(i).get();
            if (drawable == null) refs.remove(i);
            else drawable.onInteraction(action, x, y);
        }
    }

    private static void collect(View view, float x, float y, Gesture gesture) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0
                || x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) return;
        Object tag = view.getTag(org.telegram.messenger.R.id.jg_liquid_drawables);
        if (tag instanceof ArrayList && !((ArrayList<?>) tag).isEmpty()) {
            gesture.targets.add(new WeakReference<>(view));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                collect(child, (x + view.getScrollX() - child.getX() + (child.getScaleX() - 1) * child.getPivotX()) / Math.max(.01f, child.getScaleX()),
                        (y + view.getScrollY() - child.getY() + (child.getScaleY() - 1) * child.getPivotY()) / Math.max(.01f, child.getScaleY()), gesture);
            }
        }
    }
}
