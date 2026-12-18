// Genug – part of the Genug app.
// Copyright (C) 2026 Spex0. Licensed under the GNU GPL v3 or later (see LICENSE).
// Genug – GNU GPL v3 or later (see LICENSE).
package io.github.spex0.genug;

import android.content.Context;
import android.content.SharedPreferences;

/** The two block switches (both start on) and the lock. */
final class Prefs {
    static final String SPOTLIGHT = "block_spotlight";
    static final String STORIES = "block_stories";
    /** Once set, switches that are on can never be turned off again. Only uninstalling resets it. */
    static final String LOCKED = "settings_locked";

    private Prefs() {
    }

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences("genug", Context.MODE_PRIVATE);
    }

    static boolean spotlight(SharedPreferences p) {
        return p.getBoolean(SPOTLIGHT, true);
    }

    static boolean stories(SharedPreferences p) {
        return p.getBoolean(STORIES, true);
    }

    static boolean locked(SharedPreferences p) {
        return p.getBoolean(LOCKED, false);
    }
}
