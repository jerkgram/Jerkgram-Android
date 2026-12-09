package org.telegram.ui.jerkgram;

import android.widget.LinearLayout;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Components.*;
import java.util.ArrayList;
import static org.telegram.messenger.LocaleController.getString;

// JG: shared inline controls inherit the enclosing settings card's glass surface.
public final class JgTransferControls {
    public static void add(ArrayList<UItem> items, BaseFragment fragment) {
        int account = fragment.getCurrentAccount();
        JgSettingsStore settings = JgSettingsStore.account(account);
        items.add(UItem.asHeader(getString(R.string.JgLocalDownloads)));
        LinearLayout controls = new LinearLayout(fragment.getParentActivity());
        controls.setOrientation(LinearLayout.VERTICAL);
        SlideChooseView slider = new SlideChooseView(fragment.getParentActivity(), fragment.getResourceProvider());
        int mode = settings.getInt(JgLocalPremium.DOWNLOAD, 1);
        slider.setOptions(mode == 3 ? 2 : mode == 0 ? 0 : 1,
                getString(R.string.JgTransferOff), getString(R.string.JgTransferFast), getString(R.string.JgTransferUltra));
        slider.setCallback(index -> {
            // JG: retain the old automatic preference when changing the speed for the first time.
            if (settings.getInt(JgLocalPremium.DOWNLOAD, 1) == 2) {
                settings.setBoolean(JgLocalPremium.DOWNLOAD_WIFI, settings.getBoolean(JgLocalPremium.DOWNLOAD_WIFI, true));
            }
            settings.setInt(JgLocalPremium.DOWNLOAD, index == 2 ? 3 : index);
        });
        controls.addView(slider, new LinearLayout.LayoutParams(-1, AndroidUtilities.dp(74)));
        addSwitch(controls, fragment, R.string.JgTransferWifi, JgLocalPremium.DOWNLOAD_WIFI,
                settings.getBoolean(JgLocalPremium.DOWNLOAD_WIFI, mode == 2));
        addSwitch(controls, fragment, R.string.JgTransferUpload, JgLocalPremium.UPLOAD,
                settings.getBoolean(JgLocalPremium.UPLOAD, false));
        items.add(UItem.asCustom(controls));
        items.add(UItem.asShadow(getString(R.string.JgTransferAbout)));
    }
    private static void addSwitch(LinearLayout parent, BaseFragment fragment, int title, String key, boolean value) {
        TextCheckCell cell = new TextCheckCell(parent.getContext(), fragment.getResourceProvider());
        cell.setTextAndCheck(getString(title), value, true);
        cell.setOnClickListener(v -> {
            cell.setChecked(!cell.isChecked());
            JgSettingsStore.account(fragment.getCurrentAccount()).setBoolean(key, cell.isChecked());
        });
        parent.addView(cell);
    }
    private JgTransferControls() {}
}
