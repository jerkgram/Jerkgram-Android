package org.telegram.ui.jerkgram;

import static org.telegram.messenger.LocaleController.getString;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.*;
import org.telegram.ui.Components.*;
import java.util.ArrayList;

/** JG: explicit opt-in, account-scoped settings. No server subscription flags. */
public final class JgLocalPremiumFragment extends BaseFragment {
    private UniversalRecyclerView list;
    @Override public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(getString(R.string.JgLocalPremium));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        FrameLayout content = new FrameLayout(context);
        list = new UniversalRecyclerView(this, this::fill, this::click, null);
        content.addView(list, LayoutHelper.createFrame(-1, -1));
        JgGlass.install(this, content, list);
        return fragmentView = content;
    }
    @Override public void onResume() {
        super.onResume();
        if (list != null) list.adapter.update(false);
    }
    private void fill(ArrayList<UItem> items, UniversalAdapter adapter) {
        JgSettingsStore settings = JgSettingsStore.account(currentAccount);
        items.add(UItem.asSwitch(1, getString(R.string.JgLocalPremium)).setChecked(JgLocalPremium.enabled(currentAccount)));
        items.add(UItem.asShadow(getString(R.string.JgLocalPremiumAbout)));
        items.add(UItem.asSwitch(16, getString(R.string.JgBlockSponsored)).setChecked(
                getMessagesController().isSponsoredBlockedLocally()));

        JgTransferControls.add(items, this);
        // JG: speech models and availability are owned by Telegram's gated on-device path.
        if (org.telegram.ui.Dictation.DictationAsr.isLocalTranscriptionAvailable(currentAccount)) {
            items.add(UItem.asSettingsCell(13, R.drawable.msg_translate, getString(R.string.SpeechToTextTitle)));
            items.add(UItem.asShadow(getString(R.string.SpeechToTextOnDeviceInfo)));
        }
        items.add(UItem.asSwitch(2, getString(R.string.JgLocalTranslate)).setChecked(settings.getBoolean(JgLocalPremium.TRANSLATE, false)));
        items.add(UItem.asSwitch(3, getString(R.string.JgLocalAutoTranslate)).setChecked(settings.getBoolean(JgLocalPremium.AUTO, false)));
        items.add(UItem.asSwitch(4, getString(R.string.JgLocalModelWifi)).setChecked(settings.getBoolean(JgLocalPremium.WIFI_MODELS, true)));
        items.add(UItem.asSettingsCell(5, R.drawable.msg_translate, getString(R.string.JgLocalTarget) + ": "
                + settings.getString(JgLocalPremium.TARGET, TranslateController.currentLanguage())));
        items.add(UItem.asShadow(getString(R.string.JgLocalModelsAbout)));
        items.add(UItem.asSettingsCell(6, R.drawable.msg_delete, getString(R.string.JgLocalClearTranslations)));
        items.add(UItem.asShadow(getString(R.string.JgLocalUnavailable)));
    }
    private void changed() {
        JgProfileBackdrop.refreshAnimationSettings(currentAccount);
        list.adapter.update(true);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.jgLocalPremiumChanged, currentAccount);
    }
    // JG: one mutation path shared by the inline settings and specialized editor.
    static boolean toggleSetting(int currentAccount, int id) {
        JgSettingsStore settings = JgSettingsStore.account(currentAccount);
        String key = id == 1 ? JgLocalPremium.MASTER : id == 2 ? JgLocalPremium.TRANSLATE
                : id == 3 ? JgLocalPremium.AUTO : id == 4 ? JgLocalPremium.WIFI_MODELS
                : id == 8 ? JgLocalPremium.EFFECTS : id == 9 ? JgLocalPremium.APPEARANCE
                : id == 11 ? JgSettingsStore.Keys.ANIMATED_BACKGROUND : id == 12 ? JgLocalPremium.TRANSCRIBE : null;
        if (key != null) {
            boolean enabled = id == 1 ? JgLocalPremium.enabled(currentAccount) : settings.getBoolean(key, id == 4 || id == 11);
            if (id == 1 && !enabled) settings.setLong(JgLocalPremium.OWNER, UserConfig.getInstance(currentAccount).getClientUserId());
            settings.setBoolean(key, !enabled);
            // JG: selecting a useful capability also enables its owning local feature.
            if (!enabled && (id == 2 || id == 3 || id == 12)) {
                settings.setLong(JgLocalPremium.OWNER, UserConfig.getInstance(currentAccount).getClientUserId());
                settings.setBoolean(JgLocalPremium.MASTER, true);
            }
            if (id == 1 || id == 2) JgLocalTranslator.invalidate(currentAccount);
            if (id == 1 || id == 12) JgLocalSpeech.invalidate(currentAccount);
            return true;
        }
        return false;
    }

    private void click(UItem item, View view, int position, float x, float y) {
        JgSettingsStore settings = JgSettingsStore.account(currentAccount);
        if (item.id == 16) {
            getMessagesController().setSponsoredBlockedLocally(!getMessagesController().isSponsoredBlockedLocally());
            changed();
            return;
        }
        if (toggleSetting(currentAccount, item.id)) { changed(); return; }
        if (item.id == 15) {
            CharSequence[] names = new CharSequence[org.telegram.ui.LauncherIconController.LauncherIcon.values().length];
            for (int i = 0; i < names.length; i++) names[i] = getString(org.telegram.ui.LauncherIconController.LauncherIcon.values()[i].title);
            showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.AppIcon))
                    .setItems(names, (dialog, which) -> {
                        org.telegram.ui.LauncherIconController.LauncherIcon icon = org.telegram.ui.LauncherIconController.LauncherIcon.values()[which];
                        if (!icon.premium || JgLocalPremium.enabled(currentAccount) || UserConfig.hasPremiumOnAccounts()) {
                            org.telegram.ui.LauncherIconController.setIcon(icon);
                        } else BulletinFactory.of(this).createErrorBulletin(getString(R.string.JgLocalEnableFirst)).show();
                    }).create());
        } else if (item.id == 13) {
            if (org.telegram.ui.Dictation.DictationAsr.isLocalTranscriptionAvailable(currentAccount)) {
                presentFragment(new org.telegram.ui.Dictation.SpeechSettingsActivity());
            }
        } else if (item.id == 5) {
            ArrayList<String> languages = new ArrayList<>(com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages());
            java.util.Collections.sort(languages);
            CharSequence[] names = new CharSequence[languages.size()];
            for (int i = 0; i < languages.size(); i++) names[i] = new java.util.Locale(languages.get(i)).getDisplayName() + " (" + languages.get(i) + ")";
            showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.JgLocalTarget))
                    .setItems(names, (dialog, which) -> { settings.setString(JgLocalPremium.TARGET, languages.get(which)); changed(); }).create());
        } else if (item.id == 6) {
            showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.JgLocalClearTranslations))
                    .setMessage(getString(R.string.JgLocalClearTranslationsAbout)).setNegativeButton(getString(R.string.Cancel), null)
                    .setPositiveButton(getString(R.string.Delete), (dialog, which) -> JgLocalTranslator.clear(currentAccount, success -> {
                        if (!success && getParentActivity() != null) BulletinFactory.of(this).createErrorBulletin(getString(R.string.UnknownError)).show();
                        if (list != null) list.adapter.update(true);
                    })).create());

        } else if (item.id == 10) {
            showDialog(new AlertDialog.Builder(getParentActivity()).setTitle(getString(R.string.JgLocalTint))
                    .setItems(new CharSequence[]{getString(R.string.Default), getString(R.string.JgLocalBlue), getString(R.string.JgLocalViolet), getString(R.string.JgLocalAmber)},
                            (dialog, which) -> { settings.setInt(JgLocalPremium.TINT, which); changed(); }).create());
        }
    }
}
