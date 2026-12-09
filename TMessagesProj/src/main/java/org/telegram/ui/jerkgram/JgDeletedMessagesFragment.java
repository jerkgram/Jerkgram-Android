package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.JgDeletedMessagesStore;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class JgDeletedMessagesFragment extends BaseFragment {

    private UniversalRecyclerView listView;
    private int account;
    private final ArrayList<JgDeletedMessagesStore.DeletedMessage> deletedMessages = new ArrayList<>();
    private boolean loading, more = true;

    public JgDeletedMessagesFragment(int account) {
        this.account = account;
        setCurrentAccount(account);
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_DeletedMessages));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout contentView = new FrameLayout(context);

        listView = new UniversalRecyclerView(this, this::fillItems,
                (item, view, position, x, y) -> { if (item.id == 1) loadPage(); }, null);
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        JgGlass.install(this, contentView, listView);

        loadPage();

        return fragmentView = contentView;
    }

    // JG: keyset pages are stable when newer deletions arrive; no full archive scan.
    private void loadPage() {
        if (loading || !more) return;
        loading = true;
        long user = UserConfig.getInstance(account).getClientUserId();
        JgDeletedMessagesStore.DeletedMessage before = deletedMessages.isEmpty() ? null : deletedMessages.get(deletedMessages.size() - 1);
        JgDeletedMessagesStore store = JgDeletedMessagesStore.getInstance(account);
        store.getQueue().postRunnable(() -> {
            ArrayList<JgDeletedMessagesStore.DeletedMessage> page = store.getMessages(before);
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished || listView == null || user != UserConfig.getInstance(account).getClientUserId()) return;
                loading = false;
                more = page.size() == 100;
                deletedMessages.addAll(page);
                listView.adapter.update(false);
            });
        });
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(getString(R.string.Jg_SectionDeletedMessages)));
        if (deletedMessages.isEmpty()) {
            items.add(UItem.asShadow(getString(loading ? R.string.Loading : R.string.Jg_DeletedMessagesEmpty)));
        } else {
            for (JgDeletedMessagesStore.DeletedMessage message : deletedMessages) {
                String text = message.contentNeverLoaded ? getString(R.string.JgArchiveUnavailable)
                        : message.text == null || message.text.isEmpty() ? message.msgType : message.text;
                if (text.length() > 200) text = text.substring(0, 200) + "…";
                items.add(UItem.asSettingsCell(0, text, getUserTitle(message.senderId) + " • " + org.telegram.messenger.JgMessageTime.details(account, message.date)));
            }
            if (more) items.add(UItem.asSettingsCell(1, R.drawable.msg_download, getString(R.string.JgArchiveLoadMore)));
        }
    }

    private String getUserTitle(long senderId) {
        if (senderId == 0) {
            return LocaleController.getString(R.string.Jg_Anonymous);
        }
        return "#" + senderId;
    }
}
