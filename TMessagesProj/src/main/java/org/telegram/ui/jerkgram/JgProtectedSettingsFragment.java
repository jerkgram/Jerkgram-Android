package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.JgProtectedContent;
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

/** Per-account policy. Child values survive while the master switch is off. */
public class JgProtectedSettingsFragment extends BaseFragment {
    private UniversalRecyclerView listView;
    static final int[] LABELS = {
            R.string.JgProtectedBypass, R.string.JgProtectedCopy,
            R.string.JgProtectedSave, R.string.JgProtectedShare,
            R.string.JgProtectedForward, R.string.JgProtectedNoAuthor,
            R.string.JgProtectedStories, R.string.JgProtectedCapture,
            R.string.JgRetainEphemeral, R.string.JgReopenEphemeral
    };

    @Override public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_SectionProtectedContent));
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
        items.add(UItem.asHeader(getString(R.string.Jg_SectionProtectedContent)));
        for (int i = 0; i < LABELS.length; i++) {
            // Master is intentionally OFF until the owner enables the feature. Children default ON,
            // except attribution removal. These defaults must match JgProtectedContent.enabled().
            boolean fallback = i != 0 && i != 5;
            items.add(UItem.asSwitch(i + 1, getString(LABELS[i])).setChecked(
                    JgSettingsStore.account(currentAccount).getBoolean(JgProtectedContent.KEYS[i], fallback)));
        }
        items.add(UItem.asShadow(getString(R.string.JgProtectedAbout)));
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        int index = item.id - 1;
        if (index < 0 || index >= LABELS.length) return;
        String key = JgProtectedContent.KEYS[index];
        boolean fallback = index != 0 && index != 5;
        JgSettingsStore.account(currentAccount).setBoolean(key,
                !JgSettingsStore.account(currentAccount).getBoolean(key, fallback));
        org.telegram.messenger.JgLog.force("JG protected setting a" + currentAccount + " key=" + key
                + " enabled=" + JgSettingsStore.account(currentAccount).getBoolean(key, fallback));
        // JG: zero dialog means the account policy changed, including already-open screens.
        org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(
                org.telegram.messenger.NotificationCenter.jgProtectedChatChanged, currentAccount, 0L);
        listView.adapter.update(true);
    }
}
