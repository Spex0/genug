// Genug – part of the Genug app.
// Copyright (C) 2026 Spex0. Licensed under the GNU GPL v3 or later (see LICENSE).
// Genug – GNU GPL v3 or later (see LICENSE).
package io.github.spex0.genug;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What Genug looks for in Snapchat: view IDs, resource names and labels, one list per role.
 * The defaults ship in assets/rules.json. The updater appends what it learns and saves the
 * result to the app's files, which then win over the defaults.
 */
final class Rules {

    static final String SPOTLIGHT = "spotlight_ids";
    static final String DISCOVER_LIKE = "discover_like_ids";
    static final String STORIES_STRINGS = "stories_title_strings";
    static final String STORIES_TEXTS = "stories_title_texts";
    static final String CREATOR_TITLE = "creator_title_ids";
    static final String CREATOR_ACTION = "creator_action_ids";
    static final String CAMERA_TAB = "camera_tab_ids";
    static final String CAMERA_LABELS = "camera_labels";

    static final String[] ROLES = {SPOTLIGHT, DISCOVER_LIKE, STORIES_STRINGS, STORIES_TEXTS,
            CREATOR_TITLE, CREATOR_ACTION, CAMERA_TAB, CAMERA_LABELS};

    private static final String FILE = "rules.json";
    private static volatile Rules current;

    private final Map<String, List<String>> lists = new LinkedHashMap<>();

    private Rules() {
        for (String role : ROLES) lists.put(role, new ArrayList<>());
    }

    List<String> get(String role) {
        List<String> l = lists.get(role);
        return l != null ? Collections.unmodifiableList(l) : Collections.<String>emptyList();
    }

    /** Adds a value to a role. Returns true if it was new. */
    boolean add(String role, String value) {
        List<String> l = lists.get(role);
        if (l == null || l.contains(value)) return false;
        l.add(value);
        return true;
    }

    // ---- Loading and saving ------------------------------------------------------------------

    static Rules get(Context context) {
        Rules r = current;
        if (r == null) {
            synchronized (Rules.class) {
                if (current == null) current = load(context.getApplicationContext());
                r = current;
            }
        }
        return r;
    }

    /** A fresh, editable copy of the rules in use. */
    static Rules copy(Context context) {
        Rules src = get(context), dst = new Rules();
        for (String role : ROLES) dst.lists.get(role).addAll(src.get(role));
        return dst;
    }

    private static Rules load(Context context) {
        Rules defaults = parse(readAsset(context));
        File saved = new File(context.getFilesDir(), FILE);
        if (!saved.exists()) return defaults;
        try (InputStream in = new java.io.FileInputStream(saved)) {
            Rules learned = parse(readAll(in));
            // Defaults first, so an app update with new built-in IDs is never lost.
            for (String role : ROLES) {
                for (String v : learned.get(role)) defaults.add(role, v);
            }
        } catch (Exception ignored) {
            // A broken file falls back to the built-in rules.
        }
        return defaults;
    }

    void save(Context context) throws Exception {
        JSONObject json = new JSONObject();
        for (String role : ROLES) json.put(role, new JSONArray(get(role)));
        File dir = context.getFilesDir();
        File tmp = new File(dir, FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(json.toString(2).getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (!tmp.renameTo(new File(dir, FILE))) throw new java.io.IOException("rename failed");
        current = this;
    }

    private static Rules parse(String text) {
        Rules r = new Rules();
        try {
            JSONObject json = new JSONObject(text);
            for (String role : ROLES) {
                JSONArray a = json.optJSONArray(role);
                if (a == null) continue;
                for (int i = 0; i < a.length(); i++) {
                    String v = a.optString(i, "").trim();
                    if (!v.isEmpty()) r.add(role, v);
                }
            }
        } catch (Exception ignored) {
        }
        return r;
    }

    private static String readAsset(Context context) {
        try (InputStream in = context.getAssets().open(FILE)) {
            return readAll(in);
        } catch (Exception e) {
            return "{}";
        }
    }

    static String readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
            if (buf.size() > 2_000_000) throw new java.io.IOException("too large");
        }
        return buf.toString("UTF-8");
    }
}
