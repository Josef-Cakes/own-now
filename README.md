# OWN. — Live intentionally.

OWN. is a private Android Home launcher. Its morning screen keeps essential apps at hand and adds a pause before distracting apps open through OWN. Intentional sessions use their own essential-app selection. Quick Capture and Thoughts store notes on the phone.

This source uses a single Kotlin Android module, native XML Views, vector artwork and private SQLite. OWN requests microphone access for optional dictation; it does not request network access. Alarms are managed by the phone's Clock app.

## Build and install privately

Use Android Studio or the Android command-line tools on a machine with outbound access for the first build.

- JDK 17 or 21
- Android SDK Platform 36, Build-Tools 36.0.0, and current Platform-Tools
- The included Gradle 8.13 wrapper, Android Gradle Plugin 8.13.2, and Kotlin 2.2.21
- Android 10 (API 29) or newer on the handset

If using the SDK command-line tools, set the SDK path after replacing it if your installation lives elsewhere.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
sdkmanager "platforms;android-36" "build-tools;36.0.0" "platform-tools"
sdkmanager --licenses
```

From the project directory, run these checks and build the debug APK.

```bash
python3 tools/verify_source.py
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Connect your handset with USB debugging enabled and accept its debugging prompt.

```bash
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n app.own.launcher/.MainActivity
```

If several devices are listed, put `-s YOUR_DEVICE_SERIAL` after `adb`. The debug APK is signed with the development machine's debug key. Keep that key to install updates over the existing debug build. Use Android Studio's **Generate Signed App Bundle or APK** with a private key for release-build measurements. Keep keys and signing passwords outside the project.

If the transfer archive includes `OWN-history.bundle`, the extracted `OWN/` directory can be built directly. To retain Git history, clone the bundle into a different directory with `git clone OWN-history.bundle OWN-with-history`.

## Behavior and limits

- OWN evaluates the local schedule at 05:00–09:00 by default. Start is inclusive and end is exclusive. Schedule changes take effect on the next OWN interaction or at a boundary while visible. The system does not need to wake the phone for OWN. On a DST gap, a missing boundary moves to the clock transition. On a repeated hour, the window starts at the earlier occurrence and ends at the later occurrence.
- Morning Protection and intentional sessions require OWN to be the default Home app. A session ends when Morning Protection starts, including if OWN next opens after that morning window. Transient sessions and access requests clear on reboot. Same-boot waits and grants survive ordinary process death where the device makes its boot count available.
- Intentional sessions default to **No timer**; choose apps and an optional duration together on the session setup screen. Timed sessions store their expiry and are checked whenever OWN is visible or reopened. They use Android's exact-alarm access for scheduled cleanup, and OWN explains and links to that system setting if access is unavailable. Untimed sessions do not need it. Android or the user can revoke this access and cancel pending alarms; an expired session still ends when OWN next checks it. Changing the phone clock can change the remaining time. The session Home gear opens All apps or ends the session early.
- Session Home shows up to six shortcuts per page, a minute label, and Thoughts. The session options gear opens All apps and End session. Long-press an app in All apps to add a session shortcut, or long-press a shortcut to remove it with Undo. Adding explicitly grants direct access for that session; removing makes the app restricted again and cancels its earlier temporary grant. Undo restores session access. These edits never change the usual choices for the next session. A brief wordmark plays once on successful session start when device motion settings permit it.
- Phone and system alarms are available directly. Notifications, Recents, links, and other apps can open apps outside OWN's gate. The selected temporary grant applies to the requested app through OWN and ends at the earlier of its expiry or the end of protection. An already-open app can stay open.
- Settings → Notifications explains how to configure the phone's Do Not Disturb exceptions using the installed apps selected in OWN. Android does not expose a reliable public API for OWN to enforce and verify another app's complete sound, vibration, banner and shade behavior by package. OWN does not read or filter notifications, and the phone's manually configured Do Not Disturb is not switched on or off by OWN. Check calls, alarms, visual notifications, and exceptions on the specific phone.
- The **Alarm** button opens the phone's Clock on its alarms screen when a compatible handler exists. OWN no longer schedules or plays alarms. Upgrading from the former OWN alarm runs a retirement migration when OWN starts or receives Android's package-replaced broadcast: it cancels the old OWN alarm and, if one was pending or ringing, shows its saved time and offers to open Clock. Recreate that alarm in Clock yourself; opening Clock does not create it. Existing Clock alarms are not changed. Open OWN after upgrading to see any reminder.
- Essential-app lists are initialized once when first setup is completed, using compatible installed and launchable defaults: Phone, Messages, Camera, Music and GCash when available. Intentional Sessions retain their separate defaults, including Strava when available. Select other banking apps explicitly. Upgrades initialize only lists that have never been configured; saved choices, including deliberately removed apps and empty lists, are preserved. Edit Morning Protection choices in **Settings → Morning Protection → Allowed apps** and session choices in **Choose your apps** before starting.
- The app list covers the current Android user. Device manufacturers can vary Home-role, dialer, music, camera, and alarm handlers. Confirm the suggested essentials on your phone. The native Phone shortcut always routes to Android’s dialer. Use **Settings → Default Home app** to choose the previous launcher.
- Thoughts and preferences are local to the app. They are excluded by cloud backup and transfer rules. Clearing OWN's data or uninstalling it normally removes them. Notes are dated when saved and displayed newest first by local day. Deletion is permanent within OWN. Drafts are retained on a failed save and through regular activity recreation. A thought can contain up to 20,000 characters.
- Thoughts offers optional on-device speech recognition when Android 12 or newer reports an on-device recognizer. No network-capable fallback is used; availability and supported languages depend on the device. Dictation inserts text into the draft for review and does not save it automatically.

