package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.JgGhostMode;
import org.telegram.messenger.JgSettingsStore;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

// JG: independent switches, bound to this fragment's account, with no invented master gate.
public class JgGhostSettingsFragment extends BaseFragment {
    private UniversalRecyclerView listView;
    private static final int[] LABELS = {
        R.string.Jg_ReadGhost, R.string.Jg_HideOnline, R.string.Jg_HideTyping,
        R.string.Jg_HideRecording, R.string.Jg_HideUploading, R.string.Jg_HideStickerActivity,
        R.string.Jg_HideGameActivity, R.string.Jg_HideEmojiActivity, R.string.Jg_DelayedSend
    };

    @Override
    public boolean onFragmentCreate() {
        return !JgGhostMode.isBotSession(currentAccount) && super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_SectionGhostMode));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        FrameLayout content = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onItemClick, null);
        content.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        JgGlass.install(this, content, listView);
        return fragmentView = content;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.Jg_SectionGhostMode)));
        for (int i = 0; i < LABELS.length; i++) {
            items.add(UItem.asSwitch(i + 1, getString(LABELS[i])).setChecked(
                    JgSettingsStore.ghostEnabled(currentAccount, JgGhostMode.SETTING_KEYS[i])));
        }
        items.add(UItem.asShadow(getString(R.string.Jg_GhostAbout)));
        items.add(UItem.asShadow(getString(R.string.Jg_GhostDelayAbout)));
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        int index = item.id - 1;
        if (index < 0 || index >= LABELS.length) return;
        String key = JgGhostMode.SETTING_KEYS[index];
        JgSettingsStore.account(currentAccount).setBoolean(key, !JgSettingsStore.ghostEnabled(currentAccount, key));
        listView.adapter.update(true);
    }
}
