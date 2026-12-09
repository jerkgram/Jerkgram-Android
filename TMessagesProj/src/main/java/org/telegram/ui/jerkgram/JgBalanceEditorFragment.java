package org.telegram.ui.jerkgram;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import org.telegram.messenger.*;
import org.telegram.ui.ActionBar.*;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.*;
import org.telegram.ui.Stars.StarsController;
import org.telegram.ui.Stars.StarsIntroActivity;
import java.util.ArrayList;

// JG: two separate editor routes, sharing the Build183 editing semantics.
public final class JgBalanceEditorFragment extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private final boolean gram;
    private long owner;
    private boolean enabled;
    private String lastValid;
    private int generation;
    private Runnable pending;
    private EditTextBoldCursor input;
    private AnimatedTextView preview;
    private UniversalRecyclerView list;
    private final View[] quickButtons = new View[3];
    public JgBalanceEditorFragment(boolean gram) { this.gram = gram; }
    private String title() { return LocaleController.getString(gram ? R.string.JgGramBalance : R.string.JgStarsBalance); }
    @Override public boolean onFragmentCreate() {
        owner = getUserConfig().getClientUserId();
        enabled = JgLocalBalance.enabled(currentAccount, gram);
        lastValid = JgLocalBalance.saved(currentAccount, gram);
        getNotificationCenter().addObserver(this, NotificationCenter.starBalanceUpdated);
        (gram ? StarsController.getTonInstance(currentAccount) : StarsController.getInstance(currentAccount)).getBalance(); // JG: native initial load
        return super.onFragmentCreate();
    }
    @Override public View createView(Context context) {
        actionBar.setTitle(title());
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) { flush(); finishFragment(); } }
        });
        preview = new AnimatedTextView(context);
        preview.setTextSize(AndroidUtilities.dp(30));
        preview.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        preview.setGravity(Gravity.CENTER);
        preview.setPadding(0, AndroidUtilities.dp(24), 0, AndroidUtilities.dp(24));
        preview.setMinimumHeight(AndroidUtilities.dp(100));
        input = new EditTextBoldCursor(context);
        input.setSingleLine(true);
        input.setTextSize(20);
        input.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        input.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        input.setHint("0");
        input.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        input.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(16), AndroidUtilities.dp(24), AndroidUtilities.dp(16));
        input.setBackgroundColor(JgAppearance.enabled() ? android.graphics.Color.TRANSPARENT : Theme.getColor(Theme.key_windowBackgroundWhite));
        input.setSelectAllOnFocus(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        input.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789., \u00a0\u202f"));
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        input.setFilters(new InputFilter[]{(source, start, end, dest, dstart, dend) -> {
            String next = dest.subSequence(0, dstart).toString() + source.subSequence(start, end) + dest.subSequence(dend, dest.length());
            String normalized = JgBalanceAmount.normalize(next);
            return normalized.length() <= 20 && normalized.matches("[0-9]*([.][0-9]*)?") ? null : dest.subSequence(dstart, dend);
        }});
        input.setText(lastValid);
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String valid = JgBalanceAmount.parse(s.toString(), gram);
                input.setError(valid == null && s.length() > 0 ? LocaleController.getString(R.string.JgBalanceInvalid) : null);
                if (valid != null) lastValid = valid;
                updatePreview();
                if (pending != null) AndroidUtilities.cancelRunOnUIThread(pending);
                final int token = ++generation;
                pending = () -> { if (generation == token) flush(); };
                AndroidUtilities.runOnUIThread(pending, 250);
            }
            public void afterTextChanged(Editable s) {}
        });
        input.setOnEditorActionListener((v, action, event) -> { flush(); AndroidUtilities.hideKeyboard(input); return true; });
        int index = 0;
        for (int increment : new int[]{100, 1000, 10000}) {
            TextSettingsCell button = new TextSettingsCell(context);
            button.setText("+ " + LocaleController.formatNumber(increment, ' ') + (gram ? " GRAM" : " Stars"), increment != 10000);
            button.getTextView().setGravity(Gravity.CENTER);
            button.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
            button.setBackground(Theme.getSelectorDrawable(!JgAppearance.enabled()));
            button.setOnClickListener(v -> {
                input.setText(JgBalanceAmount.add(lastValid, increment, gram));
                input.setSelection(input.length());
            });
            quickButtons[index++] = button;
        }
        FrameLayout frame = new FrameLayout(context);
        frame.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        list = new UniversalRecyclerView(this, this::fill, this::click, null);
        frame.addView(list, LayoutHelper.createFrame(-1, -1));
        JgGlass.install(this, frame, list);
        updatePreview();
        return fragmentView = frame;
    }
    private void fill(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asCustom(preview, 100)); // JG: AnimatedTextView does not measure its minimum height.
        items.add(UItem.asShadow(null));
        items.add(UItem.asSwitch(1, LocaleController.getString(gram ? R.string.JgGramLocal : R.string.JgStarsLocal)).setChecked(enabled));
        items.add(UItem.asCustom(input));
        items.add(UItem.asShadow(null));
        for (View button : quickButtons) items.add(UItem.asCustom(button));
        items.add(UItem.asShadow(LocaleController.getString(R.string.JgBalanceAbout)));
    }
    private void click(UItem item, View view, int position, float x, float y) {
        if (item.id == 1) {
            enabled = !enabled;
            // JG: RecyclerView must rebind the new state after scrolling/recreation.
            item.setChecked(enabled);
            flush();
            if (view instanceof TextCheckCell2) ((TextCheckCell2) view).setChecked(enabled);
            updatePreview();
        }
    }
    private void updatePreview() {
        if (preview == null) return;
        StarsController controller = gram ? StarsController.getTonInstance(currentAccount) : StarsController.getInstance(currentAccount);
        CharSequence value;
        if (enabled) value = lastValid;
        else if (!controller.balanceAvailable()) value = "…";
        else value = StarsIntroActivity.formatStarsAmount(controller.getBalance(), .66f, ' ');
        preview.setTextSize(AndroidUtilities.dp(value.length() > 14 ? 18 : 30));
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder("  ");
        ColoredImageSpan icon = new ColoredImageSpan(gram ? R.drawable.profile_balance_gram : R.drawable.star_small_inner);
        icon.setSize(AndroidUtilities.dp(30));
        icon.setColorKey(gram ? Theme.key_telegram_color_text : Theme.key_starsGradient1);
        text.setSpan(icon, 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.append(value).append(gram ? " GRAM" : " Stars");
        preview.setText(text);
    }
    private void flush() {
        generation++;
        if (pending != null) { AndroidUtilities.cancelRunOnUIThread(pending); pending = null; }
        JgLocalBalance.commit(currentAccount, owner, gram, enabled, lastValid);
    }
    @Override public void onPause() { flush(); super.onPause(); }
    @Override public void onFragmentDestroy() {
        flush();
        getNotificationCenter().removeObserver(this, NotificationCenter.starBalanceUpdated);
        super.onFragmentDestroy();
    }
    @Override public void didReceivedNotification(int id, int account, Object... args) { updatePreview(); }
}