## Physical-device acceptance checklist

Use a supported handset you can restore to its original Home app. Record the device model, Android version, previous launcher, navigation mode, and result for each item.

| Area | Verify |
| --- | --- |
| Home role and recovery | Decline the Home-role prompt and confirm inactive protection. Accept it, use the Home gesture from another app, and test Back and Recents. Restore the previous launcher and reopen OWN. |
| Schedule | Check the default and a short custom window. Verify start, end, repeat days, validation, pause, and cancellation. Test a boundary while visible, during sleep, after a time-zone change, and after a simulated DST transition. Restore automatic time afterward. |
| Launch restrictions | Check an essential app, a restricted app, removal of an installed app, and a launch from Recents or a notification. Verify the 20-minute default and a shorter test delay if needed. Check urgency, expiry, and per-app isolation. An app already in the foreground should remain open after expiry. |
| Lifecycle | Background OWN during a wait and reopen it. Test normal process death, force-stop and explicit relaunch, then reboot during an active wait or session. Check that settings and notes return and the reboot invalidates transient access. |
| Intentional sessions | Start timed and untimed sessions, use the session Home gear and app grid, and test Home and Back from another app. Check timer expiry while OWN is visible and backgrounded, early exit, and Morning Protection precedence. |
| Thoughts | Capture from Thoughts. Verify grouping and ordering, blank text handling, preservation after an interrupted save, and cancel versus confirm on deletion. Restart and check the saved history. |
| First setup and upgrade | On an isolated fresh install, check each mode's available suggested essential apps. On an upgrade with saved choices and a pending former OWN alarm, check that choices persist, the old alarm is cancelled, and the saved time is offered for manual recreation in Clock. Confirm existing Clock alarms are untouched. |
| Normal phone use | Verify Phone opens the system dialer, the lock-screen emergency dialer remains reachable, an ordinary incoming call works, and a test system alarm rings. Check Wi-Fi, Bluetooth, and mobile data. Use the emergency entry point for inspection without placing an unarranged emergency call. |
| Offline and privacy | Open OWN in airplane mode, verify schedule and notes work, and check the merged APK manifest for permissions. Use disposable notes and selections when validating cloud restore and supported device transfer on Android 10/11 and Android 12+. |
| Accessibility | Compare the screens against the handoff. Check TalkBack names and order, selected and locked states, countdown readiness announcements, large font and display scale, short screens, keyboard or switch navigation, and both system navigation modes. |

Inspect the built manifest with Android SDK Command-line Tools.

```bash
apkanalyzer manifest permissions app/build/outputs/apk/debug/app-debug.apk
```

## Performance measurements

Use a privately signed release build on a named handset. Record the Android version, build commit, device conditions, and sample count. Measure APK bytes with `wc -c`, cold and warm launch with repeated `adb shell am start -W` samples, steady launcher PSS with `adb shell dumpsys meminfo app.own.launcher`, and idle behavior with battery and wakeup diagnostics during a controlled screen-off interval. Use force-stop between cold samples and leave the process resident between warm samples. Compare idle wakeups and battery behavior with the previous launcher under comparable conditions.

Targets are a signed APK of 4 MB or less, cold-start p95 of 800 ms or less, warm-return p95 of 300 ms or less, steady foreground PSS of 60 MB or less, and no unnecessary idle wakeups, persistent services, or app-originated network traffic. Alarms are scheduled and delivered by the phone's Clock app. The available verification results are in [PROGRESS.md](PROGRESS.md).

[Android SDK Manager](https://developer.android.com/studio/intro/update#sdk-manager) · [Run on a hardware device](https://developer.android.com/studio/run/device)
