package org.telegram.ui.jerkgram;

import android.graphics.Canvas;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;

// JG: menus sample the same live content on every screen, not its wallpaper
// or a header-only capture. The popup is a separate window and never samples itself.
public final class JgPopupBackdrop {
    private JgPopupBackdrop() {}

    // JG: retain the binding across dismissal, but release GPU content and listeners.
    // Reopening the same sheet reuses its materials and captures a fresh first frame.
    private static final class PopupFactory extends BlurredBackgroundDrawableViewFactory {
        final View panel;
        final ViewGroup content;
        final ViewPositionWatcher watcher;
        View.OnAttachStateChangeListener attachment;
        org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable popup;

        PopupFactory(View panel, ViewGroup content, ViewPositionWatcher watcher, GlassSourceRenderNode source) {
            super(watcher, content, source);
            this.panel = panel;
            this.content = content;
            this.watcher = watcher;
        }

        @Override public org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable create(
                View view, org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider provider,
                boolean multiwindow, boolean liquid) {
            return super.create(view, provider, true, liquid);
        }

        void bindPopup(org.telegram.ui.ActionBar.Theme.ResourcesProvider provider) {
            if (popup == null) {
                popup = create(panel, JgGlass.popup(provider), true)
                        .setPadding(AndroidUtilities.dp(8)).setHasPadding(true).setRadius(AndroidUtilities.dp(12));
            } else {
                popup.setColorProvider(JgGlass.popup(provider));
            }
            panel.setBackground(popup);
        }

        void dispose() {
            if (attachment != null) {
                attachment.onViewDetachedFromWindow(panel);
                panel.removeOnAttachStateChangeListener(attachment);
            }
            watcher.shutdown();
        }
    }

    public static void bind(ItemOptions options, BaseFragment fragment) {
        bind(options.getLayout(), fragment);
    }

    public static boolean bind(View panel, BaseFragment fragment) {
        BlurredBackgroundDrawableViewFactory factory = factory(panel, fragment);
        if (factory == null) return false;
        ((PopupFactory) factory).bindPopup(fragment.getResourceProvider());
        return true;
    }

    // JG: sheets reuse capture without forcing popup bounds or a second background owner.
    public static BlurredBackgroundDrawableViewFactory factory(View panel, BaseFragment fragment) {
        if (fragment instanceof org.telegram.ui.ViewPagerActivity) {
            BaseFragment child = ((org.telegram.ui.ViewPagerActivity) fragment).getCurrentVisibleFragment();
            if (child != null) fragment = child;
        }
        if (fragment == null || !(fragment.getFragmentView() instanceof ViewGroup)) return null;
        return factory(panel, (ViewGroup) fragment.getFragmentView());
    }

    // JG: call menus have a sheet, not a BaseFragment, as their actual backdrop.
    public static boolean bind(View panel, ViewGroup content, org.telegram.ui.ActionBar.Theme.ResourcesProvider provider) {
        BlurredBackgroundDrawableViewFactory factory = factory(panel, content);
        if (factory == null) return false;
        ((PopupFactory) factory).bindPopup(provider);
        return true;
    }

    public static BlurredBackgroundDrawableViewFactory factory(View panel, ViewGroup content) {
        if (Build.VERSION.SDK_INT < 31 || !JgAppearance.enabled()
                || !SharedConfig.chatBlurEnabled() || content == null || panel == null) return null;
        // Never install a recursive capture, including inline menus and attached sheets.
        for (View view = panel; view != null; ) {
            if (view == content) return null;
            view = view.getParent() instanceof View ? (View) view.getParent() : null;
        }
        if (!content.isHardwareAccelerated()) return null;
        final int bindingTag = org.telegram.messenger.R.id.jg_popup_backdrop_bound;
        Object existing = panel.getTag(bindingTag);
        if (existing instanceof PopupFactory) {
            PopupFactory previous = (PopupFactory) existing;
            if (previous.content == content) return previous;
            previous.dispose();
            panel.setTag(bindingTag, null);
        }
        GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        // JG: 4x smaller on each axis (1/16 of the blur/lens pixels); text stays outside.
        source.setRecordingDownsample(4);
        source.setBlur(AndroidUtilities.dpf2(16));
        ViewPositionWatcher watcher = new ViewPositionWatcher(panel);
        PopupFactory factory = new PopupFactory(panel, content, watcher, source);
        panel.setTag(bindingTag, factory);
        factory.setLiquidGlassEffectAllowed(org.telegram.messenger.LiteMode.isEnabled(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS));
        View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
            private ViewTreeObserver observer;
            private ViewTreeObserver panelObserver;
            private boolean recorded;
            // JG: the presenter can be idle when the new window first becomes visible.
            private final ViewTreeObserver.OnPreDrawListener firstFrame = () -> {
                if (!recorded) record();
                return true;
            };
            private final ViewTreeObserver.OnPreDrawListener capture = () -> {
                if (record()) {
                    // A shared window is already drawing this frame; invalidating it here
                    // would make an otherwise idle sheet redraw forever.
                    if (panel.getRootView() != content.getRootView()) panel.invalidate();
                }
                return true;
            };
            private boolean record() {
                if (!JgAppearance.enabled() || !SharedConfig.chatBlurEnabled()
                        || !content.isAttachedToWindow() || !panel.isAttachedToWindow()
                        || content.getWindowVisibility() != View.VISIBLE || panel.getWindowVisibility() != View.VISIBLE
                        || !content.isShown() || (recorded && !panel.isShown())
                        || content.getWidth() <= 0 || content.getHeight() <= 0) return false;
                // Never sample a sheet which was subsequently attached inside its source.
                for (android.view.ViewParent parent = panel.getParent(); parent != null; parent = parent.getParent()) {
                    if (parent == content) return false;
                }
                // Reuse GPU display lists. No screenshots, Bitmap copies or timer loop.
                Canvas canvas = source.beginRecording(content.getWidth(), content.getHeight());
                try {
                    content.draw(canvas);
                } finally {
                    source.endRecording();
                }
                recorded = true;
                return true;
            }
            @Override public void onViewAttachedToWindow(View view) {
                observer = content.getViewTreeObserver();
                observer.addOnPreDrawListener(capture);
                panelObserver = panel.getViewTreeObserver();
                panelObserver.addOnPreDrawListener(firstFrame);
                record();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(capture);
                if (panelObserver != null && panelObserver.isAlive()) panelObserver.removeOnPreDrawListener(firstFrame);
                observer = panelObserver = null;
                recorded = false;
                source.discardDisplayList();
                // The watcher pauses on detach itself and resumes with this same View.
                // Keeping the binding avoids an empty/stale source when BottomSheet is reused.
            }
        };
        factory.attachment = attachment;
        panel.addOnAttachStateChangeListener(attachment);
        if (panel.isAttachedToWindow()) attachment.onViewAttachedToWindow(panel);
        return factory;
    }
}
