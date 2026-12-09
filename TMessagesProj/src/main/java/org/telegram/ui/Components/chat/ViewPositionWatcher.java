package org.telegram.ui.Components.chat;

import android.graphics.PointF;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Tracks position changes of multiple Views relative to a specified ancestor ViewGroup.
 * Coordinates are computed manually by summing getX()/getY() up the hierarchy.
 *
 * Works through a single ViewTreeObserver.OnPreDrawListener attached to the given anchorView.
 */
public final class ViewPositionWatcher implements
        ViewTreeObserver.OnPreDrawListener,
        View.OnAttachStateChangeListener {

    /** Per-view position callback. The RectF is borrowed/read-only; copy it if retaining it. */
    public interface OnChangedListener {
        void onPositionChanged(@NonNull View view, @NonNull RectF rectInParent);
        // JG: factory callbacks must not keep replaced GPU drawables alive.
        default boolean isAlive() { return true; }
    }

    private final View anchorView;
    private ViewTreeObserver vto;
    private boolean listening;

    /** Per-view tracking state. */
    private static final class Tracked {
        final ViewGroup parent;
        final OnChangedListener listener;
        final RectF last = new RectF();
        boolean multiwindow;
        boolean hasLast;

        Tracked(@NonNull ViewGroup parent, @NonNull OnChangedListener listener) {
            this.parent = parent;
            this.listener = listener;
        }
    }

    private final WeakHashMap<View, List<Tracked>> tracked = new WeakHashMap<>();
    // JG: one callback per window, not per drawable or per child in that window.
    private final IdentityHashMap<ViewTreeObserver, Integer> observers = new IdentityHashMap<>();
    private final WeakHashMap<View, ViewOnPreDraw> windowWatches = new WeakHashMap<>();
    private final RectF tmpRect = new RectF(); // reused for all calculations
    private static final int[] tmpCords = new int[2];

    public ViewPositionWatcher(@NonNull View anchorView) {
        this.anchorView = anchorView;
        anchorView.addOnAttachStateChangeListener(this);
        attachIfPossible();
    }

    public void subscribe(@NonNull View view,
                          @NonNull ViewGroup parentView,
                          @NonNull OnChangedListener listener) {
        subscribe(view, parentView, listener, false);
    }

    /** Subscribe a view for tracking relative to the given parent (must be an ancestor). */
    public void subscribe(@NonNull View view,
                          @NonNull ViewGroup parentView,
                          @NonNull OnChangedListener listener,
                          boolean multiwindow) {
        Tracked t = new Tracked(parentView, listener);
        t.multiwindow = multiwindow;
        List<Tracked> tList = tracked.get(view);
        if (tList == null) {
            tList = new ArrayList<>(1);
            tracked.put(view, tList);
        }
        tList.add(t);

        computeRectInParent(view, parentView, tmpRect);
        t.last.set(tmpRect);
        // t.hasLast = true;

        ensureListening();

        if (multiwindow && !windowWatches.containsKey(view)) {
            windowWatches.put(view, new ViewOnPreDraw(view));
        }
    }

    /** Unsubscribe a specific view. */
    public void unsubscribe(@NonNull View view) {
        tracked.remove(view);
        ViewOnPreDraw watch = windowWatches.remove(view);
        if (watch != null) watch.destroy();
    }

    /** Clear all subscriptions. */
    public void clear() {
        for (ViewOnPreDraw watch : windowWatches.values()) watch.destroy();
        windowWatches.clear();
        tracked.clear();
    }

    /** Stop watching entirely. */
    public void shutdown() {
        detachIfListening();
        anchorView.removeOnAttachStateChangeListener(this);
        clear();
        // JG: also release observers whose weak View key was already collected.
        for (ViewTreeObserver observer : observers.keySet()) {
            if (observer.isAlive()) observer.removeOnPreDrawListener(this);
        }
        observers.clear();
    }

    // ─────────────── ViewTreeObserver lifecycle ───────────────

    private void attachIfPossible() {
        if (!anchorView.isAttachedToWindow()) return;
        ViewTreeObserver newVto = anchorView.getViewTreeObserver();
        if (newVto != null && newVto.isAlive()) {
            vto = newVto;
            if (!listening) {
                retainObserver(vto);
                listening = true;
            }
        }
    }

    private void ensureListening() {
        if (!listening) attachIfPossible();
    }

    private void detachIfListening() {
        if (listening && vto != null) {
            releaseObserver(vto);
        }
        listening = false;
        vto = null;
    }

    @Override
    public void onViewAttachedToWindow(@NonNull View v) {
        attachIfPossible();
    }

    @Override
    public void onViewDetachedFromWindow(@NonNull View v) {
        if (v == anchorView) {
            detachIfListening();
        }
    }

    // ─────────────── OnPreDraw ───────────────

    @Override
    public boolean onPreDraw() {
        // Reattach if VTO changed
        ViewTreeObserver current = anchorView.getViewTreeObserver();
        if (current != vto) {
            detachIfListening();
            attachIfPossible();
        }

        if (tracked.isEmpty()) return true;

        Iterator<Map.Entry<View, List<Tracked>>> entries = tracked.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry<View, List<Tracked>> e = entries.next();
            View view = e.getKey();
            List<Tracked> tList = e.getValue();
            if (view == null || tList == null) continue;
            // JG: many section drawables share the same list and ancestor. Compute that transform once.
            boolean visible = view.isAttachedToWindow() && view.isShown();
            ViewGroup measuredParent = null;
            boolean measuredMultiwindow = false;
            boolean measured = false, positionValid = false;

            for (int i = tList.size() - 1; i >= 0; i--) {
                Tracked t = tList.get(i);
                if (!t.listener.isAlive()) {
                    tList.remove(i);
                    continue;
                }
                if (!visible) continue;
                if (!measured || measuredParent != t.parent || measuredMultiwindow != t.multiwindow) {
                    measured = true;
                    measuredParent = t.parent;
                    measuredMultiwindow = t.multiwindow;
                    if (t.multiwindow) {
                        view.getLocationOnScreen(tmpCords);
                        tmpRect.set(tmpCords[0], tmpCords[1], tmpCords[0] + view.getWidth(), tmpCords[1] + view.getHeight());
                        t.parent.getLocationOnScreen(tmpCords);
                        tmpRect.offset(-tmpCords[0], -tmpCords[1]);
                        positionValid = true;
                    } else {
                        positionValid = computeRectInParent(view, t.parent, tmpRect);
                    }
                }
                if (!positionValid) continue;

                if (!t.hasLast || !tmpRect.equals(t.last)) {
                    t.last.set(tmpRect);
                    t.hasLast = true;
                    try {
                        t.listener.onPositionChanged(view, t.last); // JG: no RectF allocation per card/scroll frame.
                    } catch (Throwable ignored) {
                        // Do not crash UI if callback throws
                    }
                }
            }
            if (tList.isEmpty()) {
                entries.remove();
                ViewOnPreDraw watch = windowWatches.remove(view);
                if (watch != null) watch.destroy();
            }
        }
        return true;
    }

    // ─────────────── Coordinate calculation ───────────────

    public static float computeYCoordinateInParent(@NonNull View view, @NonNull ViewGroup parentView) {
        computeRectInParent(view, parentView, tmpRectF2);
        return tmpRectF2.top;
    }

    public static float computeXCoordinateInParent(@NonNull View view, @NonNull ViewGroup parentView) {
        computeRectInParent(view, parentView, tmpRectF2);
        return tmpRectF2.left;
    }

    private static RectF tmpRectF2 = new RectF();
    public static boolean computeCoordinatesInParent(@NonNull View view,
                                                   @NonNull ViewGroup parentView, PointF out) {
        final boolean result = computeRectInParent(view, parentView, tmpRectF2);
        if (result) {
            out.x = tmpRectF2.left;
            out.y = tmpRectF2.top;
        }

        return result;
    }

    /**
     * Compute the view's rect in parentView coordinates
     * by summing getX()/getY() up the hierarchy until reaching parentView.
     *
     * @return false if parentView is not an ancestor of view.
     */

    private static final float[] tmpOffset = new float[2];

    /** The position of {@code view} in {@code root} by the sum of the positions of its ancestors; false if not under it. */
    private static boolean computeOffsetInRoot(@NonNull View view, @NonNull View root, float[] out) {
        float left = 0f, top = 0f;
        View current = view;
        while (current != root) {
            left += current.getX();
            top += current.getY();
            final ViewParent vp = current.getParent();
            if (!(vp instanceof View)) {
                return false;
            }
            final View parent = (View) vp;
            left -= parent.getScrollX();
            top -= parent.getScrollY();
            current = parent;
        }
        out[0] = left;
        out[1] = top;
        return true;
    }

    public static boolean computeRectInParent(@NonNull View view,
                                               @NonNull View parentView,
                                               @NonNull RectF out) {
        float left = 0f;
        float top = 0f;

        View current = view;
        while (current != null && current != parentView) {
            left += current.getX();
            top  += current.getY();

            ViewParent vp = current.getParent();
            if (!(vp instanceof View)) {
                break; // the root: parentView is not an ancestor
            }
            View parent = (View) vp;
            left -= parent.getScrollX();
            top  -= parent.getScrollY();

            current = parent;
        }

        if (current != parentView) {
            // parentView is not an ancestor (e.g. a menu over the tabs of a page whose glass it is): through their
            // common root, both positions summed up to it
            if (current == null || !computeOffsetInRoot(parentView, current, tmpOffset)) {
                return false;
            }
            left -= tmpOffset[0];
            top -= tmpOffset[1];
        }

        final float l = left;
        final float t = top;
        final float r = l + view.getWidth();
        final float b = t + view.getHeight();
        out.set(l, t, r, b);
        return true;
    }







    // JG: reference counts allow anchor and external children to share one observer.
    private void retainObserver(ViewTreeObserver observer) {
        if (!observer.isAlive()) return;
        Integer count = observers.get(observer);
        if (count == null) observer.addOnPreDrawListener(this);
        observers.put(observer, count == null ? 1 : count + 1);
    }

    private void releaseObserver(ViewTreeObserver observer) {
        Integer count = observers.get(observer);
        if (count == null) return;
        if (count == 1) {
            if (observer.isAlive()) observer.removeOnPreDrawListener(this);
            observers.remove(observer);
        } else {
            observers.put(observer, count - 1);
        }
    }

    private final class ViewOnPreDraw implements View.OnAttachStateChangeListener {
        private final WeakReference<View> view;
        private ViewTreeObserver observer;

        ViewOnPreDraw(View view) {
            this.view = new WeakReference<>(view);
            view.addOnAttachStateChangeListener(this);
            if (view.isAttachedToWindow()) onViewAttachedToWindow(view);
        }

        @Override public void onViewAttachedToWindow(View view) {
            ViewTreeObserver next = view.getViewTreeObserver();
            if (observer == next) return;
            detach();
            observer = next;
            retainObserver(observer);
        }

        @Override public void onViewDetachedFromWindow(View view) { detach(); }

        private void detach() {
            if (observer != null) releaseObserver(observer);
            observer = null;
        }

        void destroy() {
            detach();
            View owner = view.get();
            if (owner != null) owner.removeOnAttachStateChangeListener(this);
        }
    }
}
