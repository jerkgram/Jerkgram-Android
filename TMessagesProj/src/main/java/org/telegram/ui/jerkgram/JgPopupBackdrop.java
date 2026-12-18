package org.telegram.ui.jerkgram;

import android.graphics.Canvas;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.JgPerformance;
import java.util.ArrayList;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;

public final class JgPopupBackdrop {
    private JgPopupBackdrop() {}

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

    public static BlurredBackgroundDrawableViewFactory factory(View panel, BaseFragment fragment) {
        if (fragment instanceof org.telegram.ui.ViewPagerActivity) {
            BaseFragment child = ((org.telegram.ui.ViewPagerActivity) fragment).getCurrentVisibleFragment();
            if (child != null) fragment = child;
        }
        if (fragment == null || !(fragment.getFragmentView() instanceof ViewGroup)) return null;
        return factory(panel, (ViewGroup) fragment.getFragmentView());
    }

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
        int captureTag = org.telegram.messenger.R.id.jg_popup_capture;
        Capture existingCapture = (Capture) content.getTag(captureTag);
        final Capture capture = existingCapture == null ? new Capture(content) : existingCapture;
        if (existingCapture == null) content.setTag(captureTag, capture);
        ViewPositionWatcher watcher = new ViewPositionWatcher(panel);
        PopupFactory factory = new PopupFactory(panel, content, watcher, capture.source);
        panel.setTag(bindingTag, factory);
        factory.setLiquidGlassEffectAllowed(org.telegram.messenger.LiteMode.isEnabled(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS));
        View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
            private ViewTreeObserver panelObserver;
            private final ViewTreeObserver.OnPreDrawListener firstFrame = () -> {
                if (capture.needsFrame()) capture.record();
                return true;
            };
            @Override public void onViewAttachedToWindow(View view) {
                capture.add(panel);
                panelObserver = panel.getViewTreeObserver();
                if (panelObserver != capture.observer) panelObserver.addOnPreDrawListener(firstFrame);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (panelObserver != null && panelObserver.isAlive()) panelObserver.removeOnPreDrawListener(firstFrame);
                panelObserver = null;
                capture.remove(panel);
            }
        };
        factory.attachment = attachment;
        panel.addOnAttachStateChangeListener(attachment);
        if (panel.isAttachedToWindow()) attachment.onViewAttachedToWindow(panel);
        return factory;
    }

    @android.annotation.TargetApi(31)
    private static final class Capture implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        final ViewGroup content;
        final GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        final ArrayList<View> panels = new ArrayList<>();
        ViewTreeObserver observer;
        int scale;
        boolean recorded;

        Capture(ViewGroup content) { this.content = content; }

        void add(View panel) {
            if (panels.contains(panel)) return;
            panels.add(panel);
            if (panels.size() == 1) {
                content.addOnAttachStateChangeListener(this);
                if (content.isAttachedToWindow()) onViewAttachedToWindow(content);
            }
        }

        void remove(View panel) {
            if (!panels.remove(panel) || !panels.isEmpty()) return;
            content.removeOnAttachStateChangeListener(this);
            onViewDetachedFromWindow(content);
        }

        @Override public void onViewAttachedToWindow(View view) {
            if (observer != null && observer.isAlive()) return;
            observer = content.getViewTreeObserver();
            observer.addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
            observer = null;
            release();
        }

        private void release() {
            if (recorded && !source.inRecording()) source.discardDisplayList();
            recorded = false;
        }

        boolean needsFrame() {
            return !recorded || scale != JgPerformance.downsample()
                    || source.needUpdateDisplayList(content.getWidth(), content.getHeight());
        }

        boolean record() {
            if (source.inRecording()) return false;
            if (JgPerformance.tier() == JgPerformance.EMERGENCY || !JgAppearance.enabled()
                    || !SharedConfig.chatBlurEnabled()) {
                release();
                return false;
            }
            if (observer == null || !content.isAttachedToWindow() || !content.isHardwareAccelerated()
                    || content.getWindowVisibility() != View.VISIBLE || !content.isShown()
                    || content.getWidth() <= 0 || content.getHeight() <= 0) return false;
            boolean visible = false;
            for (int i = 0; i < panels.size(); i++) {
                View panel = panels.get(i);
                for (android.view.ViewParent p = panel.getParent(); p != null; p = p.getParent()) {
                    if (p == content) {
                        release();
                        return false;
                    }
                }
                visible |= panel.getWindowVisibility() == View.VISIBLE && panel.isShown();
            }
            if (!visible) return false;
            int next = JgPerformance.downsample();
            if (next != scale) {
                source.setRecordingDownsample(next);
                source.setBlur(AndroidUtilities.dpf2(16));
                scale = next;
            }
            Canvas canvas = source.beginRecording(content.getWidth(), content.getHeight());
            boolean complete = false;
            try {
                content.draw(canvas);
                complete = true;
            } finally {
                source.endRecording();
                recorded = complete && observer != null && !panels.isEmpty();
                if (!recorded) source.discardDisplayList();
            }
            return recorded;
        }

        @Override public boolean onPreDraw() {
            if (record()) {
                View root = content.getRootView();
                for (int i = 0; i < panels.size(); i++) {
                    View panel = panels.get(i);
                    if (panel.getRootView() != root && panel.isShown()) panel.invalidate();
                }
            }
            return true;
        }
    }
}
