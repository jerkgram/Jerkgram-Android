package org.telegram.ui.jerkgram;

import static org.telegram.messenger.AndroidUtilities.formatFileSize;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.JgLog;
import org.telegram.messenger.JgReleaseInfo;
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

import java.io.File;
import java.util.ArrayList;

public class JgDebugFragment extends BaseFragment {

    private UniversalRecyclerView listView;

    private static final int ITEM_VERBOSE_LOGGING = 1;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.Jg_SectionDebugResearch));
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
        items.add(UItem.asHeader(getString(R.string.Jg_DebugVersionsHeader)));
        items.add(UItem.asSettingsCell(0, getString(R.string.Jg_AboutJerkgramVersion), JgReleaseInfo.jerkgramVersion()));
        items.add(UItem.asSettingsCell(0, getString(R.string.Jg_AboutBuild), String.valueOf(JgReleaseInfo.jerkgramBuild())));
        items.add(UItem.asSettingsCell(0, getString(R.string.Jg_AboutTelegramVersion), JgReleaseInfo.telegramVersion()));
        items.add(UItem.asSettingsCell(0, getString(R.string.Jg_DebugAndroidVersion), JgReleaseInfo.androidVersionName() + " (" + JgReleaseInfo.androidVersionCode() + ")"));

        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.Jg_DebugLoggingHeader)));
        items.add(UItem.asSwitch(ITEM_VERBOSE_LOGGING, getString(R.string.Jg_DebugVerboseLogging)).setChecked(JgLog.isVerboseEnabled()));
        items.add(UItem.asShadow(getString(R.string.Jg_DebugVerboseLoggingInfo)));

        items.add(UItem.asHeader(getString(R.string.Jg_DebugPrefsFilesHeader)));
        int filesCount = 0;
        JgSettingsStore global = JgSettingsStore.global();
        File file = global.getPersistFile();
        if (file.exists()) {
            items.add(UItem.asSettingsCell(0, getString(R.string.Jg_DebugGlobalPrefsFile), formatFileSize(file.length())));
            items.add(UItem.asShadow(file.getAbsolutePath()));
            filesCount++;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            JgSettingsStore store = JgSettingsStore.account(a);
            file = store.getPersistFile();
            if (file.exists()) {
                items.add(UItem.asSettingsCell(0, formatString(R.string.Jg_DebugAccountPrefsFile, a), formatFileSize(file.length())));
                items.add(UItem.asShadow(file.getAbsolutePath()));
                filesCount++;
            }
        }
        if (filesCount == 0) {
            items.add(UItem.asShadow(getString(R.string.Jg_DebugNoPrefsFiles)));
        }
    }

    private void onItemClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ITEM_VERBOSE_LOGGING) {
            boolean enabled = !JgSettingsStore.global().getBoolean(JgSettingsStore.Keys.VERBOSE_LOGGING, false);
            JgSettingsStore.global().setBoolean(JgSettingsStore.Keys.VERBOSE_LOGGING, enabled);
            if (view instanceof TextCheckCell2) {
                ((TextCheckCell2) view).setChecked(enabled);
            }
            JgLog.d("verbose logging " + (enabled ? "enabled" : "disabled"));
            listView.adapter.update(true);
        }
    }
}
