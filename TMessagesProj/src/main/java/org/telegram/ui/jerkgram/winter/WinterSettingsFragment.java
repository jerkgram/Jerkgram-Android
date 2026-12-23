package org.telegram.ui.jerkgram.winter;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.ThemePreviewMessagesCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.jerkgram.JgGlass;
import org.telegram.ui.jerkgram.winter.WinterPolicy.Art;
import org.telegram.ui.jerkgram.winter.WinterPolicy.Others;

import java.util.ArrayList;
import java.util.List;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.jerkgram.winter.WinterSettings.*;

// JG: Native Telegram controls, wallpaper sample and account-aware avatar preview.
public final class WinterSettingsFragment extends BaseFragment {
    private static final int EFFECT = 1, MASTER = 2, OWN = 3, DEFAULT = 4, ADD = 5, REGION = 20, RULE = 100;
    private static final int[] REGIONS = { R.string.JgWinterList, R.string.JgWinterMessages, R.string.JgWinterSelf,
            R.string.JgWinterUsers, R.string.JgWinterGroups, R.string.JgWinterSettings, R.string.JgWinterScreens };
    private static final int[] ARTS = { R.string.JgWinterNone, R.string.JgWinterChime, R.string.JgWinterFrost,
            R.string.JgWinterPole, R.string.JgWinterCross, R.string.JgWinterWired, R.string.JgWinterKasumi,
            R.string.JgWinterArgent, R.string.JgWinterPair };
    private final WinterDecoration.Visit visit = new WinterDecoration.Visit();
    private final ArrayList<Long> rules = new ArrayList<>();
    private UniversalRecyclerView list;
    private Sample sample;
    private FrameLayout portrait;
    private BackupImageView avatar;
    private WinterDecoration decoration;
    private long owner;
    private boolean active;
    private int lookup;

    public static void open(BaseFragment parent) {
        WinterSettingsFragment screen = new WinterSettingsFragment();
        screen.setCurrentAccount(parent.getCurrentAccount());
        parent.presentFragment(screen);
    }

