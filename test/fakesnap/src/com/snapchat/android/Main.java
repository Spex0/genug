package com.snapchat.android;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Test double for Snapchat's screen structure. Only for the emulator. */
public class Main extends Activity {
    static boolean cameraBroken;
    FrameLayout content;
    LinearLayout bar;
    FrameLayout overlay;
    int id(String n) { return getResources().getIdentifier(n, "id", getPackageName()); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        android.util.Log.i("FakeSnap", "START (neu gestartet)");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
        bar = new LinearLayout(this);
        String[][] tabs = {{"Chat", "ngs_chat_icon_container"}, {"Camera", "ngs_camera_icon_container"},
                {"Stories", "ngs_stories_icon_container"}, {"Spotlight", "ngs_spotlight_icon_container"}};
        for (String[] t : tabs) {
            FrameLayout tab = new FrameLayout(this);
            tab.setId(id(t[1]));
            tab.setContentDescription(t[0]);
            tab.setClickable(true);
            TextView l = new TextView(this);
            l.setText(t[0].toUpperCase());
            l.setGravity(Gravity.CENTER);
            l.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tab.addView(l, new FrameLayout.LayoutParams(-1, -1));
            final String name = t[0];
            tab.setOnClickListener(v -> { if (!(name.equals("Camera") && cameraBroken)) show(name); });
            bar.addView(tab, new LinearLayout.LayoutParams(0, 180, 1f));
        }
        root.addView(bar);
        setContentView(root);
        show("Camera");
    }

    void show(String tab) {
        android.util.Log.i("FakeSnap", "SCREEN " + tab);
        content.removeAllViews();
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        if (tab.equals("Stories")) {
            TextView title = new TextView(this);
            title.setText(getString(getResources().getIdentifier("plus_default_tab_stories_title", "string", getPackageName())));
            title.setTextSize(30);
            page.addView(title);
            page.addView(button("Open Discover video", this::openDiscover));
        } else if (tab.equals("Spotlight")) {
            FrameLayout feed = new FrameLayout(this);
            int sid = id("spotlight_container") != 0 ? id("spotlight_container") : id("spotlight_v2_root");
            feed.setId(sid);
            feed.setBackgroundColor(Color.DKGRAY);
            TextView t = new TextView(this);
            t.setText("SPOTLIGHT-FEED");
            t.setTextColor(Color.WHITE);
            feed.addView(t);
            content.addView(feed, new FrameLayout.LayoutParams(-1, -1));
            return;
        } else if (tab.equals("Chat")) {
            page.addView(text("CHAT-SCREEN"));
            // A small shared Spotlight preview: must NOT be blocked.
            View preview = new View(this);
            preview.setId(id("chat_spotlight_preview"));
            preview.setContentDescription("Spotlight preview");
            preview.setBackgroundColor(Color.LTGRAY);
            page.addView(preview, new LinearLayout.LayoutParams(300, 300));
            page.addView(button("Break camera tab", () -> cameraBroken = true));
        } else {
            page.addView(text("CAMERA-SCREEN"));
        }
        content.addView(page, new FrameLayout.LayoutParams(-1, -1));
    }

    void openDiscover() {
        // Full screen Spotlight video inside Discover: covers everything, tab bar hidden.
        android.util.Log.i("FakeSnap", "SCREEN Discover-Video");
        bar.setVisibility(View.GONE);
        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.BLACK);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        TextView t = text("DISCOVER-VIDEO");
        t.setTextColor(Color.WHITE);
        page.addView(t);
        View like = new View(this);
        int fid = id("favorite") != 0 ? id("favorite") : id("like_v2");
        like.setId(fid);
        like.setContentDescription("Like");
        like.setClickable(true);
        like.setBackgroundColor(Color.RED);
        page.addView(like, new LinearLayout.LayoutParams(120, 120));
        overlay.addView(page, new FrameLayout.LayoutParams(-1, -1));
        ((ViewGroup) getWindow().getDecorView().findViewById(android.R.id.content)).addView(overlay,
                new FrameLayout.LayoutParams(-1, -1));
    }

    @Override public void onBackPressed() {
        if (overlay != null) {
            ((ViewGroup) overlay.getParent()).removeView(overlay);
            overlay = null;
            bar.setVisibility(View.VISIBLE);
            android.util.Log.i("FakeSnap", "SCREEN zurueck aus Discover-Video");
        } else if (cameraBroken) {
            // Like some tabs: back does nothing here.
        } else {
            super.onBackPressed();
        }
    }

    TextView text(String s) { TextView t = new TextView(this); t.setText(s); t.setTextSize(26); return t; }
    Button button(String s, Runnable r) { Button b = new Button(this); b.setText(s); b.setOnClickListener(v -> r.run()); return b; }
}
