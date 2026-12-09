package org.telegram.ui.jerkgram;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.GraySectionCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.chat.ViewPositionWatcher;

// JG: one settings material applied before navigation attaches the view. Native
// content, adapters, search, security flags, keyboard and setting actions stay intact.
public final class JgSettingsSurface {
    public static boolean isSettingsRoot(BaseFragment fragment) {
        return fragment instanceof org.telegram.ui.Stars.StarsIntroActivity
                || fragment instanceof org.telegram.ui.TON.TONIntroActivity
                || fragment instanceof JgSettingsFragment
                || fragment instanceof org.telegram.ui.ProfileActivity
                || fragment instanceof org.telegram.ui.SettingsActivity
                || fragment instanceof org.telegram.ui.PrivacySettingsActivity
                || fragment instanceof org.telegram.ui.LanguageSelectActivity
                || fragment instanceof org.telegram.ui.NotificationsSettingsActivity
                || fragment instanceof org.telegram.ui.DataSettingsActivity
                || fragment instanceof org.telegram.ui.ThemeActivity
                || fragment instanceof org.telegram.ui.FiltersSetupActivity
                || fragment instanceof org.telegram.ui.SessionsActivity
                || fragment instanceof org.telegram.ui.LiteModeSettingsActivity;
    }

    public static View wrap(BaseFragment fragment, View content) {
        if (content == null || !fragment.usesJgSettingsSurface() || JgGlass.factoryFor(content) != null) return content;
        return new Surface(fragment, content);
    }

    // JG: weak, view-owned panel registrations also cover dialogs shown directly
    // (without BaseFragment.showDialog). No process-wide strong View ownership.
    private static final me.vkryl.core.reference.ReferenceList<Panel> panels = new me.vkryl.core.reference.ReferenceList<>();
    private static final class Panel {
        final View root;
        final Theme.ResourcesProvider provider;
        Panel(View root, Theme.ResourcesProvider provider) { this.root = root; this.provider = provider; }
    }

    public static void preparePanel(View root, BlurredBackgroundDrawableViewFactory factory, Theme.ResourcesProvider provider) {
        if (root == null || factory == null) return;
        Panel panel = new Panel(root, provider);
        root.setTag(org.telegram.messenger.R.id.jg_glass_panel, panel);
        panels.add(panel);
        preparePanelTree(root, factory, provider);
    }

