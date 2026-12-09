package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.JgSettingsStore;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class JgDeletedMessagesSettingsFragment extends BaseFragment {

    private UniversalRecyclerView listView;
    private long mediaBytes;

    private static final int ITEM_DELETED_MESSAGES_V2 = 1;
    private static final int ITEM_DELETED_MESSAGES_IN_CHAT = 2;
    private static final int ITEM_VIEW_DELETED = 3;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_SectionDeletedMessages));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout contentView = new FrameLayout(context);

        listView = new UniversalRecyclerView(this, this::fillItems, this::onItemClick, null);
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        JgGlass.install(this, contentView, listView);

        refreshUsage();
        return fragmentView = contentView;
    }

    private void refreshUsage() {
        org.telegram.messenger.JgDeletedMessagesStore store = org.telegram.messenger.JgDeletedMessagesStore.getInstance(currentAccount);
        store.getQueue().postRunnable(() -> {
            long bytes = store.mediaUsageBytes();
            org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                mediaBytes = bytes;
                if (listView != null) listView.adapter.update(true);
            });
        });
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        // JG: Deleted Messages v2 toggle (PER_ACCOUNT, default ON, saved values preserved).
        items.add(UItem.asHeader(getString(R.string.Jg_SectionDeletedMessages)));
        items.add(UItem.asSwitch(ITEM_DELETED_MESSAGES_V2, getString(R.string.Jg_DeletedMessagesV2)).setChecked(JgSettingsStore.deletedMessagesEnabled(currentAccount)));
        items.add(UItem.asShadow(getString(R.string.Jg_DeletedMessagesV2About)));
        // JG: Keep deleted in chat toggle (PER_ACCOUNT, default ON, saved values preserved).
        items.add(UItem.asSwitch(ITEM_DELETED_MESSAGES_IN_CHAT, getString(R.string.Jg_DeletedMessagesInChat)).setChecked(JgSettingsStore.deletedMessagesInChat(currentAccount)));
        items.add(UItem.asShadow(getString(R.string.Jg_DeletedMessagesInChatAbout)));
        // JG: View captured deleted messages
        items.add(UItem.asSettingsCell(ITEM_VIEW_DELETED, R.drawable.msg_message, getString(R.string.Jg_DeletedMessages)));
        items.add(UItem.asSwitch(4, getString(R.string.JgDeletedKeepMedia)).setChecked(JgSettingsStore.account(currentAccount).getBoolean(JgSettingsStore.Keys.DELETED_MEDIA, true)));
        items.add(UItem.asSwitch(5, getString(R.string.JgDeletedDownloadMedia)).setChecked(JgSettingsStore.account(currentAccount).getBoolean(JgSettingsStore.Keys.DELETED_AUTO_DOWNLOAD, true)));
        items.add(UItem.asSettingsCell(6, R.drawable.msg_download, getString(R.string.JgDeletedMediaLimit) + ": "
                + JgSettingsStore.account(currentAccount).getInt(JgSettingsStore.Keys.DELETED_MEDIA_LIMIT_MB, 500) + " MB"));
        items.add(UItem.asSettingsCell(7, R.drawable.msg_delete, getString(R.string.JgDeletedClearArchive)));
        items.add(UItem.asShadow(getString(R.string.JgDeletedStorageAbout) + "\n"
                + org.telegram.messenger.AndroidUtilities.formatFileSize(mediaBytes)));
        items.add(UItem.asShadow(getString(R.string.JgDeletedBackgroundAbout)));
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        int account = currentAccount;
        if (item.id == 4 || item.id == 5) {
            String key = item.id == 4 ? JgSettingsStore.Keys.DELETED_MEDIA : JgSettingsStore.Keys.DELETED_AUTO_DOWNLOAD;
            JgSettingsStore.account(account).setBoolean(key, !JgSettingsStore.account(account).getBoolean(key, true));
            listView.adapter.update(true);
            return;
        }
        if (item.id == 6) {
            showDialog(new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity())
                    .setTitle(getString(R.string.JgDeletedMediaLimit))
                    .setItems(new CharSequence[]{"100 MB", "500 MB", "1000 MB"}, (dialog, which) -> {
                        JgSettingsStore.account(account).setInt(JgSettingsStore.Keys.DELETED_MEDIA_LIMIT_MB, new int[]{100, 500, 1000}[which]);
                        org.telegram.messenger.JgDeletedMessagesStore store = org.telegram.messenger.JgDeletedMessagesStore.getInstance(account);
                        store.getQueue().postRunnable(() -> {
                            store.applyMediaBudget();
                            org.telegram.messenger.AndroidUtilities.runOnUIThread(this::refreshUsage);
                        });
                    }).create());
            return;
        }
        if (item.id == 7) {
            showDialog(new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity())
                    .setTitle(getString(R.string.JgDeletedClearArchive))
                    .setMessage(getString(R.string.JgDeletedClearArchiveAbout))
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .setPositiveButton(getString(R.string.Delete), (dialog, which) ->
                            org.telegram.messenger.JgReceivedMessages.clear(account, this::refreshUsage)).create());
            return;
        }
        if (item.id == ITEM_DELETED_MESSAGES_V2) {
            boolean enabled = !JgSettingsStore.deletedMessagesEnabled(account);
            JgSettingsStore.account(account).setBoolean(JgSettingsStore.Keys.DELETED_MESSAGES_V2, enabled);
            if (view instanceof TextCheckCell2) {
                ((TextCheckCell2) view).setChecked(enabled);
            }
            listView.adapter.update(true);
            return;
        }
        if (item.id == ITEM_DELETED_MESSAGES_IN_CHAT) {
            boolean enabled = !JgSettingsStore.deletedMessagesInChat(account);
            JgSettingsStore.account(account).setBoolean(JgSettingsStore.Keys.DELETED_MESSAGES_IN_CHAT, enabled);
            if (view instanceof TextCheckCell2) {
                ((TextCheckCell2) view).setChecked(enabled);
            }
            listView.adapter.update(true);
            return;
        }
        if (item.id == ITEM_VIEW_DELETED) {
            presentFragment(new JgDeletedMessagesFragment(account));
            return;
        }
    }
}
