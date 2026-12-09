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
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

// JG: global material controls and independent account-bound video-avatar playback.
public final class JgAppearanceSettingsFragment extends BaseFragment {
    private static final int ANIMATION = 1, GLASS = 2;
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
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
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
