package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.JgSettingsStore;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.messenger.JgPerformance;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public final class JgAppearanceSettingsFragment extends BaseFragment {
    private static final int ANIMATION = 1, GLASS = 2, QUALITY = 3, WINTER = 4;
    private static final int HIDE_CONTACTS = 274, HIDE_NEWS = 275;

    static void addTabSettings(ArrayList<UItem> items) {
        JgSettingsStore store = JgSettingsStore.global();
        items.add(UItem.asHeader(getString(R.string.Jg_BottomTabs)));
        items.add(UItem.asSwitch(HIDE_CONTACTS, getString(R.string.Jg_HideContactsTab))
                .setChecked(store.getBoolean(JgSettingsStore.Keys.HIDE_CONTACTS_TAB, false)));
        items.add(UItem.asSwitch(HIDE_NEWS, getString(R.string.Jg_HideNewsTab))
                .setChecked(store.getBoolean(JgSettingsStore.Keys.HIDE_NEWS_TAB, false)));
    }

    static boolean toggleTab(int id) {
        if (id != HIDE_CONTACTS && id != HIDE_NEWS) return false;
        String key = id == HIDE_NEWS ? JgSettingsStore.Keys.HIDE_NEWS_TAB : JgSettingsStore.Keys.HIDE_CONTACTS_TAB;
        JgSettingsStore store = JgSettingsStore.global();
        store.setBoolean(key, !store.getBoolean(key, false));
        org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(
                org.telegram.messenger.NotificationCenter.jgAppearanceChanged);
        return true;
    }

    private static String[] modes() {
        return new String[]{getString(R.string.Jg_ModeAuto), getString(R.string.Jg_ModeHigh),
                getString(R.string.Jg_ModeBalanced), getString(R.string.Jg_ModeLow), getString(R.string.Jg_ModeEmergency)};
    }

    static UItem qualityRow(int id) {
        return UItem.asButton(id, getString(R.string.Jg_RenderQuality), modes()[JgPerformance.selection()]);
    }

    static void showQuality(BaseFragment owner, Runnable update) {
        if (owner.getParentActivity() == null) return;
        owner.showDialog(new AlertDialog.Builder(owner.getParentActivity(), owner.getResourceProvider())
                .setTitle(getString(R.string.Jg_RenderQuality))
                .setItems(modes(), (dialog, index) -> {
                    JgPerformance.select(index);
                    if (owner.getFragmentView() != null) update.run();
                }).create());
    }

    private static final int[] LEVELS = {0, 25, 50, 70, 85, 90};
    private UniversalRecyclerView list;

    @Override public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_SectionAppearance));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        FrameLayout content = new FrameLayout(context);
        list = new UniversalRecyclerView(this, this::fillItems, this::onItemClick, null);
        content.addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        JgGlass.install(this, content, list);
        return fragmentView = content;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.Jg_SectionAppearance)));
        items.add(UItem.asButton(WINTER, getString(R.string.JgWinterTitle)));
        items.add(qualityRow(QUALITY));
        items.add(UItem.asSwitch(GLASS, getString(R.string.Jg_GlassInterface)).setChecked(JgAppearance.enabled()));
        items.add(UItem.asShadow(getString(R.string.Jg_GlassInterfaceAbout)));
        if (JgAppearance.enabled()) {
            items.add(UItem.asHeader(getString(R.string.Jg_GlassTransparency)));
            String[] choices = new String[LEVELS.length];
            int selected = 0;
            for (int i = 0; i < LEVELS.length; i++) {
                choices[i] = org.telegram.messenger.LocaleController.formatString(R.string.Jg_GlassPercent, LEVELS[i]);
                if (Math.abs(LEVELS[i] - JgAppearance.transparency()) < Math.abs(LEVELS[selected] - JgAppearance.transparency())) selected = i;
            }
            items.add(UItem.asSlideView(choices, selected, index -> JgAppearance.setTransparency(LEVELS[index])));
            items.add(UItem.asShadow(getString(R.string.Jg_GlassTransparencyAbout)));
        }
        items.add(UItem.asSwitch(ANIMATION, getString(R.string.Jg_AnimatedBackground)).setChecked(
                JgSettingsStore.account(currentAccount).getBoolean(JgSettingsStore.Keys.ANIMATED_BACKGROUND, true)));
        items.add(UItem.asShadow(getString(R.string.Jg_AnimatedBackgroundAbout)));
        addTabSettings(items);
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        if (toggleTab(item.id)) {
            list.adapter.update(true);
            return;
        }
        if (item.id == WINTER) {
            org.telegram.ui.jerkgram.winter.WinterSettingsFragment.open(this);
            return;
        }
        if (item.id == QUALITY) {
            showQuality(this, () -> list.adapter.update(true));
            return;
        }
        if (item.id == GLASS) {
            JgAppearance.setEnabled(!JgAppearance.enabled());
            list.adapter.update(true);
            return;
        }
        if (item.id != ANIMATION) return;
        JgSettingsStore store = JgSettingsStore.account(currentAccount);
        store.setBoolean(JgSettingsStore.Keys.ANIMATED_BACKGROUND,
                !store.getBoolean(JgSettingsStore.Keys.ANIMATED_BACKGROUND, true));
        JgProfileBackdrop.refreshAnimationSettings(currentAccount);
        list.adapter.update(true);
    }
}
