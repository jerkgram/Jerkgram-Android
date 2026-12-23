package org.telegram.ui.jerkgram.winter;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.CallLogActivity;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.NewsActivity;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.jerkgram.JgProfileBackdrop;

import static org.telegram.ui.jerkgram.winter.WinterSettings.*;

// JG: One lifecycle owner per fragment view, including the children of MainTabsActivity.
public final class WinterScreen {
    private final FrameLayout root;
    private final BaseFragment fragment;
    private final int area;
    private Layer layer;
    private boolean active;

    public static WinterScreen bind(BaseFragment fragment, View view) {
        if (!(view instanceof FrameLayout)) return null;
        int area;
        if (fragment instanceof WinterSettingsFragment) {
            area = 0; // The sample draws directly between its wallpaper and its bubbles.
        } else if (fragment instanceof ChatActivity) {
            area = MESSAGES;
        } else if (fragment instanceof DialogsActivity) {
            area = DIALOGS;
        } else if (fragment instanceof ProfileActivity) {
            long id = ((ProfileActivity) fragment).winterUserId();
            area = id <= 0 ? COMMUNITIES : id == fragment.getUserConfig().getClientUserId() ? SELF : USERS;
        } else if (fragment instanceof ContactsActivity || fragment instanceof CallLogActivity || fragment instanceof NewsActivity) {
            area = OTHER;
        } else if (fragment.usesJgSettingsSurface() || org.telegram.ui.jerkgram.JgGlass.factoryFor(view) != null) {
            area = SETTINGS;
        } else {
            return null;
        }
        return new WinterScreen(fragment, (FrameLayout) view, area);
    }

    private WinterScreen(BaseFragment fragment, FrameLayout root, int area) {
        this.fragment = fragment;
        this.root = root;
        this.area = area;
    }

    public void setActive(boolean visible) {
        if (active == visible) return;
        active = visible;
        if (fragment instanceof WinterSettingsFragment) {
            ((WinterSettingsFragment) fragment).previewActive(visible);
            return;
        }
        if (fragment instanceof ProfileActivity) ((ProfileActivity) fragment).setWinterActive(visible);
        boolean show = visible && WinterPolicy.show(value(MODE), value(AREAS), area);
        if (show && layer == null) {
            int index = 0;
            View wallpaper = root instanceof SizeNotifierFrameLayout ? ((SizeNotifierFrameLayout) root).backgroundView : null;
            for (int i = 0; i < root.getChildCount(); i++) {
                View child = root.getChildAt(i);
                if (child == wallpaper || child instanceof JgProfileBackdrop) index = i + 1;
            }
            layer = new Layer(root.getContext());
            if (root instanceof ChatActivity.ChatActivityFragmentView) {
                ((ChatActivity.ChatActivityFragmentView) root).setWinterLayer(layer);
            }
            root.addView(layer, index, new FrameLayout.LayoutParams(-1, -1));
        }
        if (layer != null) layer.particles.setActive(show);
    }

    public void release() {
        setActive(false);
        if (layer != null) {
            if (root instanceof ChatActivity.ChatActivityFragmentView) {
                ((ChatActivity.ChatActivityFragmentView) root).setWinterLayer(null);
            }
            root.removeView(layer);
        }
        layer = null;
    }

    private static final class Layer extends View {
        final WinterParticles particles = new WinterParticles(this);
        Layer(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setFocusable(false);
            setClickable(false);
        }

        @Override protected void onDraw(Canvas canvas) { particles.draw(canvas); }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            particles.motion.visibilityChanged();
        }
        @Override protected void onDetachedFromWindow() {
            particles.motion.detach();
            super.onDetachedFromWindow();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (particles != null) particles.motion.visibilityChanged();
        }
        @Override protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            if (particles != null) particles.motion.visibilityChanged();
        }
    }
}
