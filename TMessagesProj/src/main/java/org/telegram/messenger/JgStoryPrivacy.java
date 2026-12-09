package org.telegram.messenger;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.tl.TL_stories;

// JG: per-account story receipts; cumulative read markers cannot cross a hidden view.
public final class JgStoryPrivacy {
    public static final String HIDDEN = "JgStoryHidden";
    public static boolean hidden(int account) {
        return JgSettingsStore.ghostEnabled(account, HIDDEN);
    }
    public static boolean suppress(int account, TLObject request) {
        if (JgGhostMode.isBotSession(account)) return false;
        long did; int first;
        if (request instanceof TL_stories.TL_stories_readStories) {
            TL_stories.TL_stories_readStories r = (TL_stories.TL_stories_readStories) request;
            did = DialogObject.getPeerDialogId(r.peer); first = r.max_id;
            String key = "JgStoryHiddenFloor_" + UserConfig.getInstance(account).getClientUserId() + "_" + did;
            JgSettingsStore prefs = JgSettingsStore.account(account);
            int floor = prefs.getInt(key, 0);
            if (hidden(account)) {
                if (first > 0 && (floor == 0 || first < floor)) prefs.setInt(key, first);
                return true;
            }
            return floor > 0 && first >= floor;
        }
        if (request instanceof TL_stories.TL_stories_incrementStoryViews) {
            TL_stories.TL_stories_incrementStoryViews r=(TL_stories.TL_stories_incrementStoryViews)request;
            boolean blocked=hidden(account);
            for(int id:r.id){
                String key="JgHiddenStory_"+UserConfig.getInstance(account).getClientUserId()+"_"+DialogObject.getPeerDialogId(r.peer)+"_"+id;
                if(hidden(account)) JgSettingsStore.account(account).setBoolean(key,true);
                else blocked |= JgSettingsStore.account(account).getBoolean(key,false);
            }
            return blocked;
        }
        return false;
    }
    private JgStoryPrivacy() {}
}
