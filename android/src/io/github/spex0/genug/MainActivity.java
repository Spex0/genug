// Genug – part of the Genug app.
// Copyright (C) 2026 Spex0. Licensed under the GNU GPL v3 or later (see LICENSE).
// Genug – GNU GPL v3 or later (see LICENSE).
package io.github.spex0.genug;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * One screen. Until every permission is granted it walks through them one by one,
 * afterwards it shows the two switches.
 */
public class MainActivity extends Activity {

    private static final int STEPS = Build.VERSION.SDK_INT >= 33 ? 3 : 2;
    private static final String P_NOTIF_ASKED = "notif_asked";
    private static final String P_NOTIF_SKIPPED = "notif_skipped";
    private static final String NOTIF_PERMISSION = "android.permission.POST_NOTIFICATIONS";

    private SharedPreferences prefs;
    private boolean dark;
    private int ink, muted, card, accent, okGreen;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = Prefs.get(this);
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xFFF2EFEA : 0xFF1C1B1A;
        muted = dark ? 0xFFA6A19A : 0xFF6B665F;
        card = dark ? 0xFF232120 : 0xFFFFFFFF;
        accent = dark ? 0xFFFF6F5E : 0xFFD84332;
        okGreen = dark ? 0xFF6BCB8B : 0xFF2E8B57;
        Updater.scheduleDaily(this);
    }

    private boolean resumed;

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        render();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    private void render() {
        // Re-checked every time, so returning from a settings screen moves on by itself.
        if (!isServiceEnabled()) {
            showAccessibilityStep();
        } else if (!isBatteryUnrestricted()) {
            showBatteryStep();
        } else if (needsNotificationStep()) {
            showNotificationStep();
        } else {
            showSwitches();
        }
    }

    // ---- Permission checks -------------------------------------------------------------------

    private boolean isServiceEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName mine = new ComponentName(this, BlockerService.class);
        TextUtils.SimpleStringSplitter split = new TextUtils.SimpleStringSplitter(':');
        split.setString(enabled);
        for (String s : split) {
            ComponentName c = ComponentName.unflattenFromString(s);
            if (mine.equals(c)) return true;
        }
        return false;
    }

    private boolean needsNotificationStep() {
        return Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(NOTIF_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED
                && !prefs.getBoolean(P_NOTIF_SKIPPED, false);
    }

    private boolean isBatteryUnrestricted() {
        PowerManager pm = getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    // ---- Setup steps -------------------------------------------------------------------------

    private void showAccessibilityStep() {
        LinearLayout page = page();
        page.addView(stepLabel(1));
        page.addView(title("Turn on the accessibility service"));
        page.addView(body("Genug uses it to notice when Spotlight or Stories are open in Snapchat "
                + "and sends you straight to the camera. It reads only Snapchat, no other app. "
                + "Genug goes online only to download public detection rules; nothing is sent."));

        LinearLayout box = card();
        box.addView(body("1.  Tap “Open settings”.\n"
                + "2.  Choose “Installed apps” (or “Downloaded apps”) → Genug.\n"
                + "3.  Turn the switch on and confirm.\n"
                + "4.  Come back to Genug – setup continues on its own."));
        page.addView(box);

        page.addView(primaryButton("Open settings", v -> openAccessibilitySettings()));

        if (Build.VERSION.SDK_INT >= 33) {
            LinearLayout hint = card();
            TextView h = small("Switch greyed out, or a “Restricted setting” message?");
            h.setTypeface(Typeface.DEFAULT_BOLD);
            h.setTextColor(ink);
            hint.addView(h);
            hint.addView(small("Android does this for apps that don't come from the Play Store. "
                    + "Open App info, tap ⋮ in the top right → “Allow restricted settings”, "
                    + "then turn Genug on again."));
            hint.addView(textButton("Open App info", v -> openAppInfo()));
            page.addView(hint);
        }
        show(page);
    }

    private void showBatteryStep() {
        LinearLayout page = page();
        page.addView(stepLabel(2));
        page.addView(title("Keep it running in the background"));
        page.addView(body("Otherwise Android may stop Genug to save battery, and blocking silently stops. "
                + "Genug barely uses any battery: it only works while Snapchat is open."));
        LinearLayout box = card();
        box.addView(body("Tap “Allow” and confirm in Android's dialog."));
        page.addView(box);
        page.addView(primaryButton("Allow", v -> requestBatteryExemption()));
        show(page);
    }

    private void showNotificationStep() {
        LinearLayout page = page();
        page.addView(stepLabel(3));
        page.addView(title("Allow notifications"));
        page.addView(body("Genug tells you when Snapchat has changed its layout and blocking no longer works, "
                + "or when new detection rules were adopted. Otherwise it stays quiet."));
        LinearLayout box = card();
        box.addView(body("Tap “Allow” and confirm in Android's dialog."));
        page.addView(box);
        page.addView(primaryButton("Allow", v -> requestNotifications()));
        Button skip = textButton("Continue without notifications", v -> {
            prefs.edit().putBoolean(P_NOTIF_SKIPPED, true).apply();
            render();
        });
        skip.setTextColor(muted);
        skip.setPadding(0, dp(12), 0, 0);
        page.addView(skip);
        show(page);
    }

    private void requestNotifications() {
        // Android shows its dialog at most twice; after that only the settings page can grant it.
        if (!prefs.getBoolean(P_NOTIF_ASKED, false) || shouldShowRequestPermissionRationale(NOTIF_PERMISSION)) {
            prefs.edit().putBoolean(P_NOTIF_ASKED, true).apply();
            requestPermissions(new String[]{NOTIF_PERMISSION}, 1);
        } else {
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    private void openAccessibilitySettings() {
        String flat = new ComponentName(this, BlockerService.class).flattenToString();
        // Straight to Genug's own page where Android allows it, else the general list.
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                Intent details = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
                details.putExtra(Intent.EXTRA_COMPONENT_NAME, flat);
                startActivity(details);
                return;
            } catch (Exception ignored) {
            }
        }
        Intent list = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        Bundle args = new Bundle();
        args.putString(":settings:fragment_args_key", flat);
        list.putExtra(":settings:fragment_args_key", flat);
        list.putExtra(":settings:show_fragment_args", args);
        startActivity(list);
    }

    private void openAppInfo() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName())));
    }

    private void requestBatteryExemption() {
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    // ---- Main screen -------------------------------------------------------------------------

    private void showSwitches() {
        LinearLayout page = page();
        page.addView(title("Genug"));
        page.addView(body("Blocks only inside Snapchat. Chats, snaps, the camera and every other app stay free."));

        boolean locked = Prefs.locked(prefs);
        LinearLayout box = card();
        TextView status = small("");
        status.setTypeface(Typeface.DEFAULT_BOLD);

        Runnable refresh = () -> {
            boolean on = Prefs.spotlight(prefs) || Prefs.stories(prefs);
            status.setText(!on ? "○  Nothing blocked" : Prefs.locked(prefs) ? "●  Blocking on and locked" : "●  Blocking on");
            status.setTextColor(on ? okGreen : muted);
        };
        // With the lock on, a switch that gets turned on is locked at once: redraw to grey it out.
        Runnable onChange = locked ? this::showSwitches : refresh;

        box.addView(switchRow("Block Spotlight", "Spotlight tab and Spotlight videos in Discover",
                Prefs.SPOTLIGHT, Prefs.spotlight(prefs), locked, onChange));
        box.addView(divider());
        box.addView(switchRow("Block Stories", "Stories tab with Discover and creator stories",
                Prefs.STORIES, Prefs.stories(prefs), locked, onChange));
        page.addView(box);

        status.setPadding(dp(4), dp(14), 0, 0);
        page.addView(status);
        refresh.run();

        page.addView(lockCard(locked));
        page.addView(detectionCard());
        show(page);
    }

    // ---- Detection status --------------------------------------------------------------------

    private boolean checking;

    /** Self test result, last online check, and a button to check now. */
    private View detectionCard() {
        String health = Updater.selfTest(this); // offline and fast, so always fresh
        LinearLayout box = card();
        ((LinearLayout.LayoutParams) box.getLayoutParams()).topMargin = dp(18);
        box.addView(rowLabel("Detection"));

        String version = Updater.snapchatVersionName(this);
        TextView state = small("");
        state.setTypeface(Typeface.DEFAULT_BOLD);
        state.setPadding(0, dp(6), 0, 0);
        switch (health) {
            case "OK":
                state.setText("✓  Works with Snapchat " + version);
                state.setTextColor(okGreen);
                break;
            case "WARN":
                state.setText("!  Partly working with Snapchat " + version);
                state.setTextColor(0xFFC98A12);
                break;
            case "BROKEN":
                state.setText("✕  Snapchat " + version + " changed its layout");
                state.setTextColor(accent);
                break;
            default:
                state.setText("Snapchat is not installed");
                state.setTextColor(muted);
        }
        box.addView(state);
        if ("WARN".equals(health) || "BROKEN".equals(health)) {
            TextView detail = small(prefs.getString(Updater.P_HEALTH_TEXT, ""));
            detail.setPadding(0, dp(4), 0, 0);
            box.addView(detail);
        }

        long at = prefs.getLong(Updater.P_CHECKED_AT, 0);
        String when = at == 0 ? "never"
                : android.text.format.DateFormat.format("d MMM, HH:mm", at).toString();
        TextView info = small("Rules last compared with Curbox, FocusForge and Feed Block: " + when
                + (at == 0 ? "" : " (sources reached: " + prefs.getString(Updater.P_SOURCES_OK, "?") + ")")
                + "\nChecks daily and after every Snapchat update.");
        info.setPadding(0, dp(8), 0, 0);
        box.addView(info);

        String change = prefs.getString(Updater.P_LAST_CHANGE, null);
        if (change != null) {
            TextView c = small("Last adopted:\n" + change);
            c.setPadding(0, dp(8), 0, 0);
            box.addView(c);
        }

        Button now = textButton(checking ? "Checking …" : "Check now", null);
        now.setEnabled(!checking);
        now.setOnClickListener(v -> {
            checking = true;
            now.setText("Checking …");
            now.setEnabled(false);
            new Thread(() -> {
                Updater.run(this);
                runOnUiThread(() -> {
                    checking = false;
                    if (resumed) render(); // otherwise onResume draws it
                });
            }, "genug-check").start();
        });
        box.addView(now);
        return box;
    }

    /** The one-way switch: after confirming, switches that are on can't be turned off again. */
    private View lockCard(boolean locked) {
        LinearLayout box = card();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(rowLabel("Lock settings"));
        TextView h = small(locked
                ? "Locked. Blocks that are on can't be turned off anymore. Only uninstalling Genug "
                  + "or turning off its accessibility service undoes this."
                : "Blocks that are on can't be turned off afterwards. Only uninstalling Genug "
                  + "or turning off its accessibility service undoes this.");
        h.setPadding(0, dp(2), dp(12), 0);
        text.addView(h);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = tintedSwitch("Lock settings");
        sw.setChecked(locked);
        if (locked) {
            sw.setEnabled(false);
        } else {
            sw.setOnCheckedChangeListener((b, on) -> {
                if (on) confirmLock(sw);
            });
            row.setOnClickListener(v -> sw.toggle());
        }
        row.addView(sw);
        box.addView(row);

        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) box.getLayoutParams();
        lp.topMargin = dp(28);
        return box;
    }

    private void confirmLock(Switch sw) {
        boolean anyOn = Prefs.spotlight(prefs) || Prefs.stories(prefs);
        if (!anyOn) {
            sw.setChecked(false);
            new AlertDialog.Builder(this)
                    .setMessage("Turn on at least one block first.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        String what = Prefs.spotlight(prefs) && Prefs.stories(prefs) ? "Spotlight and Stories will"
                : Prefs.spotlight(prefs) ? "Spotlight will" : "Stories will";
        new AlertDialog.Builder(this)
                .setTitle("Lock for good?")
                .setMessage(what + " then stay blocked for good. This can't be undone inside Genug, "
                        + "only by uninstalling the app or turning off its accessibility service.")
                .setPositiveButton("Lock", (d, w) -> {
                    prefs.edit().putBoolean(Prefs.LOCKED, true).commit();
                    showSwitches();
                })
                .setNegativeButton("Cancel", (d, w) -> sw.setChecked(false))
                .setOnCancelListener(d -> sw.setChecked(false))
                .show();
    }

    private TextView rowLabel(String label) {
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(ink);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        l.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return l;
    }

    private Switch tintedSwitch(String label) {
        Switch sw = new Switch(this);
        sw.setContentDescription(label);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{accent, dark ? 0xFFBDB8B1 : 0xFFF2F0ED}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{(accent & 0x00FFFFFF) | 0x66000000,
                dark ? 0xFF4A4642 : 0xFFC9C4BD}));
        return sw;
    }

    private View switchRow(String label, String hint, String key, boolean checked, boolean locked,
                           Runnable onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(rowLabel(label));
        TextView h = small(locked && checked ? hint + " · locked" : hint);
        h.setPadding(0, dp(2), dp(12), 0);
        text.addView(h);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = tintedSwitch(label);
        sw.setChecked(checked);
        if (locked && checked) {
            // Fixed: no listener at all, so there is nothing that could write "off".
            sw.setEnabled(false);
        } else {
            sw.setOnCheckedChangeListener((b, on) -> {
                if (Prefs.locked(prefs) && !on) return;
                prefs.edit().putBoolean(key, on).commit();
                onChange.run();
            });
            row.setOnClickListener(v -> sw.toggle());
        }
        row.addView(sw);
        return row;
    }

    // ---- Small view helpers ------------------------------------------------------------------

    private LinearLayout page() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(56), dp(24), dp(32));
        return page;
    }

    private void show(LinearLayout page) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
    }

    private TextView stepLabel(int step) {
        TextView t = small("STEP " + step + " OF " + STEPS);
        t.setTextColor(accent);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.08f);
        return t;
    }

    private TextView title(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(ink);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setPadding(0, dp(6), 0, dp(10));
        return t;
    }

    private TextView body(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(ink);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setLineSpacing(dp(3), 1f);
        return t;
    }

    private TextView small(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(muted);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(card);
        bg.setCornerRadius(dp(18));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        c.setLayoutParams(lp);
        return c;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(dark ? 0xFF35322F : 0xFFECE8E3);
        d.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        return d;
    }

    private Button primaryButton(String label, View.OnClickListener click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(accent);
        shape.setCornerRadius(dp(28));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null));
        b.setStateListAnimator(null);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        lp.topMargin = dp(22);
        b.setLayoutParams(lp);
        return b;
    }

    private Button textButton(String label, View.OnClickListener click) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(accent);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(click);
        return b;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