    private static void preparePanelTree(View view, BlurredBackgroundDrawableViewFactory factory, Theme.ResourcesProvider provider) {
        clearFill(view, provider);
        if (view instanceof RecyclerListView) {
            RecyclerListView list = (RecyclerListView) view;
            list.setJgSettingsGlass(true, provider);
            if (list instanceof UniversalRecyclerView) ((UniversalRecyclerView) list).adapter.setApplyBackground(false);
            if (list.hasSections()) JgGlass.applySections(list, factory, provider);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) preparePanelTree(group.getChildAt(i), factory, provider);
        }
    }

    public static void refreshPanels() {
        for (Panel panel : panels) refreshTree(panel.root, panel.provider);
    }

    private static void refreshTree(View view, Theme.ResourcesProvider provider) {
        clearFill(view, provider);
        view.invalidate();
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) refreshTree(group.getChildAt(i), provider);
        }
    }

    private static final class SavedFill {
        final Drawable original, replacement;
        final int themeKey;
        SavedFill(Drawable original, Drawable replacement, int themeKey) {
            this.original = original; this.replacement = replacement; this.themeKey = themeKey;
        }
    }

    // JG: native theme descriptions/adapters can restore solid fills after creation.
    // Preserve the original fill for OFF without changing text/icon/media alpha.
    // JG: newly attached rows can own nested solid surfaces (gift recipient cells).
    public static void clearRowFills(View view, Theme.ResourcesProvider provider) {
        clearFill(view, provider);
        if(view instanceof ViewGroup && !(view instanceof RecyclerListView)) {
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)clearRowFills(group.getChildAt(i),provider);
        }
    }
    public static void clearFill(View view, Theme.ResourcesProvider provider) {
        final int tag = org.telegram.messenger.R.id.jg_original_background;
        Drawable background = view.getBackground();
        Object saved = view.getTag(tag);
        if (saved instanceof SavedFill) {
            SavedFill fill = (SavedFill) saved;
            if (background == fill.replacement) {
                if (JgAppearance.enabled()) {
                    if (background instanceof ColorDrawable) ((ColorDrawable) background).setColor(Color.TRANSPARENT);
                } else {
                    if (fill.original instanceof ColorDrawable && fill.themeKey >= 0) {
                        ((ColorDrawable) fill.original).setColor(Theme.getColor(fill.themeKey, provider));
                    }
                    view.setBackground(fill.original);
                    view.setTag(tag, null);
                }
                return;
            }
            // A native adapter/theme replaced the background; never restore an obsolete row style.
            view.setTag(tag, null);
        }
        if (!JgAppearance.enabled() || background == null) return;
        // JG: native white-background selectors carry an opaque content layer.
        // Replace only themed row fills; preserve ripple feedback and the original for OFF.
        if (background instanceof android.graphics.drawable.RippleDrawable) {
            android.graphics.drawable.RippleDrawable ripple = (android.graphics.drawable.RippleDrawable) background;
            boolean themedFill = false;
            for (int i = 0; i < ripple.getNumberOfLayers(); i++) {
                if (ripple.getId(i) == android.R.id.mask) continue;
                Drawable layer = ripple.getDrawable(i);
                if (layer instanceof ColorDrawable) {
                    int color = ((ColorDrawable) layer).getColor();
                    themedFill |= color == Theme.getColor(Theme.key_windowBackgroundWhite, provider)
                            || color == Theme.getColor(Theme.key_windowBackgroundGray, provider)
                            || color == Theme.getColor(Theme.key_dialogBackground, provider);
                }
            }
            if (themedFill) {
                Drawable replacement = new org.telegram.ui.Cells.BaseCell.RippleDrawableSafe(
                        android.content.res.ColorStateList.valueOf(Theme.getColor(Theme.key_listSelector, provider)),
                        null, new ColorDrawable(0xffffffff));
                view.setTag(tag, new SavedFill(background, replacement, -1));
                view.setBackground(replacement);
            }
            return;
        }
        int key = -1;
        boolean replace = view instanceof ShadowSectionCell || view instanceof TextInfoPrivacyCell || view instanceof GraySectionCell;
        if (background instanceof ColorDrawable) {
            int color = ((ColorDrawable) background).getColor();
            if (color == Color.TRANSPARENT) return;
            if (color == Theme.getColor(Theme.key_windowBackgroundWhite, provider)) key = Theme.key_windowBackgroundWhite;
            else if (color == Theme.getColor(Theme.key_windowBackgroundGray, provider)) key = Theme.key_windowBackgroundGray;
            else if (color == Theme.getColor(Theme.key_dialogBackground, provider)) key = Theme.key_dialogBackground;
            replace |= key >= 0;
        } else if (android.os.Build.VERSION.SDK_INT >= 24
                && background instanceof android.graphics.drawable.GradientDrawable) {
            android.content.res.ColorStateList colors=((android.graphics.drawable.GradientDrawable)background).getColor();
            if(colors!=null && !colors.isStateful()) {
                int color=colors.getDefaultColor();
                replace |= color==Theme.getColor(Theme.key_windowBackgroundWhite,provider)
                        || color==Theme.getColor(Theme.key_dialogBackground,provider);
            }
        }
        if (replace) {
            Drawable replacement = new ColorDrawable(Color.TRANSPARENT);
            view.setTag(tag, new SavedFill(background, replacement, key));
            view.setBackground(replacement);
        }
    }

    private static final class Surface extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {
        private final BaseFragment fragment;
        private final View content;
        private final ActionBar bar;
        private final boolean ownsBar;
        private final org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable barGlass;
        private final BlurredBackgroundDrawableViewFactory factory;

        Surface(BaseFragment fragment, View content) {
            super(content.getContext());
            this.fragment = fragment;
            this.content = content;
            bar = fragment.getActionBar();
            // JG: shouldAddToContainer was disabled by the previous Surface. Remember
            // ownership across createView so a reused ActionBar cannot stay in the old tree.
            ownsBar = bar != null && (bar.shouldAddToContainer()
                    || bar.getTag(org.telegram.messenger.R.id.jg_settings_bar_owner) == fragment);
            JgProfileBackdrop backdrop = new JgProfileBackdrop(getContext(), fragment.getResourceProvider());
            backdrop.setOwner(fragment);
            backdrop.setAccount(fragment.getCurrentAccount());
            addView(backdrop, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            factory = backdrop.factory(new ViewPositionWatcher(this), this);
            JgGlass.register(this, factory);
            addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            if (ownsBar) {
                AndroidUtilities.removeFromParent(bar);
                bar.setAddToContainer(false);
                bar.setTag(org.telegram.messenger.R.id.jg_settings_bar_owner, fragment);
                addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            }
            barGlass = bar == null ? null : factory.create(bar, JgGlass.panel(fragment.getResourceProvider())).setPadding(0).setRadius(0);
            if (bar != null) {
                bar.setBackgroundColor(Color.TRANSPARENT);
                bar.setCastShadows(false);
                bar.setBackground(barGlass);
            }
            prepare(content);
        }

        private void prepare(View view) {
            if (view instanceof org.telegram.ui.Components.SectionsScrollView) {
                ((org.telegram.ui.Components.SectionsScrollView) view).setJgSettingsGlass(factory);
            }
            clearFill(view, fragment.getResourceProvider());
            if (view instanceof RecyclerListView) {
                RecyclerListView list = (RecyclerListView) view;
                list.setJgSettingsGlass(true, fragment.getResourceProvider());
                if (list instanceof UniversalRecyclerView) ((UniversalRecyclerView) list).adapter.setApplyBackground(false);
                // JG: search/recipient lists own their geometry and must not gain settings sections.
                if (list.hasSections()) JgGlass.applySections(list, factory, fragment.getResourceProvider());
                // Recycler children belong to the adapter and are handled on attach/draw.
                return;
            }
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) prepare(group.getChildAt(i));
            }
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (ownsBar) {
                bar.measure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthSpec), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightSpec), MeasureSpec.UNSPECIFIED));
                ((LayoutParams) content.getLayoutParams()).topMargin = bar.getMeasuredHeight();
            }
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            clearFill(content, fragment.getResourceProvider());
            if (bar != null && bar.getBackground() != barGlass) bar.setBackground(barGlass);
            super.dispatchDraw(canvas);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewTheme);
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.jgAppearanceChanged);
            clearTree(content);
        }

        @Override protected void onDetachedFromWindow() {
            NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewTheme);
            NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.jgAppearanceChanged);
            super.onDetachedFromWindow();
        }

        @Override public void didReceivedNotification(int id, int account, Object... args) {
            clearTree(content);
            invalidate();
        }

        private void clearTree(View view) {
            clearFill(view, fragment.getResourceProvider());
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                for (int i = 0; i < group.getChildCount(); i++) clearTree(group.getChildAt(i));
            }
        }
    }

    private JgSettingsSurface() {}
}
