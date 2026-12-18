// Genug – part of the Genug app.
// Copyright (C) 2026 Spex0. Licensed under the GNU GPL v3 or later (see LICENSE).
// Genug – GNU GPL v3 or later (see LICENSE).
package io.github.spex0.genug;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.Resources;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the detection working when Snapchat changes its layout, in two ways:
 *
 * 1. Self test: checks that the view IDs and texts Genug relies on still exist in the
 *    installed Snapchat. Runs daily and whenever Snapchat gets a new version.
 * 2. Rule update: reads how other open source blockers (Curbox, FocusForge, Feed Block)
 *    detect Snapchat right now and adopts new IDs, but only those the installed Snapchat
 *    really contains.
 *
 * Only GitHub is contacted, and nothing is sent: these are plain downloads of public files.
 */
final class Updater {

    static final String SNAPCHAT = BlockerService.SNAPCHAT;

    private static final int JOB_DAILY = 1;
    private static final int JOB_NOW = 2;
    private static final String CHANNEL = "rules";

    // Preferences written by the updater and shown in the app.
    static final String P_CHECKED_AT = "upd_checked_at";
    static final String P_HEALTH = "upd_health";          // OK, WARN, BROKEN, NO_SNAPCHAT
    static final String P_HEALTH_TEXT = "upd_health_text";
    static final String P_SNAP_VERSION = "upd_snap_version";
    static final String P_LAST_CHANGE = "upd_last_change";
    static final String P_SOURCES_OK = "upd_sources_ok";
    private static final String P_NOTIFIED = "upd_notified";

