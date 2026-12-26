package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.JgSettingsStore;
import org.telegram.messenger.analytics.AnalyticsRuntime;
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

public class JgSettingsFragment extends BaseFragment implements org.telegram.messenger.NotificationCenter.NotificationCenterDelegate {

    private UniversalRecyclerView listView;
    private final java.util.HashMap<Integer, Runnable> actions = new java.util.HashMap<>();

    private void toggle(ArrayList<UItem> items, int id, int label, JgSettingsStore store,
                        String key, boolean fallback, Runnable changed) {
        items.add(UItem.asSwitch(id, getString(label)).setChecked(store.getBoolean(key, fallback)));
        actions.put(id, () -> {
            store.setBoolean(key, !store.getBoolean(key, fallback));
            if (changed != null) changed.run();
            listView.adapter.update(true);
        });
    }

    @Override public void onResume() {
        super.onResume();
        if (listView != null) listView.adapter.update(false);
    }


    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        org.telegram.messenger.NotificationCenter.getGlobalInstance().addObserver(this,
                org.telegram.messenger.NotificationCenter.jgFilteringChanged);
        org.telegram.messenger.JgFiltering.load(currentAccount);
        return true;
    }

    @Override public void onFragmentDestroy() {
        org.telegram.messenger.NotificationCenter.getGlobalInstance().removeObserver(this,
                org.telegram.messenger.NotificationCenter.jgFilteringChanged);
        super.onFragmentDestroy();
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (args.length > 0 && args[0] instanceof Integer && (Integer) args[0] == currentAccount && listView != null) {
            listView.adapter.update(true);
        }
    }

    private static final int ITEM_GHOST_MODE = 1;
    private static final int ITEM_MESSAGES = 2;
    private static final int ITEM_PROTECTED_CONTENT = 3;
    private static final int ITEM_MEDIA_STORIES = 4;
    private static final int ITEM_APPEARANCE = 5;
    private static final int ITEM_DEBUG_RESEARCH = 6;
    private static final int ITEM_ABOUT = 7;
    private static final int ITEM_PROFILE_INFO = 8;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_Settings));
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

        return fragmentView = contentView;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        actions.clear();
        JgSettingsStore account = JgSettingsStore.account(currentAccount);
        items.add(UItem.asHeader(getString(R.string.Jg_SectionDeletedMessages)));
        toggle(items, 200, R.string.Jg_DeletedMessagesV2, account, JgSettingsStore.Keys.DELETED_MESSAGES_V2, true, null);
        toggle(items, 201, R.string.Jg_DeletedMessagesInChat, account, JgSettingsStore.Keys.DELETED_MESSAGES_IN_CHAT, true, null);
        toggle(items, 202, R.string.JgDeletedKeepMedia, account, JgSettingsStore.Keys.DELETED_MEDIA, true, null);
        toggle(items, 203, R.string.JgDeletedDownloadMedia, account, JgSettingsStore.Keys.DELETED_AUTO_DOWNLOAD, true, null);
        items.add(UItem.asSettingsCell(ITEM_MESSAGES, R.drawable.msg_message, getString(R.string.Jg_DeletedMessages)));
        items.add(UItem.asShadow(getString(R.string.JgDeletedStorageAbout)));

        if (!org.telegram.messenger.JgGhostMode.isBotSession(currentAccount)) {
            items.add(UItem.asHeader(getString(R.string.Jg_SectionGhostMode)));
            int[] labels = {R.string.Jg_ReadGhost, R.string.Jg_HideOnline, R.string.Jg_HideTyping,
                    R.string.Jg_HideRecording, R.string.Jg_HideUploading, R.string.Jg_HideStickerActivity,
                    R.string.Jg_HideGameActivity, R.string.Jg_HideEmojiActivity, R.string.Jg_DelayedSend};
            for (int i = 0; i < labels.length; i++) {
                toggle(items, 220 + i, labels[i], account, org.telegram.messenger.JgGhostMode.SETTING_KEYS[i], false, null);
            }
            items.add(UItem.asShadow(getString(R.string.Jg_GhostAbout)));
        }
        items.add(UItem.asHeader(getString(R.string.JgFilterTitle)));
        items.add(UItem.asSwitch(250, getString(R.string.JgFilterEnabled)).setChecked(
                org.telegram.messenger.JgFiltering.policy(currentAccount).enabled));
        actions.put(250, () -> org.telegram.messenger.JgFiltering.enabled(currentAccount,
                !org.telegram.messenger.JgFiltering.policy(currentAccount).enabled));
        items.add(UItem.asSettingsCell(90, R.drawable.msg_block, getString(R.string.JgFilterTitle)));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.Jg_SectionMediaStories)));
        JgTransferControls.add(items, this);
        if (!org.telegram.messenger.JgGhostMode.isBotSession(currentAccount)) {
            toggle(items, 240, R.string.JgStoryHidden, account, org.telegram.messenger.JgStoryPrivacy.HIDDEN, false, null);
        }
        toggle(items, 241, R.string.JgStoryAuto, account, org.telegram.messenger.JgStoryArchive.AUTO, false, () -> {
            if (account.getBoolean(org.telegram.messenger.JgStoryArchive.AUTO, false)) org.telegram.messenger.JgStoryArchive.resume(currentAccount);
        });
        items.add(UItem.asSettingsCell(ITEM_MEDIA_STORIES, R.drawable.msg_media, getString(R.string.Jg_SectionMediaStories)));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.Jg_SectionProtectedContent)));
        for (int i = 0; i < JgProtectedSettingsFragment.LABELS.length; i++) {
            toggle(items, 300 + i, JgProtectedSettingsFragment.LABELS[i], account,
                    org.telegram.messenger.JgProtectedContent.KEYS[i], i != 0 && i != 5,
                    () -> org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(
                            org.telegram.messenger.NotificationCenter.jgProtectedChatChanged, currentAccount, 0L));
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.JgLocalPremium)));
        int[] localLabels = {R.string.JgLocalPremium, R.string.JgLocalTranslate, R.string.JgLocalAutoTranslate, R.string.JgLocalModelWifi};
        String[] localKeys = {org.telegram.messenger.JgLocalPremium.MASTER, org.telegram.messenger.JgLocalPremium.TRANSLATE,
                org.telegram.messenger.JgLocalPremium.AUTO, org.telegram.messenger.JgLocalPremium.WIFI_MODELS};
        for (int i = 0; i < localLabels.length; i++) {
            final int localId = i + 1;
            items.add(UItem.asSwitch(320 + i, getString(localLabels[i])).setChecked(i == 0
                    ? org.telegram.messenger.JgLocalPremium.enabled(currentAccount) : account.getBoolean(localKeys[i], i == 3)));
            actions.put(320 + i, () -> {
                JgLocalPremiumFragment.toggleSetting(currentAccount, localId);
                JgProfileBackdrop.refreshAnimationSettings(currentAccount);
                org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(
                        org.telegram.messenger.NotificationCenter.jgLocalPremiumChanged, currentAccount);
                listView.adapter.update(true);
            });
        }
        items.add(UItem.asSwitch(325, getString(R.string.JgBlockSponsored)).setChecked(getMessagesController().isSponsoredBlockedLocally()));
        actions.put(325, () -> {
            getMessagesController().setSponsoredBlockedLocally(!getMessagesController().isSponsoredBlockedLocally());
            org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(
                    org.telegram.messenger.NotificationCenter.jgLocalPremiumChanged, currentAccount);
            listView.adapter.update(true);
        });
        items.add(UItem.asSettingsCell(91, R.drawable.menu_premium_tools, getString(R.string.JgLocalPremium)));
        items.add(UItem.asSettingsCell(92, R.drawable.star_small_inner, getString(R.string.JgStarsBalance)));
        items.add(UItem.asSettingsCell(93, R.drawable.profile_balance_gram, getString(R.string.JgGramBalance)));
        if (org.telegram.ui.Dictation.DictationAsr.isLocalTranscriptionAvailable(currentAccount)) {
            items.add(UItem.asSettingsCell(260, R.drawable.msg_translate, getString(R.string.SpeechToTextTitle)));
            actions.put(260, () -> {
                BaseFragment speech = new org.telegram.ui.Dictation.SpeechSettingsActivity();
                speech.setCurrentAccount(currentAccount);
                presentFragment(speech);
            });
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.Jg_SectionAppearance)));
        items.add(UItem.asButton(273, getString(R.string.JgWinterTitle)));
        actions.put(273, () -> org.telegram.ui.jerkgram.winter.WinterSettingsFragment.open(this));
        items.add(JgAppearanceSettingsFragment.qualityRow(272));
        actions.put(272, () -> JgAppearanceSettingsFragment.showQuality(this, () -> listView.adapter.update(true)));
        items.add(UItem.asSwitch(270, getString(R.string.Jg_GlassInterface)).setChecked(JgAppearance.enabled()));
        actions.put(270, () -> { JgAppearance.setEnabled(!JgAppearance.enabled()); listView.adapter.update(true); });
        if (JgAppearance.enabled()) {
            int[] levels = {0, 25, 50, 70, 85, 90};
            String[] choices = new String[levels.length];
            int selected = 0;
            for (int i = 0; i < levels.length; i++) {
                choices[i] = org.telegram.messenger.LocaleController.formatString(R.string.Jg_GlassPercent, levels[i]);
                if (Math.abs(levels[i] - JgAppearance.transparency()) < Math.abs(levels[selected] - JgAppearance.transparency())) selected = i;
            }
            items.add(UItem.asSlideView(choices, selected, index -> JgAppearance.setTransparency(levels[index])));
        }
        toggle(items, 271, R.string.Jg_AnimatedBackground, account, JgSettingsStore.Keys.ANIMATED_BACKGROUND, true,
                () -> JgProfileBackdrop.refreshAnimationSettings(currentAccount));
        toggle(items, ITEM_PROFILE_INFO, R.string.Jg_ProfileInfo, account, JgSettingsStore.Keys.PROFILE_INFO, true, null);
        items.add(UItem.asShadow(null));
        JgAppearanceSettingsFragment.addTabSettings(items);
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.JgPreciseTime)));
        toggle(items, 280, R.string.JgMessageSeconds, account, JgSettingsStore.Keys.MESSAGE_SECONDS, false, this::refreshTimes);
        toggle(items, 281, R.string.JgLastSeenSeconds, account, JgSettingsStore.Keys.LAST_SEEN_SECONDS, false, this::refreshTimes);
        toggle(items, 282, R.string.JgExtendedTimestamps, account, JgSettingsStore.Keys.EXTENDED_TIMESTAMPS, false, this::refreshTimes);
        items.add(UItem.asShadow(null));
        toggle(items, 340, R.string.Jg_DebugVerboseLogging, JgSettingsStore.global(),
                JgSettingsStore.Keys.VERBOSE_LOGGING, false, null);
        items.add(UItem.asSettingsCell(ITEM_DEBUG_RESEARCH, R.drawable.menu_premium_tools, getString(R.string.Jg_SectionDebugResearch)));
        if (AnalyticsRuntime.available()) {
            items.add(UItem.asSwitch(94, getString(R.string.JgAnalyticsConsent)).setChecked(AnalyticsRuntime.isConsented()));
            items.add(UItem.asShadow(getString(R.string.JgAnalyticsDisclosure)));
        }
        items.add(UItem.asSettingsCell(ITEM_ABOUT, R.drawable.msg_info, getString(R.string.Jg_SectionAbout)));
    }

    private void refreshTimes() {
        org.telegram.messenger.NotificationCenter.getInstance(currentAccount).postNotificationName(
                org.telegram.messenger.NotificationCenter.jgTimestampSettingsChanged);
        org.telegram.messenger.NotificationCenter.getInstance(currentAccount).postNotificationName(
                org.telegram.messenger.NotificationCenter.updateInterfaces,
                org.telegram.messenger.MessagesController.UPDATE_MASK_STATUS);
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        if (JgAppearanceSettingsFragment.toggleTab(item.id)) {
            listView.adapter.update(true);
            return;
        }
        Runnable action = actions.get(item.id);
        if (action != null) { action.run(); return; }
        if (item.id == 94) {
            AnalyticsRuntime.setConsent(!AnalyticsRuntime.isConsented(), () -> {
                if (listView != null) listView.adapter.update(true);
            });
            return;
        }
        if (item.id == ITEM_PROFILE_INFO) {
            boolean enabled = !JgSettingsStore.account(currentAccount).getBoolean(JgSettingsStore.Keys.PROFILE_INFO, true);
            JgSettingsStore.account(currentAccount).setBoolean(JgSettingsStore.Keys.PROFILE_INFO, enabled);
            if (view instanceof TextCheckCell2) {
                ((TextCheckCell2) view).setChecked(enabled);
            }
            listView.adapter.update(true);
            return;
        }
        switch (item.id) {
            case 92:
            case 93: {
                JgBalanceEditorFragment editor = new JgBalanceEditorFragment(item.id == 93);
                editor.setCurrentAccount(currentAccount);
                presentFragment(editor);
                break;
            }
            case 91: {
                JgLocalPremiumFragment local = new JgLocalPremiumFragment();
                local.setCurrentAccount(currentAccount);
                presentFragment(local);
                break;
            }
            case 90: {
                JgFilteringFragment filtering=new JgFilteringFragment();filtering.setCurrentAccount(currentAccount);
                presentFragment(filtering);break;
            }
            case ITEM_GHOST_MODE:
                presentFragment(new JgGhostSettingsFragment());
                break;
            case ITEM_MESSAGES:
                JgDeletedMessagesSettingsFragment archive = new JgDeletedMessagesSettingsFragment();
                archive.setCurrentAccount(currentAccount);
                presentFragment(archive);
                break;
            case ITEM_PROTECTED_CONTENT:
                JgProtectedSettingsFragment protectedSettings = new JgProtectedSettingsFragment();
                protectedSettings.setCurrentAccount(currentAccount);
                presentFragment(protectedSettings);
                break;
            case ITEM_MEDIA_STORIES:
                JgStorySettingsFragment stories = new JgStorySettingsFragment();
                stories.setCurrentAccount(currentAccount);
                presentFragment(stories);
                break;
            case ITEM_APPEARANCE:
                presentFragment(new JgAppearanceSettingsFragment());
                break;
            case ITEM_DEBUG_RESEARCH:
                presentFragment(new JgDebugFragment());
                break;
            case ITEM_ABOUT:
                presentFragment(new JgAboutFragment());
                break;
        }
    }
}
