package org.telegram.ui.jerkgram;

import androidx.core.graphics.ColorUtils;
import android.graphics.Color;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder;

import java.util.ArrayList;

// JG: clear surfaces; the actual backdrop stays visible through the native glass renderer.
public final class JgGlass {
    private static final me.vkryl.core.reference.ReferenceList<BlurredBackgroundDrawableViewFactory> factories = new me.vkryl.core.reference.ReferenceList<>();

    public static void refreshColors() {
        for (BlurredBackgroundDrawableViewFactory factory : factories) factory.updateLinkedColors();
    }

    // JG: source ownership follows the View tree; no process-wide map or frame polling.
    public static void register(View root, BlurredBackgroundDrawableViewFactory factory) {
        root.setTag(org.telegram.messenger.R.id.jg_glass_factory, factory);
        factory.enableAppearanceTracking();
        factories.add(factory);
    }

    public static BlurredBackgroundDrawableViewFactory factoryFor(View view) {
        while (view != null) {
            Object tag = view.getTag(org.telegram.messenger.R.id.jg_glass_factory);
            if (tag instanceof BlurredBackgroundDrawableViewFactory) return (BlurredBackgroundDrawableViewFactory) tag;
            ViewParent parent = view.getParent();
            view = parent instanceof View ? (View) parent : null;
        }
        return null;
    }
    // JG: secondary labels need sufficient contrast over a moving translucent surface.
    public static int secondaryText(Theme.ResourcesProvider provider) {
        int secondary = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, provider);
        return JgAppearance.enabled() ? ColorUtils.blendARGB(secondary,
                Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, provider), 0.45f) : secondary;
    }

    public static BlurredBackgroundProvider panel(Theme.ResourcesProvider resourcesProvider) {
        return new BlurredBackgroundProviderBuilder(resourcesProvider)
                .setBackgroundColor((provider, dark) -> ColorUtils.setAlphaComponent(
                        JgAppearance.enabled() ? (dark ? Color.BLACK : Color.WHITE)
                                : Theme.getColor(Theme.key_windowBackgroundWhite, provider), JgAppearance.panelAlpha()))
                .setStrokeColorTop(0x28ffffff, 0x28ffffff)
                .setStrokeColorBottom(0x10000000, 0x10ffffff)
                .setShadowColor(0x08000000, 0x10000000)
                .setShadowLayer(AndroidUtilities.dpf2(1), 0, AndroidUtilities.dpf2(0.33f))
                .setStrokeWidth(AndroidUtilities.dpf2(0.5f), AndroidUtilities.dpf2(0.33f))
                .build();
    }

    // JG: popup menus cover live text, unlike cards over a wallpaper. Keep readable
    // material even when the blur source is unavailable or is wallpaper-only.
    public static BlurredBackgroundProvider popup(Theme.ResourcesProvider resourcesProvider) {
        return overlay(resourcesProvider, Theme.key_windowBackgroundWhite, 150);
    }

    // JG: dialog text keeps native theme colors; its backdrop uses the shared glass opacity.
    public static BlurredBackgroundProvider dialog(Theme.ResourcesProvider resourcesProvider) {
        return overlay(resourcesProvider, Theme.key_dialogBackground, 184);
    }

    private static BlurredBackgroundProvider overlay(Theme.ResourcesProvider resourcesProvider, int backgroundKey, int minimumAlpha) {
        return new BlurredBackgroundProviderBuilder(resourcesProvider)
                .setBackgroundColor((provider, dark) -> ColorUtils.setAlphaComponent(
                        JgAppearance.enabled() ? (dark ? Color.BLACK : Color.WHITE) : Theme.getColor(backgroundKey, provider),
                        // JG: a modal covers text, so retain a readable material floor.
                        Math.max(minimumAlpha, JgAppearance.panelAlpha())))
                .setStrokeColorTop(0x28ffffff, 0x28ffffff)
                .setStrokeColorBottom(0x10000000, 0x10ffffff)
                .setStrokeWidth(AndroidUtilities.dpf2(0.5f), AndroidUtilities.dpf2(0.33f))
                .build();
    }

    // JG: the same avatar backdrop and section material on every Jerkgram settings page.
    public static void install(BaseFragment fragment, FrameLayout root, UniversalRecyclerView list) {
        // JG: installing twice must not add a second backdrop, watcher or layout listener.
        if (root.getTag(org.telegram.messenger.R.id.jg_glass_factory) != null) return;
        JgProfileBackdrop backdrop = new JgProfileBackdrop(root.getContext(), fragment.getResourceProvider());
        backdrop.setOwner(fragment);
        backdrop.setAccount(fragment.getCurrentAccount());
        // JG: keep one continuous source behind the bar and content instead of sampling
        // negative coordinates above a content-only source (an opaque stripe on screen).
        fragment.getActionBar().setAddToContainer(false);
        root.addView(fragment.getActionBar(), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int top = fragment.getActionBar().getMeasuredHeight();
            if (list.getPaddingTop() != top) {
                list.setPadding(list.getPaddingLeft(), top, list.getPaddingRight(), list.getPaddingBottom());
                list.setTopGlowOffset(top);
            }
        });
        root.addView(backdrop, 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        BlurredBackgroundDrawableViewFactory factory = backdrop.factory(new ViewPositionWatcher(root), root);
        register(root, factory);
        list.adapter.setApplyBackground(false);
        list.setJgSettingsGlass(true, fragment.getResourceProvider()); // JG: also clear nested/recycled custom row fills.
        applySections(list, factory, fragment.getResourceProvider());
        fragment.getActionBar().setBackgroundColor(Color.TRANSPARENT);
        fragment.getActionBar().setCastShadows(false);
        fragment.getActionBar().setBackground(factory.create(fragment.getActionBar(), panel(fragment.getResourceProvider()))
                .setRadius(0).setPadding(0));
    }

    public static SectionRenderer applySections(RecyclerListView list, BlurredBackgroundDrawableViewFactory factory,
                                     Theme.ResourcesProvider provider) {
        return applySections(list, factory, provider, AndroidUtilities.dp(20));
    }

    public static SectionRenderer applySections(RecyclerListView list, BlurredBackgroundDrawableViewFactory factory,
                                                Theme.ResourcesProvider provider, float radius) {
        list.setBackgroundColor(Color.TRANSPARENT);
        SectionRenderer renderer = new SectionRenderer(list, factory, provider);
        if (list.hasSections()) {
            list.setSectionBackground(renderer);
        } else {
            list.setSections(AndroidUtilities.dp(12), radius, false, renderer);
        }
        return renderer;
    }

    // JG: a RenderNode is a retained reference, not a canvas snapshot. Reusing one
    // for several cards makes earlier draw commands acquire the final card's height.
    // Pool by visible draw slot, never by message/adapter index; scrolling doesn't grow it.
    public static final class SectionRenderer implements RecyclerListView.SectionBackground {
        private final View list;
        private final BlurredBackgroundDrawableViewFactory factory;
        private final Theme.ResourcesProvider provider;
        private static final class Card {
            final BlurredBackgroundDrawable drawable;
            float top = -1, bottom = -1;
            int alpha = -1;
            Card(BlurredBackgroundDrawable drawable) { this.drawable = drawable; }
        }
        private final ArrayList<Card> cards = new ArrayList<>();
        private int slot;

        public SectionRenderer(View list, BlurredBackgroundDrawableViewFactory factory,
                                Theme.ResourcesProvider provider) {
            this.list = list;
            this.factory = factory;
            this.provider = provider;
        }

        @Override public void beginDraw() { slot = 0; }

        @Override public void run(android.graphics.Canvas canvas, android.graphics.RectF rect,
                                  Float top, Float bottom, Float alpha) {
            if (slot == cards.size()) cards.add(new Card(factory.create(list, panel(provider)).setPadding(0)));
            Card card = cards.get(slot++);
            BlurredBackgroundDrawable glass = card.drawable;
            if (card.top != top || card.bottom != bottom) {
                card.top = top;
                card.bottom = bottom;
                glass.setRadius(top, top, bottom, bottom);
            }
            glass.setBounds((int) rect.left, (int) rect.top, (int) rect.right, (int) rect.bottom);
            int opacity = (int) (255 * alpha);
            if (card.alpha != opacity) {
                card.alpha = opacity;
                glass.setAlpha(opacity);
            }
            glass.draw(canvas);
        }

        public void updateColors() {
            for (Card card : cards) card.drawable.updateColors();
        }
    }

    private JgGlass() {}
}