    @Override public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(getString(R.string.JgWinterTitle));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        owner = getUserConfig().getClientUserId();
        sample = new Sample(context, this);
        portrait = new FrameLayout(context);
        avatar = new BackupImageView(context);
        avatar.getImageReceiver().setCurrentAccount(currentAccount);
        avatar.setRoundRadius(dp(48));
        portrait.addView(avatar, LayoutHelper.createFrame(96, 96, Gravity.CENTER));
        decoration = new WinterDecoration(context, avatar, visit, () -> 0f, () -> false);
        portrait.addView(decoration, LayoutHelper.createFrame(-1, -1));
        FrameLayout root = new FrameLayout(context);
        list = new UniversalRecyclerView(this, this::fill, this::click, null);
        root.addView(list, LayoutHelper.createFrame(-1, -1));
        JgGlass.install(this, root, list);
        return fragmentView = root;
    }

    void previewActive(boolean visible) {
        active = visible;
        lookup++;
        sample.setActive(visible);
        if (visible) {
            owner = getUserConfig().getClientUserId();
            TLRPC.User user = getUserConfig().getCurrentUser();
            if (user != null) {
                AvatarDrawable fallback = new AvatarDrawable(getResourceProvider());
                fallback.setInfo(currentAccount, user);
                avatar.setForUserOrChat(user, fallback);
            } else {
                avatar.setImageDrawable(null);
            }
            updateRules();
            list.adapter.update(false);
        }
        decoration.bind(owner, getUserConfig().getCurrentUser(), visible);
    }

    private void updateRules() {
        rules.clear();
        rules.addAll(exceptions(owner));
        ArrayList<Long> missing = new ArrayList<>();
        for (Long id : rules) if (getMessagesController().getUser(id) == null) missing.add(id);
        if (missing.isEmpty()) return;
        int token = ++lookup;
        MessagesStorage storage = getMessagesStorage();
        storage.getStorageQueue().postRunnable(() -> {
            ArrayList<TLRPC.User> users = storage.getUsers(missing);
            AndroidUtilities.runOnUIThread(() -> {
                if (token != lookup || !current() || users.isEmpty()) return;
                getMessagesController().putUsers(users, true);
                list.adapter.update(false);
            });
        });
    }

    private boolean current() {
        return owner > 0 && owner == getUserConfig().getClientUserId() && getFragmentView() != null;
    }

    private void refreshArt() {
        if (!current()) return;
        decoration.bind(owner, getUserConfig().getCurrentUser(), active);
        list.adapter.update(true);
    }

    private String[] modes() {
        return new String[]{ getString(R.string.JgWinterOff), getString(R.string.JgWinterSnow),
                getString(R.string.JgWinterFlight), getString(R.string.JgWinterBoth) };
    }

    private String[] defaults() {
        return new String[]{ getString(R.string.JgWinterNone), getString(R.string.JgWinterMine),
                getString(R.string.JgWinterRandom), getString(R.string.JgWinterChime),
                getString(R.string.JgWinterFrost), getString(R.string.JgWinterPole) };
    }

    private String title(Art art) {
        return getString(art == null ? R.string.JgWinterAuto : ARTS[art.ordinal()]);
    }

    private void level(ArrayList<UItem> items, String key, int label, int id) {
        items.add(UItem.asHeader(getString(label)));
        String[] choices = {getString(R.string.JgWinterLow), getString(R.string.JgWinterMedium), getString(R.string.JgWinterHigh)};
        items.add(UItem.asSlideView(choices, value(key), index -> {
            if (index != value(key)) {
                set(key, index);
                sample.particles.setActive(active);
            }
        }).setId(id));
    }

    private void fill(ArrayList<UItem> items, UniversalAdapter adapter) {
        int mode = value(MODE);
        items.add(UItem.asCustomShadow(sample, LayoutHelper.WRAP_CONTENT));
        items.add(UItem.asHeader(getString(R.string.JgWinterEffects)));
        items.add(UItem.asButton(EFFECT, getString(R.string.JgWinterMode), modes()[mode]));
        if ((mode & 1) != 0) level(items, SNOW, R.string.JgWinterSnowLevel, 6);
        if ((mode & 2) != 0) level(items, FLIGHT, R.string.JgWinterFlightLevel, 7);
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(getString(R.string.JgWinterAreas)));
        int areas = value(AREAS);
        for (int i = 0; i < REGIONS.length; i++) {
            items.add(UItem.asSwitch(REGION + i, getString(REGIONS[i])).setChecked((areas & (1 << i)) != 0));
        }
        items.add(UItem.asShadow(getString(R.string.JgWinterSample)));
        items.add(UItem.asHeader(getString(R.string.JgWinterArt)));
        items.add(UItem.asSwitch(MASTER, getString(R.string.JgWinterEnabled)).setChecked(enabled()));
        if (enabled()) {
            items.add(UItem.asCustom(portrait, 164));
            items.add(UItem.asButton(OWN, getString(R.string.JgWinterSelf), title(choice(owner, owner))));
            items.add(UItem.asButton(DEFAULT, getString(R.string.JgWinterOthers), defaults()[others().ordinal()]));
            items.add(UItem.asShadow(getString(R.string.JgWinterGesture)));
            items.add(UItem.asHeader(getString(R.string.JgWinterExceptions)));
            items.add(UItem.asButton(ADD, R.drawable.msg_add, getString(R.string.JgWinterAdd)));
            for (int i = 0; i < rules.size(); i++) {
                long id = rules.get(i);
                TLRPC.User user = getMessagesController().getUser(id);
                String name = unavailable(user) ? getString(R.string.JgWinterUnavailable) + " · " + id : UserObject.getUserName(user);
                items.add(UItem.asButton(RULE + i, name, title(choice(owner, id))));
            }
            items.add(UItem.asShadow(getString(R.string.JgWinterRules)));
        }
        items.add(UItem.asShadow(getString(R.string.JgWinterLocal)));
    }

    private static boolean unavailable(TLRPC.User user) {
        return user == null || UserObject.isDeleted(user) || UserObject.isBot(user);
    }

    private void select(BaseFragment host, String label, String[] choices, int selected, Utilities.Callback<Integer> callback) {
        if (host.getParentActivity() == null) return;
        if (selected >= 0) choices[selected] = "✓  " + choices[selected];
        long accountId = owner;
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(label).setItems(choices, (dialog, index) -> {
                    if (accountId == owner && current()) callback.run(index);
                }).create());
    }

    private void chooseArt(BaseFragment host, long target, String label) {
        List<Art> allowed = WinterPolicy.catalog(owner);
        boolean self = owner == target;
        boolean reset = self || rules.contains(target);
        String[] choices = new String[allowed.size() + (reset ? 1 : 0)];
        for (int i = 0; i < allowed.size(); i++) choices[i] = title(allowed.get(i));
        if (reset) choices[allowed.size()] = getString(self ? R.string.JgWinterAuto : R.string.JgWinterReset);
        int selected = allowed.indexOf(choice(owner, target));
        select(host, label, choices, self && selected < 0 ? allowed.size() : selected, index -> {
            choose(owner, target, index == allowed.size() ? null : allowed.get(index));
            if (host != this) {
                host.finishFragment();
            } else {
                if (!self) updateRules();
                refreshArt();
            }
        });
    }

    private void pickUser() {
        Bundle args = new Bundle();
        args.putBoolean("onlyUsers", true);
        args.putBoolean("returnAsResult", true);
        args.putBoolean("allowBots", false);
        args.putBoolean("allowSelf", false);
        args.putBoolean("needPhonebook", false);
        args.putBoolean("needFinishFragment", false);
        ContactsActivity picker = new ContactsActivity(args);
        picker.setCurrentAccount(currentAccount);
        long accountId = owner;
        picker.setDelegate((user, param, page) -> {
            if (unavailable(user) || user.id <= 0 || user.id == owner || owner != accountId || !current()) return;
            chooseArt(page, user.id, UserObject.getUserName(user));
        });
        presentFragment(picker);
    }

    private void click(UItem item, View view, int position, float x, float y) {
        if (!current()) return;
        int id = item.id;
        if (id == EFFECT) {
            select(this, getString(R.string.JgWinterEffects), modes(), value(MODE), mode -> {
                set(MODE, mode);
                sample.particles.setActive(active);
                list.adapter.update(true);
            });
        } else if (id >= REGION && id < REGION + REGIONS.length) {
            set(AREAS, value(AREAS) ^ (1 << (id - REGION)));
            list.adapter.update(true);
        } else if (id == MASTER) {
            prefs().edit().putBoolean(ENABLED, !enabled()).apply();
            refreshArt();
        } else if (id == OWN) {
            chooseArt(this, owner, getString(R.string.JgWinterSelf));
        } else if (id == DEFAULT) {
            select(this, getString(R.string.JgWinterOthers), defaults(), others().ordinal(), index -> {
                prefs().edit().putString(OTHERS, Others.values()[index].name()).apply();
                list.adapter.update(true);
            });
        } else if (id == ADD) {
            pickUser();
        } else if (id >= RULE && id - RULE < rules.size()) {
            long target = rules.get(id - RULE);
            TLRPC.User user = getMessagesController().getUser(target);
            if (!unavailable(user)) {
                chooseArt(this, target, UserObject.getUserName(user));
            } else if (getParentActivity() != null) {
                long accountId = owner;
                showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                        .setTitle(getString(R.string.JgWinterUnavailable))
                        .setMessage(getString(R.string.JgWinterConfirm))
                        .setNegativeButton(getString(R.string.Cancel), null)
                        .setPositiveButton(getString(R.string.JgWinterReset), (dialog, which) -> {
                            if (!current() || owner != accountId) return;
                            choose(owner, target, null);
                            updateRules();
                            refreshArt();
                        }).create());
            }
        }
    }

    private static final class Sample extends ThemePreviewMessagesCell implements NotificationCenter.NotificationCenterDelegate {
        final WinterParticles particles = new WinterParticles(this);

        void setActive(boolean active) {
            if (active) {
                NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.didSetNewWallpapper);
            } else {
                NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.didSetNewWallpapper);
            }
            particles.setActive(active);
        }

        Sample(Context context, BaseFragment parent) {
            super(context, parent.getParentLayout(), 0, 0, parent.getResourceProvider());
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            particles.draw(canvas);
        }
        @Override public void didReceivedNotification(int id, int account, Object... args) {
            invalidate();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            particles.motion.visibilityChanged();
        }
        @Override protected void onDetachedFromWindow() {
            particles.motion.detach();
            super.onDetachedFromWindow();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (particles != null) particles.motion.visibilityChanged();
        }
        @Override protected void onVisibilityChanged(View changed, int visibility) {
            super.onVisibilityChanged(changed, visibility);
            if (particles != null) particles.motion.visibilityChanged();
        }
    }
}
