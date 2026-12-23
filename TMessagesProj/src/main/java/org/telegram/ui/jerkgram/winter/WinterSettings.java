package org.telegram.ui.jerkgram.winter;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;

import java.util.ArrayList;
import java.util.Collections;

import org.telegram.ui.jerkgram.winter.WinterPolicy.Art;
import org.telegram.ui.jerkgram.winter.WinterPolicy.Others;

// JG: Device effects and per-owner rules are deliberately separate.
final class WinterSettings {
    static final int DIALOGS = 1, MESSAGES = 2, SELF = 4, USERS = 8, COMMUNITIES = 16,
            SETTINGS = 32, OTHER = 64;
    static final String MODE = "mode", SNOW = "snow", FLIGHT = "flight", AREAS = "areas",
            ENABLED = "decorations", OTHERS = "others";

    static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("jg_winter", Context.MODE_PRIVATE);
    }

    static int value(String key) {
        int fallback = MODE.equals(key) ? 0 : AREAS.equals(key) ? MESSAGES : 1;
        try {
            int v = prefs().getInt(key, fallback);
            int max = MODE.equals(key) ? 3 : AREAS.equals(key) ? 127 : 2;
            return v >= 0 && v <= max ? v : fallback;
        } catch (ClassCastException invalid) {
            return fallback;
        }
    }

    static void set(String key, int value) {
        prefs().edit().putInt(key, value).apply();
    }

    static boolean enabled() {
        try {
            return prefs().getBoolean(ENABLED, true);
        } catch (ClassCastException invalid) {
            return true;
        }
    }

    static Others others() {
        try {
            return Others.valueOf(prefs().getString(OTHERS, Others.MINE.name()));
        } catch (IllegalArgumentException | ClassCastException invalid) {
            return Others.MINE;
        }
    }

    private static String key(long owner, long target) {
        return owner == target ? "mine." + owner : "exception." + owner + "." + target;
    }

    static Art choice(long owner, long target) {
        try {
            String name = prefs().getString(key(owner, target), null);
            if (name == null) return null;
            Art art = Art.valueOf(name);
            return WinterPolicy.catalog(owner).contains(art) ? art : null;
        } catch (IllegalArgumentException | ClassCastException invalid) {
            return null;
        }
    }

    static void choose(long owner, long target, Art art) {
        if (owner <= 0 || target <= 0 || (art != null && !WinterPolicy.catalog(owner).contains(art))) return;
        prefs().edit().putString(key(owner, target), art == null ? null : art.name()).apply();
    }

    static ArrayList<Long> exceptions(long owner) {
        ArrayList<Long> ids = new ArrayList<>();
        String prefix = "exception." + owner + ".";
        for (String name : prefs().getAll().keySet()) {
            if (!name.startsWith(prefix)) continue;
            try {
                long id = Long.parseLong(name.substring(prefix.length()));
                if (id > 0 && id != owner && key(owner, id).equals(name)) ids.add(id);
            } catch (NumberFormatException invalid) {
                continue;
            }
        }
        Collections.sort(ids);
        return ids;
    }

    static Art resolve(long owner, long target, boolean cross) {
        return WinterPolicy.resolve(owner, target, enabled(), choice(owner, owner),
                owner == target ? null : choice(owner, target), others(), cross);
    }
}
