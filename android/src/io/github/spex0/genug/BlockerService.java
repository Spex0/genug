// Genug – blocks Snapchat Spotlight and Stories, nothing else.
// Copyright (C) 2026 Spex0. Licensed under the GNU GPL v3 or later (see LICENSE).
// The screen detection follows Curbox (github.com/curbox-app/curbox-android, GPL-3.0-or-later).
package io.github.spex0.genug;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BlockerService extends AccessibilityService {

    static final String SNAPCHAT = "com.snapchat.android";

    /** Checks run at most this often while Snapchat redraws. */
    private static final long CHECK_INTERVAL_MS = 150;
    /** Waits this long between two back presses, so Snapchat can finish leaving a screen. */
    private static final long BACK_COOLDOWN_MS = 700;
    /** Story pages are walked node by node; this caps the cost of one walk. */
    private static final int MAX_NODES = 800;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable check = this::checkScreen;
    private final Runnable deepCheck = this::checkScreen;
    private SharedPreferences prefs;
    /** Slow work (self test, version check) stays off the thread that handles screen events. */
    private final ExecutorService background = Executors.newSingleThreadExecutor();

    /** Android announces every Snapchat update: test the detection right away. */
    private final BroadcastReceiver snapchatUpdated = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Uri data = intent.getData();
            if (data != null && SNAPCHAT.equals(data.getSchemeSpecificPart())) {
                background.execute(() -> Updater.onSnapchatSeen(BlockerService.this));
            }
        }
    };

    private long lastCheck;
    private boolean checkPending;
    private long lastBack;
    private int backsInRow;
    private long lastToast;

    private String storiesTitle;
    private long storiesTitleLoadedAt;
    private long lastVersionCheck = -60_000;
    /** The creator story check walks the whole page, so it runs less often than the others. */
    private long lastDeepCheck;
    private static final long DEEP_CHECK_INTERVAL_MS = 500;

    @Override
    protected void onServiceConnected() {
        prefs = Prefs.get(this);
        loadStoriesTitle();
        Updater.scheduleDaily(this);
        IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_REPLACED);
        filter.addAction(Intent.ACTION_PACKAGE_ADDED);
        filter.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(snapchatUpdated, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(snapchatUpdated, filter);
        }
        // Snapchat may have been updated while Genug was not running.
        background.execute(() -> Updater.onSnapchatSeen(this));
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !SNAPCHAT.contentEquals(String.valueOf(event.getPackageName()))) return;
        if (prefs == null) prefs = Prefs.get(this);
        if (!Prefs.spotlight(prefs) && !Prefs.stories(prefs)) return;

        long now = SystemClock.uptimeMillis();
        if (now - lastCheck >= CHECK_INTERVAL_MS) {
            checkScreen();
        } else if (!checkPending) {
            checkPending = true;
            handler.postDelayed(check, CHECK_INTERVAL_MS);
        }
        // A new screen fills in after it opens, so look again once it has settled.
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            handler.postDelayed(check, 450);
            // Backup for a missed update broadcast: at most once a minute, compare versions.
            if (now - lastVersionCheck > 60_000) {
                lastVersionCheck = now;
                background.execute(() -> Updater.onSnapchatSeen(this));
            }
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try {
            unregisterReceiver(snapchatUpdated);
        } catch (IllegalArgumentException ignored) {
        }
        background.shutdown();
        super.onDestroy();
    }

    private void checkScreen() {
        checkPending = false;
        lastCheck = SystemClock.uptimeMillis();
        if (prefs == null) prefs = Prefs.get(this);

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || !SNAPCHAT.contentEquals(String.valueOf(root.getPackageName()))) return;

        String blocked = null;
        if (Prefs.spotlight(prefs) && isSpotlight(root)) {
            blocked = "Spotlight";
        } else if (Prefs.stories(prefs) && (isStoriesTab(root) || isCreatorStoryThrottled(root))) {
            blocked = "Stories";
        }
        if (blocked != null) {
            leave(blocked, root);
        } else {
            backsInRow = 0;
        }
    }

    // ---- Detection ---------------------------------------------------------------------------

    /** The Spotlight tab, or a Spotlight video that plays full screen inside Discover. */
    private boolean isSpotlight(AccessibilityNodeInfo root) {
        Rules rules = Rules.get(this);
        DisplayMetrics screen = getResources().getDisplayMetrics();
        for (String id : rules.get(Rules.SPOTLIGHT)) {
            for (AccessibilityNodeInfo node : byId(root, id)) {
                // Only a feed that fills much of the screen, never a small preview (e.g. in a chat).
                if (isOnScreen(node) && bounds(node).height() >= screen.heightPixels * 0.4f) return true;
            }
        }
        for (AccessibilityNodeInfo like : byIds(root, rules.get(Rules.DISCOVER_LIKE))) {
            if (!isOnScreen(like)) continue;
            AccessibilityNodeInfo page = like.getParent();
            if (page == null) continue;
            Rect r = bounds(page);
            if (r.width() >= screen.widthPixels * 0.8f && r.height() >= screen.heightPixels * 0.7f) {
                return true;
            }
        }
        return false;
    }

    /** The Stories tab: its title is the first text directly under the window. */
    private boolean isStoriesTab(AccessibilityNodeInfo root) {
        String title = storiesTitle();
        for (int i = 0; i < root.getChildCount(); i++) {
            AccessibilityNodeInfo child = root.getChild(i);
            if (child == null || !"android.widget.TextView".contentEquals(String.valueOf(child.getClassName()))) {
                continue;
            }
            CharSequence text = child.getText();
            if (text == null) return false;
            String t = text.toString().trim();
            if (title != null && t.equalsIgnoreCase(title)) return true;
            for (String fallback : Rules.get(this).get(Rules.STORIES_TEXTS)) {
                if (t.equalsIgnoreCase(fallback)) return true;
            }
            return false;
        }
        return false;
    }

    private boolean isCreatorStoryThrottled(AccessibilityNodeInfo root) {
        long now = SystemClock.uptimeMillis();
        if (now - lastDeepCheck < DEEP_CHECK_INTERVAL_MS) {
            // Skipped for now: make sure it still runs once things settle.
            handler.removeCallbacks(deepCheck);
            handler.postDelayed(deepCheck, DEEP_CHECK_INTERVAL_MS - (now - lastDeepCheck) + 10);
            return false;
        }
        lastDeepCheck = now;
        return isCreatorStory(root);
    }

    /**
     * A creator or Discover story opened from search or a link. These pages carry a like or
     * subscribe button. Friends' stories and snaps have neither, so chats keep working.
     */
    private boolean isCreatorStory(AccessibilityNodeInfo root) {
        DisplayMetrics screen = getResources().getDisplayMetrics();
        List<String> titleIds = Rules.get(this).get(Rules.CREATOR_TITLE);
        List<String> actionIds = Rules.get(this).get(Rules.CREATOR_ACTION);
        for (int i = 0; i < root.getChildCount(); i++) {
            AccessibilityNodeInfo page = root.getChild(i);
            if (page == null || !"android.widget.FrameLayout".contentEquals(String.valueOf(page.getClassName()))) {
                continue;
            }
            Rect r = bounds(page);
            if (!isOnScreen(page) || r.width() < screen.widthPixels * 0.95f || r.height() < screen.heightPixels * 0.7f) {
                continue;
            }
            boolean title = false, likeOrSubscribe = false;
            ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
            queue.add(page);
            int seen = 0;
            while (!queue.isEmpty() && seen++ < MAX_NODES) {
                AccessibilityNodeInfo node = queue.poll();
                String id = node.getViewIdResourceName();
                if (id != null) {
                    String bare = stripPackage(id);
                    if (titleIds.contains(bare) && node.getText() != null) title = true;
                    if (actionIds.contains(bare)) likeOrSubscribe = true;
                    if (title && likeOrSubscribe) return true;
                }
                for (int c = 0; c < node.getChildCount(); c++) {
                    AccessibilityNodeInfo child = node.getChild(c);
                    if (child != null) queue.add(child);
                }
            }
        }
        return false;
    }

    // ---- Blocking ----------------------------------------------------------------------------

    /**
     * Sends Snapchat to its camera. Tries the gentlest way first and gets firmer while the
     * blocked screen stays open: camera tab (or back out of a full screen video), then a
     * restart of Snapchat on its camera, and as a last resort the home screen.
     */
    private void leave(String what, AccessibilityNodeInfo root) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBack < BACK_COOLDOWN_MS) {
            handler.postDelayed(check, BACK_COOLDOWN_MS - (now - lastBack) + 50);
            return;
        }
        backsInRow = (now - lastBack < 3000) ? backsInRow + 1 : 1;
        lastBack = now;

        if (backsInRow == 1) {
            // A full screen video hides the tab bar: back returns to its tab, which the next check handles.
            if (!clickCameraTab(root)) performGlobalAction(GLOBAL_ACTION_BACK);
        } else if (backsInRow == 2) {
            if (!clickCameraTab(root) && !restartSnapchatOnCamera()) performGlobalAction(GLOBAL_ACTION_HOME);
        } else if (backsInRow == 3) {
            // The tab bar did not react: restart Snapchat, it opens on the camera.
            if (!restartSnapchatOnCamera()) performGlobalAction(GLOBAL_ACTION_HOME);
        } else {
            performGlobalAction(GLOBAL_ACTION_HOME);
            backsInRow = 0;
        }
        handler.postDelayed(check, BACK_COOLDOWN_MS + 50);

        if (now - lastToast > 4000) {
            lastToast = now;
            Toast.makeText(this, what + " is blocked", Toast.LENGTH_SHORT).show();
        }
    }

    /** Taps the camera button in Snapchat's tab bar, found by view ID or by its label. */
    private boolean clickCameraTab(AccessibilityNodeInfo root) {
        Rules rules = Rules.get(this);
        for (AccessibilityNodeInfo node : byIds(root, rules.get(Rules.CAMERA_TAB))) {
            if (isOnScreen(node) && click(node)) return true;
        }
        List<String> labels = rules.get(Rules.CAMERA_LABELS);
        // Fallback: a "Camera" / "Kamera" button in the lower part of the screen.
        int minTop = Math.round(getResources().getDisplayMetrics().heightPixels * 0.75f);
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int seen = 0;
        while (!queue.isEmpty() && seen++ < MAX_NODES * 2) {
            AccessibilityNodeInfo node = queue.poll();
            CharSequence desc = node.getContentDescription();
            if (desc != null && isCameraLabel(desc.toString(), labels) && isOnScreen(node)
                    && bounds(node).top >= minTop && click(node)) {
                return true;
            }
            for (int c = 0; c < node.getChildCount(); c++) {
                AccessibilityNodeInfo child = node.getChild(c);
                if (child != null) queue.add(child);
            }
        }
        return false;
    }

    private static boolean isCameraLabel(String label, List<String> labels) {
        String l = label.trim().toLowerCase(java.util.Locale.ROOT);
        for (String want : labels) {
            String w = want.toLowerCase(java.util.Locale.ROOT);
            if (l.equals(w) || l.startsWith(w + ",")) return true;
        }
        return false;
    }

    /** Clicks the node or, if it is not clickable itself, its nearest clickable parent. */
    private static boolean click(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo n = node;
        for (int depth = 0; n != null && depth < 5; depth++) {
            if (n.isClickable()) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            n = n.getParent();
        }
        return false;
    }

    /** Starts Snapchat afresh, which always opens on the camera. */
    private boolean restartSnapchatOnCamera() {
        Intent launch = getPackageManager().getLaunchIntentForPackage(SNAPCHAT);
        if (launch == null) return false;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        try {
            startActivity(launch);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---- Helpers -----------------------------------------------------------------------------

    private static List<AccessibilityNodeInfo> byId(AccessibilityNodeInfo root, String id) {
        return root.findAccessibilityNodeInfosByViewId(SNAPCHAT + ":id/" + id);
    }

    private static List<AccessibilityNodeInfo> byIds(AccessibilityNodeInfo root, List<String> ids) {
        List<AccessibilityNodeInfo> all = new java.util.ArrayList<>();
        for (String id : ids) all.addAll(byId(root, id));
        return all;
    }

    private static String stripPackage(String id) {
        int i = id.indexOf(":id/");
        return i >= 0 ? id.substring(i + 4) : id;
    }

    private boolean isOnScreen(AccessibilityNodeInfo node) {
        if (node == null || !node.isVisibleToUser()) return false;
        DisplayMetrics screen = getResources().getDisplayMetrics();
        Rect r = bounds(node);
        return r.right > 0 && r.left < screen.widthPixels && r.bottom > 0 && r.top < screen.heightPixels;
    }

    private static Rect bounds(AccessibilityNodeInfo node) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return r;
    }

    private String storiesTitle() {
        // Re-read now and then: Snapchat updates or a new phone language can change the text.
        if (SystemClock.uptimeMillis() - storiesTitleLoadedAt > 60_000) loadStoriesTitle();
        return storiesTitle;
    }

    private void loadStoriesTitle() {
        storiesTitleLoadedAt = SystemClock.uptimeMillis();
        try {
            Resources res = getPackageManager().getResourcesForApplication(SNAPCHAT);
            for (String name : Rules.get(this).get(Rules.STORIES_STRINGS)) {
                int id = res.getIdentifier(name, "string", SNAPCHAT);
                if (id != 0) {
                    storiesTitle = res.getString(id).trim();
                    return;
                }
            }
        } catch (Exception ignored) {
            // Snapchat not installed yet: fall back to "Stories".
        }
    }
}
