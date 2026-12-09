package org.telegram.messenger.export;

import android.app.Activity;
import android.view.View;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Cells.RadioCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.AlertsCreator;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.text.InputType;
import android.widget.*;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import java.util.Calendar;

// JG: user initiated, SAF-only export. No new storage permission or automatic upload.
public final class ChatExportUi {
    public static final int PICK_FOLDER = 9147;
    private static final String PREFS = "jg_chat_export_picker";
    private static String text(int id) { return LocaleController.getString(id); }

    public static void show(BaseFragment fragment, long dialog, long migrated, String title, boolean secret) {
        Activity c = fragment.getParentActivity();
        if (c == null) return;
        // JG: cancellation remains accessible even if system notifications were denied.
        if (ChatExportService.isRunning()) {
            fragment.showDialog(new AlertDialog.Builder(c, fragment.getResourceProvider())
                    .setTitle(text(R.string.JgExportChat)).setMessage(text(R.string.JgExportBusy))
                    .setPositiveButton(text(R.string.JgExportCancel), (d, which) ->
                            c.startService(new Intent(c, ChatExportService.class).setAction("cancel")))
                    .setNegativeButton(text(R.string.Close), null).create());
            return;
        }
        ChatExportOptions o = new ChatExportOptions();
        o.account = fragment.getCurrentAccount(); o.userId = UserConfig.getInstance(o.account).getClientUserId();
        o.dialogId = dialog; o.migratedDialogId = migrated; o.title = title; o.secret = secret;
        LinearLayout form = new LinearLayout(c); form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(AndroidUtilities.dp(20), 0, AndroidUtilities.dp(20), 0);
        ScrollView scroll = new ScrollView(c); scroll.addView(form);
        TextView explanation = new TextView(c);
        explanation.setText(text(secret ? R.string.JgExportSecret : R.string.JgExportDescription));
        explanation.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, fragment.getResourceProvider()));
        form.addView(explanation);
        // JG: client-native controls use the same theme and glass host as the rest of the app.
        int[] selectedFormat = {0};
        RadioCell[] formats = new RadioCell[3];
        String[] formatNames = {"JSON + HTML", "JSON", "HTML"};
        for (int i = 0; i < formats.length; i++) {
            final int index = i;
            RadioCell cell = new RadioCell(c, true, 0, fragment.getResourceProvider());
            cell.setText(formatNames[i], i == 0, false);
            cell.setOnClickListener(v -> {
                selectedFormat[0] = index;
                for (int j = 0; j < formats.length; j++) formats[j].setChecked(j == index, true);
            });
            formats[i] = cell;
            form.addView(cell);
        }
        TextCheckCell all = toggle(fragment, R.string.JgExportAll);
        form.addView(all);
        Calendar first = Calendar.getInstance(); first.set(2013, Calendar.AUGUST, 1, 0, 0, 0); first.set(Calendar.MILLISECOND, 0);
        Calendar last = Calendar.getInstance();
        TextSettingsCell from = dateCell(fragment, R.string.JgExportFrom, first);
        TextSettingsCell to = dateCell(fragment, R.string.JgExportTo, last);
        form.addView(from); form.addView(to);
        from.setVisibility(View.GONE); to.setVisibility(View.GONE);
        all.setOnClickListener(v -> {
            all.setChecked(!all.isChecked());
            from.setVisibility(all.isChecked() ? View.GONE : View.VISIBLE);
            to.setVisibility(all.isChecked() ? View.GONE : View.VISIBLE);
        });
        int[] mediaNames = {R.string.JgExportPhotos, R.string.JgExportVideos, R.string.JgExportVoice,
                R.string.JgExportRounds, R.string.JgExportFiles, R.string.JgExportStickers};
        TextCheckCell[] media = new TextCheckCell[6];
        for (int i = 0; i < media.length; i++) {
            media[i] = toggle(fragment, mediaNames[i]); form.addView(media[i]);
        }
        TextView label = new TextView(c); label.setText(text(R.string.JgExportLimit));
        label.setTextSize(14);
        label.setTextColor(Theme.getColor(Theme.key_dialogTextGray, fragment.getResourceProvider()));
        label.setPadding(0, AndroidUtilities.dp(16), 0, AndroidUtilities.dp(8));
        form.addView(label);
        EditTextBoldCursor limit = new EditTextBoldCursor(c);
        limit.setTextSize(18);
        limit.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, fragment.getResourceProvider()));
        int accent = Theme.getColor(Theme.key_dialogTextLink, fragment.getResourceProvider());
        limit.setCursorColor(accent);
        limit.setLineColors(Theme.getColor(Theme.key_divider, fragment.getResourceProvider()), accent, accent);
        limit.setSingleLine(true); limit.setInputType(InputType.TYPE_CLASS_NUMBER); limit.setText("100");
        limit.setContentDescription(text(R.string.JgExportLimit));
        form.addView(limit, new LinearLayout.LayoutParams(-1, AndroidUtilities.dp(52)));
        AlertDialog dialogUi = new AlertDialog.Builder(c, fragment.getResourceProvider()).setTitle(text(R.string.JgExportChat))
                .setView(scroll)
                .setNegativeButton(text(R.string.Cancel), (d, which) -> d.dismiss())
                // JG: bind the callback before showing. A detached fragment may never create the button view.
                .setPositiveButton(text(R.string.JgExportChooseFolder), (d, which) -> {
                    long mb;
                    try {
                        mb = Long.parseLong(limit.getText().toString().trim());
                    } catch (NumberFormatException e) {
                        Toast.makeText(c, text(R.string.JgExportInvalid), Toast.LENGTH_LONG).show();
                        return;
                    }
                    Calendar start = (Calendar) first.clone();
                    Calendar end = (Calendar) last.clone();
                    midnight(start);
                    midnight(end);
                    end.add(Calendar.DAY_OF_MONTH, 1);
                    o.from = all.isChecked() ? 0 : start.getTimeInMillis() / 1000;
                    o.until = all.isChecked() ? System.currentTimeMillis() / 1000 + 1 : end.getTimeInMillis() / 1000;
                    if (mb < 0 || mb > 4096 || o.from >= o.until) {
                        Toast.makeText(c, text(R.string.JgExportInvalid), Toast.LENGTH_LONG).show();
                        return;
                    }
                    o.maxBytes = mb * 1024 * 1024;
                    o.mediaMask = 0;
                    for (int i = 0; i < media.length; i++) {
                        if (media[i].isChecked()) o.mediaMask |= 1 << i;
                    }
                    o.json = selectedFormat[0] != 2;
                    o.html = selectedFormat[0] != 1;
                    if (openFolderPicker(c, o)) d.dismiss();
                }).create();
        dialogUi.setDismissDialogByButtons(false);
        fragment.showDialog(dialogUi);
    }

    private static boolean openFolderPicker(Activity activity, ChatExportOptions options) {
        android.content.SharedPreferences prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            // JG: LaunchActivity receives the result even if the original chat is gone.
            prefs.edit().putString("pending", options.toJson().toString()).apply();
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
            activity.startActivityForResult(intent, PICK_FOLDER);
            return true;
        } catch (Exception e) {
            prefs.edit().remove("pending").apply();
            Toast.makeText(activity, text(R.string.JgExportFolderUnavailable), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private static void midnight(Calendar c) { c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0); }
    // JG: switches and compact date rows replace platform widgets with uncontrolled backgrounds.
    private static TextCheckCell toggle(BaseFragment fragment, int title) {
        TextCheckCell cell = new TextCheckCell(fragment.getParentActivity(), 0, true, fragment.getResourceProvider());
        cell.setTextAndCheck(text(title), true, true);
        cell.setOnClickListener(v -> cell.setChecked(!cell.isChecked()));
        return cell;
    }

    private static TextSettingsCell dateCell(BaseFragment fragment, int label, Calendar value) {
        Context c = fragment.getParentActivity();
        TextSettingsCell cell = new TextSettingsCell(c, 0, fragment.getResourceProvider());
        Runnable update = () -> cell.setTextAndValue(text(label),
                android.text.format.DateFormat.getDateFormat(c).format(value.getTime()), true);
        update.run();
        cell.setOnClickListener(v -> fragment.showDialog(AlertsCreator.createDatePickerDialog(c,
                2013 - Calendar.getInstance().get(Calendar.YEAR), 0, 0,
                value.get(Calendar.DAY_OF_MONTH), value.get(Calendar.MONTH), value.get(Calendar.YEAR),
                text(label), false, (y, m, d) -> { value.set(y, m, d); update.run(); }).create()));
        return cell;
    }

    public static void onFolderResult(Context c, int resultCode, Intent data) {
        android.content.SharedPreferences prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String pending = prefs.getString("pending", null); prefs.edit().remove("pending").apply();
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null || pending == null) return;
        try {
            ChatExportOptions o = ChatExportOptions.parse(pending);
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            if ((flags & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) throw new SecurityException();
            // JG: some providers grant access to the selected tree only for the current task.
            if ((data.getFlags() & Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) != 0) {
                c.getContentResolver().takePersistableUriPermission(data.getData(), flags);
            }
            o.tree = data.getData().toString();
            Intent service = new Intent(c, ChatExportService.class).putExtra("options", o.toJson().toString());
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(service); else c.startService(service);
        } catch (Exception e) { Toast.makeText(c, text(R.string.JgExportStartFailed), Toast.LENGTH_LONG).show(); }
    }
    private ChatExportUi() {}
}