    /** Upstream projects and the file in each that holds its Snapchat detection. */
    private static final String[][] SOURCES = {
            {"Curbox", "curbox-app/curbox-android", "app/src/main/java/neth/iecal/curbox/hardcoded/ReelAppConfig.kt"},
            {"Curbox", "curbox-app/curbox-android", "app/src/main/java/neth/iecal/curbox/hardcoded/UiHiderSamples.kt"},
            {"FocusForge", "chakradharreddy141-netizen/focus-forge", "app/src/main/assets/detectors.json"},
            {"Feed Block", "xevxx/feed-block-android", "companion/src/local/feedcheck/android/FeedProfile.java"},
    };

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_/]{3,80}");
    private static final Object LOCK = new Object();

    private Updater() {
    }

    // ---- Scheduling --------------------------------------------------------------------------

    /** Daily check while any network is available. Safe to call often. */
    static void scheduleDaily(Context context) {
        // Never let scheduling take the app down: blocking matters more than updates.
        try {
            JobScheduler js = context.getSystemService(JobScheduler.class);
            if (js == null || js.getPendingJob(JOB_DAILY) != null) return;
            js.schedule(new JobInfo.Builder(JOB_DAILY, new ComponentName(context, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(24L * 60 * 60 * 1000)
                    .setPersisted(true)
                    .build());
        } catch (RuntimeException ignored) {
        }
    }

    /** One extra run as soon as there is network, e.g. after a Snapchat update. */
    static void scheduleNow(Context context) {
        try {
            JobScheduler js = context.getSystemService(JobScheduler.class);
            if (js == null) return;
            js.schedule(new JobInfo.Builder(JOB_NOW, new ComponentName(context, UpdateJob.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build());
        } catch (RuntimeException ignored) {
        }
    }

    /** Called from the blocker: a new Snapchat version triggers a check. Cheap. */
    static synchronized void onSnapchatSeen(Context context) {
        long version = snapchatVersion(context);
        SharedPreferences p = Prefs.get(context);
        if (version > 0 && version != p.getLong(P_SNAP_VERSION, -1)) {
            p.edit().putLong(P_SNAP_VERSION, version).apply();
            selfTest(context); // right away, works offline
            scheduleNow(context);
        }
    }

    // ---- The whole run -----------------------------------------------------------------------

    /** Downloads, learns, tests, notifies. Blocking: call from a background thread. */
    static void run(Context context) {
        synchronized (LOCK) {
            Context app = context.getApplicationContext();
            SharedPreferences p = Prefs.get(app);
            Resources snap = snapchatResources(app);

            List<String> added = new ArrayList<>();
            int sourcesOk = 0;
            Rules rules = Rules.copy(app);
            for (String[] src : SOURCES) {
                String text = download(src[1], src[2]);
                if (text == null) continue;
                sourcesOk++;
                if (snap == null) continue; // nothing to check the names against
                for (String[] candidate : candidates(src[2], text)) {
                        String role = candidate[0], value = candidate[1];
                    if (isPresent(snap, role, value) && rules.add(role, value)) {
                        added.add(label(role) + ": " + value + " (" + src[0] + ")");
                    }
                }
            }
            if (!added.isEmpty()) {
                try {
                    rules.save(app);
                } catch (Exception ignored) {
                }
            }

            String health = selfTest(app);
            p.edit()
                    .putLong(P_CHECKED_AT, System.currentTimeMillis())
                    .putString(P_SOURCES_OK, sourcesOk + "/" + SOURCES.length)
                    .apply();
            if (!added.isEmpty()) {
                p.edit().putString(P_LAST_CHANGE, android.text.TextUtils.join("\n", added)).apply();
                notify(app, "Detection updated",
                        "New Snapchat rules adopted:\n" + android.text.TextUtils.join("\n", added));
            }
            if ("BROKEN".equals(health) && !p.getBoolean(P_NOTIFIED, false)) {
                p.edit().putBoolean(P_NOTIFIED, true).apply();
                notify(app, "Snapchat changed its layout",
                        p.getString(P_HEALTH_TEXT, "") + "\nGenug keeps looking for new rules every day.");
            } else if (!"BROKEN".equals(health)) {
                p.edit().putBoolean(P_NOTIFIED, false).apply();
            }
        }
    }

    // ---- Self test ---------------------------------------------------------------------------

    /**
     * Checks each role against the installed Snapchat. View IDs and string names exist in an
     * app's resource table; if none of a role's names is left, Snapchat renamed or removed it.
     */
    static String selfTest(Context context) {
        SharedPreferences p = Prefs.get(context);
        Resources snap = snapchatResources(context);
        if (snap == null) {
            p.edit().putString(P_HEALTH, "NO_SNAPCHAT").putString(P_HEALTH_TEXT, "Snapchat is not installed.").apply();
            return "NO_SNAPCHAT";
        }
        Rules rules = Rules.get(context);
        boolean spotlight = anyPresent(snap, rules, Rules.SPOTLIGHT);
        boolean discover = anyPresent(snap, rules, Rules.DISCOVER_LIKE);
        boolean stories = anyPresent(snap, rules, Rules.STORIES_STRINGS);
        boolean camera = anyPresent(snap, rules, Rules.CAMERA_TAB);

        List<String> problems = new ArrayList<>();
        if (!spotlight) problems.add("Spotlight tab is no longer recognized");
        if (!discover) problems.add("Spotlight in Discover is no longer recognized");
        if (!stories) problems.add("Stories title is missing; detection falls back to the word “Stories”");
        if (!camera) problems.add("Camera tab is missing; Genug restarts Snapchat instead");

        String health = !spotlight || !discover ? "BROKEN" : problems.isEmpty() ? "OK" : "WARN";
        String text = problems.isEmpty() ? "Alle Erkennungsmerkmale gefunden." : android.text.TextUtils.join("\n", problems);
        // P_SNAP_VERSION is left to onSnapchatSeen, so a Snapchat update still triggers the online check.
        p.edit().putString(P_HEALTH, health).putString(P_HEALTH_TEXT, text).apply();
        return health;
    }

    private static boolean anyPresent(Resources snap, Rules rules, String role) {
        for (String v : rules.get(role)) if (isPresent(snap, role, v)) return true;
        return false;
    }

    /** True if the installed Snapchat contains this name. Names with "/" can't be checked. */
    private static boolean isPresent(Resources snap, String role, String value) {
        if (!NAME.matcher(value).matches()) return false;
        if (value.contains("/")) return Rules.CREATOR_ACTION.equals(role) || Rules.CREATOR_TITLE.equals(role);
        String type = Rules.STORIES_STRINGS.equals(role) ? "string" : "id";
        return snap.getIdentifier(value, type, SNAPCHAT) != 0;
    }

    // ---- Learning from other projects --------------------------------------------------------

    /** Pulls Snapchat names out of an upstream file and sorts them into roles by their name. */
    static List<String[]> candidates(String path, String text) {
        Set<String> ids = new LinkedHashSet<>(), strings = new LinkedHashSet<>(), tags = new LinkedHashSet<>();

        if (path.endsWith(".json")) {
            try {
                JSONObject platform = new JSONObject(text).getJSONObject("platforms").getJSONObject(SNAPCHAT);
                for (Iterator<String> it = platform.keys(); it.hasNext(); ) {
                    JSONArray a = platform.getJSONObject(it.next()).optJSONArray("resource_ids");
                    for (int i = 0; a != null && i < a.length(); i++) ids.add(stripPackage(a.optString(i)));
                }
            } catch (Exception ignored) {
            }
        } else {
            String scope = text;
            int start = text.indexOf("fun snapchatScript");
            if (start >= 0) {
                int end = text.indexOf("trimIndent()", start);
                scope = text.substring(start, end > start ? end : text.length());
            } else if (path.endsWith("UiHiderSamples.kt")) {
                scope = snapchatBlocks(text);
            } else if (path.endsWith("FeedProfile.java")) {
                int s = text.indexOf("enum SnapchatMarker");
                int e = text.indexOf("enum Shortcut");
                scope = s >= 0 ? text.substring(s, e > s ? text.indexOf(';', e) + 1 : text.length()) : "";
            }
            collect(scope, "com\\.snapchat\\.android:id/([A-Za-z0-9_]+)", ids);
            collect(scope, "\\(\\s*\"[^\"]*\"\\s*,\\s*\"([a-z0-9_]+)\"", ids);   // Feed Block enums
            collect(scope, "\\(\\s*\"(ngs_[a-z0-9_]+)\"", ids);
            collect(scope, "appString\\(\\s*\"([A-Za-z0-9_]+)\"", strings);
            collect(scope, "node\\.id\\s*==\\s*\"([A-Za-z0-9_/]+)\"", tags);
        }

        List<String[]> out = new ArrayList<>();
        for (String id : ids) {
            String n = id.toLowerCase(Locale.ROOT);
            if (n.contains("spotlight") && !isNavigation(n)
                    && (n.contains("container") || n.contains("viewer") || n.contains("player")
                    || n.contains("feed") || n.contains("pager") || n.contains("recycler"))) {
                out.add(new String[]{Rules.SPOTLIGHT, id});
            } else if (n.startsWith("ngs_") && n.endsWith("_icon_container")) {
                // The tab bar names its buttons alike, so any of them tells us the camera's name.
                out.add(new String[]{Rules.CAMERA_TAB, "ngs_camera_icon_container"});
            } else if (n.contains("camera") && isNavigation(n)) {
                out.add(new String[]{Rules.CAMERA_TAB, id});
            } else if (n.equals("favorite") || n.contains("spotlight") && n.contains("favorite") && !isNavigation(n)) {
                // Only names that clearly belong to Spotlight: a generic "..._favorite" could be in chats.
                out.add(new String[]{Rules.DISCOVER_LIKE, id});
            }
        }
        for (String s : strings) {
            String n = s.toLowerCase(Locale.ROOT);
            if (n.contains("stories") && n.contains("title")) out.add(new String[]{Rules.STORIES_STRINGS, s});
        }
        for (String t : tags) {
            String n = t.toLowerCase(Locale.ROOT);
            if (n.equals("chrome_title")) out.add(new String[]{Rules.CREATOR_TITLE, t});
            else if (n.contains("favorite") || n.contains("subscribe")) out.add(new String[]{Rules.CREATOR_ACTION, t});
        }
        return out;
    }

    /** Tab bar and buttons are on screen everywhere: never treat them as a feed. */
    private static boolean isNavigation(String n) {
        return n.startsWith("ngs_") || n.contains("icon") || n.contains("tab") || n.contains("button")
                || n.contains("badge") || n.contains("nav");
    }

    /** The UI hider samples that target Snapchat, joined. */
    private static String snapchatBlocks(String text) {
        StringBuilder sb = new StringBuilder();
        for (String block : text.split("UiHiderScript\\(")) {
            if (block.contains("\"" + SNAPCHAT + "\"")) sb.append(block).append('\n');
        }
        return sb.toString();
    }

    private static void collect(String text, String regex, Set<String> into) {
        Matcher m = Pattern.compile(regex).matcher(text);
        while (m.find()) into.add(m.group(1));
    }

    private static String stripPackage(String id) {
        int i = id.indexOf(":id/");
        return i >= 0 ? id.substring(i + 4) : id;
    }

    /** A public file from GitHub's API (the default branch, whatever it is called). */
    private static String download(String repo, String path) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://api.github.com/repos/" + repo + "/contents/" + path).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept", "application/vnd.github.raw");
            c.setRequestProperty("User-Agent", "Genug");
            if (c.getResponseCode() != 200) return null;
            try (InputStream in = c.getInputStream()) {
                return Rules.readAll(in);
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---- Small helpers -----------------------------------------------------------------------

    static long snapchatVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(SNAPCHAT, 0);
            return info.getLongVersionCode();
        } catch (Exception e) {
            return -1;
        }
    }

    static String snapchatVersionName(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(SNAPCHAT, 0).versionName;
        } catch (Exception e) {
            return null;
        }
    }

    private static Resources snapchatResources(Context context) {
        try {
            return context.getPackageManager().getResourcesForApplication(SNAPCHAT);
        } catch (Exception e) {
            return null;
        }
    }

    private static String label(String role) {
        switch (role) {
            case Rules.SPOTLIGHT: return "Spotlight";
            case Rules.DISCOVER_LIKE: return "Spotlight in Discover";
            case Rules.STORIES_STRINGS: return "Stories title";
            case Rules.CREATOR_TITLE:
            case Rules.CREATOR_ACTION: return "Creator story";
            case Rules.CAMERA_TAB: return "Camera tab";
            default: return role;
        }
    }

    private static void notify(Context context, String title, String text) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Detection updates",
                NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text.split("\n")[0])
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(title.hashCode(), n);
        } catch (SecurityException ignored) {
            // Notifications not allowed: the app screen still shows the status.
        }
    }

    /** For the app screen: a short fingerprint of the rules in use. */
    static String rulesFingerprint(Context context) {
        try {
            StringBuilder sb = new StringBuilder();
            Rules r = Rules.get(context);
            for (String role : Rules.ROLES) sb.append(role).append(r.get(role));
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes("UTF-8"));
            return String.format(Locale.ROOT, "%02x%02x%02x", d[0], d[1], d[2]);
        } catch (Exception e) {
            return "?";
        }
    }
}
