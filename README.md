# Genug

*German for “enough”. Say it like “guh-NOOG”.*

> Unofficial project, not affiliated with or endorsed by Snap Inc. “Snapchat” and “Spotlight” are trademarks
> of Snap Inc. and are used here only to describe which app Genug works with.

A tiny Android app that blocks exactly two things, and **only inside Snapchat**:

- **Spotlight:** the Spotlight tab, and Spotlight videos played inside Discover
- **Stories:** the Stories tab with Discover, and creator stories opened from search or links

Chats, snaps, the camera and the map keep working. A friend's story you open straight from a chat also still plays
(snaps and friends' stories share the same player, so it is deliberately left alone).
No other app, Instagram included, is ever read: the accessibility service only receives events from
`com.snapchat.android` (see `android/res/xml/blocker_service.xml`).

When a blocked screen shows up, Genug sends you to the **camera** and briefly shows “… is blocked”:
1. It taps the camera tab (or presses Back if a full-screen video hides the tab bar).
2. If the tab bar doesn't respond, it restarts Snapchat, which always opens on the camera.
3. If that fails too, it goes to the home screen.

**Lock settings:** once confirmed, blocks that are on can no longer be turned off. Blocks that are off can still be
turned on, and are then locked as well. The only way out is uninstalling Genug or turning off its accessibility
service. “Clear storage” in App info opens Genug instead of wiping its settings (`manageSpaceActivity`).

## Install

**Recommended: F-Droid repo.** In [F-Droid](https://f-droid.org), Droid-ify or Neo Store, open this link on your phone:

https://spex0.github.io/fdroid/repo?fingerprint=F79053E7C2588CA89095D7C6498CD50479749B43887D6FA7D8F3309B7583D19C

(or add `https://spex0.github.io/fdroid/repo` under Settings → Repositories, see
[Spex0/fdroid](https://github.com/Spex0/fdroid)). Then install Genug from there. Installed through an app store,
Play Protect doesn't block the install, the accessibility service can be turned on without the
“Restricted setting” detour (tested on Android 14), and updates arrive like for any other F-Droid app.

**Other ways:** the APK is on [Releases](https://github.com/Spex0/genug/releases), also usable with
[Obtainium](https://github.com/ImranR98/Obtainium). If you download the APK directly (browser, messenger, file manager):
- **Play Protect blocks it with no “Install anyway” button:** Play Store → profile icon → Play Protect → ⚙️ →
  turn off “Scan apps with Play Protect”, install Genug, then turn scanning back on.
- **The accessibility switch is greyed out (“Restricted setting”):** App info for Genug → ⋮ →
  “Allow restricted settings”. Genug shows a button for this in its first setup step.

## Setup

On first launch Genug walks you through every permission it needs:

1. **Accessibility service**, so it can see which Snapchat screen is open.
2. **Battery optimization off**, so Android doesn't kill the service.
3. **Notifications** (Android 13+, optional), for messages about Snapchat layout changes.

After that there are just two switches, “Block Spotlight” and “Block Stories” (both on by default),
plus “Lock settings”. If a permission goes missing later, the matching setup step comes back.

## Privacy

Genug has no account, no analytics and no ads. It reads only Snapchat's screen, on the device, and keeps nothing.
Its only network use is downloading public detection rules from GitHub (see below); it sends no data of its own.

## Build

No Gradle. Uses the SDK in `~/Android/Sdk` (platforms;android-34, build-tools;35.0.0) and JDK 21:

```bash
android/build.sh        # -> Genug.apk
```

The APK is signed with the key in `~/.local/share/genug/` (override with `GENUG_KEYDIR`). If there is none,
`build.sh` creates one. It lives outside the repo on purpose and belongs in a backup:
updates only install over an existing Genug if they are signed with the same key.

## When Snapchat updates

Genug keeps its detection up to date by itself (`Updater.java`), daily and right after every new
Snapchat version (via JobScheduler, only when online):

1. **Self-test (offline):** checks Snapchat's resource table for the view IDs and strings Genug relies on.
   If Spotlight's are gone, the status turns to “changed its layout” and you get a notification.
2. **Comparison with other projects:** downloads the current Snapchat detection of
   Curbox (`ReelAppConfig.kt`, `UiHiderSamples.kt`), FocusForge (`detectors.json`) and Feed Block
   (`FeedProfile.java`) through the GitHub API. New names are assigned a role by their name (tab-bar IDs never
   count as a feed) and are **only adopted if they exist in the installed Snapchat version**.
3. Learned rules go to `files/rules.json` and extend the built-in ones from `android/assets/rules.json`.

New detection *logic* (rather than new IDs) still needs an app update.

Roles and built-in values (`android/assets/rules.json`):

| Area | Detection |
| --- | --- |
| Spotlight tab | `com.snapchat.android:id/spotlight_container` visible and at least 40 % of the screen tall |
| Camera tab (target) | `ngs_camera_icon_container` and others, or a “Camera”/“Kamera” label at the bottom; else restart |
| Spotlight in Discover | `…:id/favorite` whose parent is ≥ 80 % wide and ≥ 70 % tall |
| Stories tab | first TextView in the window equals Snapchat's string `plus_default_tab_stories_title` |
| Creator story | full-screen page with `chrome_title` and a like or subscribe button |

If Snapchat renames these IDs, that area slips through until new rules arrive. The quickest place to find new IDs
by hand is the actively maintained Curbox source (`hardcoded/ReelAppConfig.kt`, `hardcoded/UiHiderSamples.kt`).

## Testing

Testable without a Snapchat account: `test/fakesnap` is a stand-in app with Snapchat's package name and view IDs
(Spotlight container, camera tab, Stories title, Discover video). `res2/` is a “new version” with renamed IDs,
to exercise the self-test and the notification. It runs in an emulator (Android 14 tested) and logs every screen
change under the log tag `FakeSnap`. Helper shell functions: `test/emu-helpers.sh`.

```bash
test/fakesnap/build.sh res 100 13.70.0.1 /tmp/fakesnap-v1.apk
test/fakesnap/build.sh res2 101 13.71.0.1 /tmp/fakesnap-v2.apk
```

## License

Copyright (C) 2026 Spex0. GPL-3.0-or-later, see `LICENSE`.
The screen detection follows [Curbox](https://github.com/curbox-app/curbox-android) (GPL-3.0-or-later).
