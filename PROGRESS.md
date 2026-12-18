# OWN. development checkpoint

## Test APK delivery

- After each OWN update, build and provide a new installable test APK and upload it to the user's Google Drive folder [OWN Test Builds](https://drive.google.com/drive/folders/1Prk-YSo7SdifRtd3T24BG-E65oGGH5Bd). Keep existing builds unless the user asks to replace or delete one, and verify the uploaded file.
- The December 17 debug test build is available [in Drive](https://drive.google.com/file/d/1q9_c1Up-4iW6tuUjqounw1VPV4Iutrzm/view?usp=drivesdk); its Drive SHA-256 matches `dist/OWN-test-2026-12-17.apk`.

## Adaptive session Home and Thoughts shortcut — December 17, 2026

- Removed the nonworking System alarms footer from All apps. Settings' Alarm action and the retired-alarm handoff are unchanged.
- Added a Thoughts shortcut beside the session Home heading; it opens the existing focused editor and Back returns to the current session. At large font sizes or narrow widths, the heading and shortcut stack for readability.
- The session grid measures its available space once, retains two columns and four-row spacing for smaller selections, and adjusts row and icon sizes for larger selections. It adds columns when useful and scrolls if necessary to preserve accessible touch targets and readable text. The selected-app set is calculated once per render rather than once per app; no performance benchmark was taken.
- `python3 tools/verify_source.py` passed all 6 checks. `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passed 30 unit tests with no failures and 16 lint warnings; `git diff --check` passed. Grid sizing tests cover 6, 8, 10, 12 and 40 selections and a narrow large-text case.
- Prepared the signed debug test APK at `dist/OWN-test-2026-12-17.apk`; its signature and checksum were verified against the assembled debug APK. The earlier `dist/OWN-test.apk` was retained unchanged.
- After the phone was reconnected, an isolated QA installation on the TECNO BG6 (Android 13) showed 6, 8, 10 and 12 selected apps fully visible at the original text scale; 12 also fit at font scale 1.5 using three columns. At font scale 1.5 with a temporary 720×1000 display size, the final row remained reachable by scrolling. A 40-app handset test and performance measurements remain pending.
- Thoughts opened from session Home with the editor focused, accepted disposable typing, and Android Back returned to the session. All apps no longer showed the System alarms footer. The QA app was removed, the original OWN Home role, 0.85 font scale, and physical 720×1612 display were restored, and the debug update was installed without clearing production OWN data. The 12-app session Home is captured in `docs/screenshots/session-home-tecno.png`.

## End-session confirmation — December 16, 2026

- The session Home gear's End session action now asks for confirmation. Cancel, Android Back, or tapping outside dismisses the dialog and leaves the session active; confirming ends it using the existing cleanup. Automatic expiry, Morning Protection, and Home-role loss continue without a prompt. The dialog closes if the session changes, and confirmation rechecks the active session before cleanup.
- The six source checks, 26 unit tests, debug lint and APK build passed; lint reported 16 warnings and no errors. On the TECNO BG6, an isolated QA install verified Cancel, Android Back, outside dismissal, and confirmation. A one-minute session also expired and dismissed an open dialog. The QA app was removed, the original OWN Home role was restored, and the debug update was installed without clearing OWN data.

## Session Home and restricted-app simplification — December 16, 2026

- Removed Capture a thought from the restricted-app screen, retained Return to my moment and I need access, and removed its visible upper-right Back control while preserving Android Back. The Intentional session active label is hidden there during a session; the Morning Protection label remains available when applicable. The session Home already had no active-session panel or on-screen Back button.
- Enlarged session app icons and changed the grid to two columns with four viewport-sized rows. Six apps use three rows and leave space below, eight fit the usual screen, and additional apps and larger layouts can scroll. The six-app TECNO capture is in `docs/screenshots/session-home-tecno.png`.
- `python3 tools/verify_source.py` passed all 6 checks. `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passed 26 unit tests with no failures; lint reported 16 warnings and no errors. `git diff --check` passed.
- On an isolated QA installation on the TECNO BG6 (Android 13), six apps appeared in three rows with open space below; eight fit above the gesture area. Ten apps scrolled to the last row, including at font scale 1.5. The restricted-app screen contained only the two requested actions; its session label and on-screen Back were absent, and Android Back worked. Android Home from Settings returned to session Home.
- Removed the isolated QA installation and its UI dump, restored font scale 0.85, and verified the physical display size and original OWN Home role. Installed the debug update over the existing OWN app without clearing its data; OWN remained the Home app.

## Timed sessions and session Home — December 16, 2026

- Added a session setup step with **No timer** selected by default and an optional duration of 1–10080 minutes. The countdown starts when the selected apps are confirmed. Its expiry is stored with the session, and expiration uses the same session and grant cleanup as manual exit. Morning Protection and Home-role loss retain their existing precedence; sessions and temporary access still clear on reboot.
- Reworked the session Home with a text-only OWN. wordmark, Settings gear, heading and scrollable grid of selected essential apps. The gear menu contains All apps and End session. Android Home returns to the session and Back remains there; Back from the app grid returns to it. The timer and prior status panel, capture tile and standalone action buttons are not shown on the session Home.
- A non-exported receiver uses Android exact-alarm access for timed-session expiry, alongside a running-process callback and a check whenever OWN is visible or reopened. If access is unavailable, timed setup explains and links to the system setting; No timer remains available. Android may cancel the scheduled alarm if that access is revoked, and changing the phone clock can affect the remaining time. The app does not interrupt another app that is already open.
- `python3 tools/verify_source.py` passed 6 checks. `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passed 26 unit tests with no failures; lint reported 14 warnings and no errors. `git diff --check` passed.
- On an isolated QA installation on the TECNO BG6 running Android 13, a one-minute session expired while OWN was visible and returned to the dashboard. A No timer session remained active for more than three minutes. Home from Camera returned to the session; Android Back stayed on session Home; the gear's All apps showed restricted apps and Back returned to the session; End session ended it. Three selected apps fit on screen, and twelve appeared in four rows; the final row was reachable by scrolling at a temporary 720×1100 screen size. The physical display size was restored. The three-icon session Home is captured in `docs/screenshots/session-home-tecno.png`.
- In initial background-expiry tests, Home returned to the normal dashboard from Camera after the deadline, but an inexact alarm and then an additional running-process callback did not clean the stored session before Home was pressed. Exact scheduling and the system-access flow were added afterward. On the TECNO, denying access showed the explanation, its link opened Alarms & Reminders, and enabling access allowed the timed session to start. With Camera in front, the stored session was still present 11 seconds after its one-minute deadline. A later check showed one delivery of the QA expiry receiver and the session rows removed, but did not establish timely delivery. Reliable cleanup at the deadline while another app is open remains unverified on this handset; the expired session is rejected when OWN next checks the deadline.
- The isolated QA app was removed. The phone's original OWN Home role, physical 720×1612 display size and 0.85 font scale were verified. The final debug APK was installed over the production OWN installation without clearing its data; OWN remained the default Home app after installation.

## Thoughts microphone, Clock handoff, and essential defaults — December 16, 2026

- Moved the Thoughts microphone into a dedicated, centered row inside the editor. Its 48 dp borderless target has an accessibility label, pressed and active states, listening and cancellation feedback, and keeps text and selection separate. Dictation uses the existing on-device-only recognizer, requests microphone access on use, and inserts the result at the cursor or selection for review before saving. Permission and unsupported-recognizer messages leave typing available.
- Retired OWN's custom alarm screen, scheduler and ringing components and their alarm-specific permissions. The existing Alarm action opens the phone's Clock alarms in one tap, with a message if no compatible app handles it. Upgrade migration cancels the old OWN pending alarm and retains its time for a reminder on the next OWN launch, with a direct route to Clock. Clock alarms are not edited by OWN.
- Initial setup now persists the separate Morning Protection and Intentional Session default lists once, using compatible installed and launchable apps; existing selections, including deliberately empty lists and removed apps, remain untouched. The supported defaults include Phone, Messages, Camera, Music and GCash when available; other banking apps are not automatically added. Settings remains editable.
- `python3 tools/verify_source.py` passed all 6 checks. `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passed with 23 unit tests, 0 failures and 13 lint warnings. The debug APK was installed over the existing OWN installation on a TECNO BG6 running Android 13; the user's OWN data was not cleared. The settings Alarm action opened the native Clock's Alarms tab in one tap. Existing visible essential selections were unchanged after upgrade.
- An isolated QA package completed fresh onboarding and stored its initial lists. Deselecting Camera left two visible essentials after a force-stop and relaunch. In the isolated Thoughts editor, the microphone remained in its own row below a long draft with the keyboard visible; at font scale 1.5 it remained reachable by scrolling. The original 0.85 font scale was restored. The TECNO reported on-device recognition unavailable, and the draft stayed editable; live speech-to-text, microphone permission denial and saving a dictated note still require a phone with an available on-device recognizer. Insertion and default-selection logic have unit coverage.
- An isolated legacy QA install seeded a pending OWN alarm and distinct saved morning and session selections. After upgrade, the correct 6:45 PM time appeared in the Clock handoff reminder, the reminder returned after choosing later, both saved selections persisted, and the QA alarm was absent from Android's pending alarms. Android's alarm log attributed its removal to exact-alarm permission revocation during upgrade, so this test does not independently establish that the migration's explicit cancellation caused it. The native Clock had seven pending RTC_WAKEUP entries both before and after; this count is not a full comparison of Clock's saved alarms. OWN did not modify Clock's alarms.
- The isolated QA package and its temporary phone UI dumps were removed. The production OWN installation and the Home role held by OWN before this round were left in place. The Samsung and live dictation on a supported recognizer were not available for this round.

## Session action, notifications, alarm row, and dictation — December 16, 2026

- Moved the dashboard's Start session/Return to session action into a fixed area outside the dashboard scroll view, above system and gesture insets. It keeps the existing Home-role and Morning Protection checks. The dashboard body remains scrollable.
- Added a notification setup guide that shows the selected installed apps for the current protection mode (or both modes when inactive), the phone's current interruption filter, and a link to system Do Not Disturb settings. **Automatic package allowlisting is not implemented**: public Android APIs do not reliably grant an app control over other apps' complete sound, vibration, heads-up, and shade behavior by package, nor verify their exceptions. OWN does not read or remove notification contents and does not turn phone DND on or off. User-managed DND therefore remains active until the user changes it. Calls, alarms, visual settings, and critical alert behavior remain phone-dependent.
- Replaced the alarm screen's setup buttons with an editable saved-time row and on/off switch. The switch schedules/cancels one occurrence; editing an enabled time replaces the pending schedule, and the chosen time remains after cancellation or firing. Permission and scheduling status are shown in the screen. The original system Clock remains independently available through Android.
- Added optional Thoughts dictation with a microphone permission request, listening/cancel feedback, and insertion at the selection. It uses Android's on-device recognizer on API 31+ only and does not fall back to network recognition. Audio and recognition results are not persisted by OWN; the user chooses whether to save the edited draft.
- `python3 tools/verify_source.py` passed all 6 checks. `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passed: 21 unit tests, 0 failures, and lint with 17 warnings. The updated debug APK was installed on **TECNO BG6, Android 13**, which the user authorized instead of the unavailable Samsung. The Samsung SM-A165F and Android 16 were not tested in this round.
- On the TECNO with gesture navigation, Morning Protection correctly hid Start session while active. After temporarily pausing it, the fixed button opened session review. At font scale 1.5 and a temporary 720×1100 screen override, the dashboard scrolled while the action remained fixed and visible. Original font scale 0.85 and physical 720×1612 display size were restored.
- Alarm: the picker retained the off time; notification permission denial left the switch off with guidance; granting permission scheduled the alarm. Android recorded one OWN alarm receiver wakeup at the selected time after the screen was locked, and the one-time switch was off with its time retained afterward. Audible sound and lock-screen dismiss presentation were not independently confirmed. Editing an enabled disposable alarm changed Android's pending alarm from 5:25 to 5:30; turning it off retained 5:30 and left no OWN alarm pending. System Clock alarm ringing was not tested.
- Thoughts: the TECNO reported on-device speech recognition unavailable; the explanatory message appeared and typing remained usable. A disposable typed thought was saved and deleted. Live dictation, cursor insertion from speech, permission denial and saving a dictated note remain unverified on hardware with an available on-device recognizer. Insertion logic is covered by unit tests.
- Notification setup and current-filter messaging were inspected; its link opened the TECNO's Do Not Disturb settings, which showed People, Apps, and Alarms categories. Automatic notification rules were not available to test. Essential versus nonessential notification sound, vibration, heads-up and shade behavior, system Clock alarm behavior, and Samsung-specific DND remain unverified. No phone DND settings were changed. HiOS Launcher and the original enabled Morning Protection setting were restored; the test alarm and temporary UI files were removed. Notification access for OWN was granted for the test.

## Alarm and dashboard update — December 16, 2026

- Added a one-time OWN alarm editor, exact alarm scheduling, a ringing notification and dismiss screen, and a route to the phone's Clock. The alarm requires Android alarm and notification access. A future alarm is restored after reboot only after the first unlock; it is not available before that unlock. A clock or time-zone change preserves the chosen instant.
- Combined the date, greeting, and tagline in a compact dashboard banner. Replaced the large launcher button with an All apps entry beside the essentials, including in an active session. Thoughts opens directly to an editor with saved history below it.
- The host source checks passed; Gradle debug assembly, lint and all 18 unit tests passed. Lint reported 17 warnings. The updated debug build was installed on the Samsung SM-A165F running Android 16.
- On the phone, the dashboard banner and All apps entry were inspected, All apps opened the app grid, and Thoughts opened with the editor focused and keyboard visible. A disposable note was saved and deleted. The alarm editor requested notification and exact-alarm access; a 4:50 AM one-time alarm was registered with Android and delivered while another app was foregrounded. The user confirmed it was audible. The service was no longer running afterward. A second disposable alarm was scheduled and turned off; OWN and Android showed it was no longer scheduled. The final build's alarm title was checked below the status bar.
- Lock-screen alarm presentation and dismissal, reboot restoration, revoked access and re-grant, additional Android versions, large font and screen-reader behavior remain unverified. The phone's existing Home selection was left as found, and no test alarm remains set. Prior physical-device results below apply to the earlier build.

## Host build and Samsung phone smoke test — December 16, 2026

- Host ADB connected to an authorized Samsung SM-A165F running Android 16. The previous default Home was Samsung One UI Home; it was restored and verified after the test. OWN remains installed as a debug build and reports protection inactive while Samsung Home is selected.
- Installed Gradle 8.13 and the Android 36 SDK platform, Build-Tools 36.0.0, and platform-tools on the host. The SDK is now at `~/Android/Sdk`; the ignored `local.properties` points there. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk` (2,644,321 bytes, debug signed).
- Fixed a missing app-list refresh method that prevented Kotlin compilation. Enabled the Android 33+ Back callback and documented the legacy Back override for lint. Fixed the blank-thought warning remaining after entering text.
- `python3 tools/verify_source.py` passed all 6 checks. Gradle unit tests passed 11 of 11; debug lint passed with 8 warnings; debug APK assembly and installation succeeded. The built APK's permission listing showed no declared permissions. These are debug-build results, not release performance measurements.
- On the phone, onboarding without protection and cancelling the initial Home-role chooser showed inactive protection. The settings screen showed the default 05:00–09:00 schedule and 20-minute delay. A synthetic thought was saved; cancelling deletion kept it and confirming deletion removed it. The updated build cleared the blank-text warning after typing. Android Back returned from the thought editor to Thoughts.
- After cancelling the initial Home-role chooser, subsequent direct requests returned to the dashboard without a visible chooser. The cause was not established; OWN does not currently report the result of the request. Android's Home settings link allowed selecting OWN, and the same link restored One UI Home.
- While OWN held the Home role, an intentional session started and marked Calculator restricted. Requesting access started the 20-minute countdown with temporary access disabled; urgent access opened Calculator, and the Home key returned to the active session. The session was ended. Countdown completion, expiry and per-app isolation were not tested.
- The physical-device checklist remains incomplete: schedule boundaries and clock changes, process death and reboot, full wait/expiry behavior, system calls and alarms, offline/backup, accessibility, visual comparison, and release performance remain unverified. No device time or network settings were changed.

## Implemented in source

- Continued the existing native launcher. Added onboarding, Home-role authorization and recovery, the reference dashboard and sunrise, local schedule and settings, and essential-app selection.
- Connected the installed-app launcher to schedule restrictions, the adjustable 20-minute default delay, per-app five-minute grants, and immediate urgent access. Added separate intentional-session selections and Morning Protection precedence.
- Added offline SQLite settings and Thoughts, Quick Capture, newest-first history by local date, and deletion confirmation. Kept Phone and alarms on the system paths and retained the cloud and device-transfer exclusions.
- Git history records the initial launcher, domain and storage work, and the MVP screens. Android verification is noted as pending in the commits.

## Verification

| Check | Result |
| --- | --- |
| `python3 tools/verify_source.py` | 6 passed. Checked the source manifest and backup rules, XML references, Gradle wrapper integrity, and two SQLite queries using host SQLite. |
| `sh -n gradlew` and `git diff --check` | Passed. |
| `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | Blocked before Gradle started. The wrapper download failed with `SocketException: Operation not permitted`. The Android SDK Platform and Build-Tools are unavailable here. The 11 Kotlin unit tests remain unrun. |
| `adb devices -l` | Blocked. ADB could not start its listener and no USB device nodes are available to this session. |
| APK, handset checks, screenshot comparison, platform backup behavior, performance | Unverified. No APK or measurements were produced. |

## USB testing attempt on December 16, 2026

- Linux sysfs exposed an interface advertising ADB. This session has no `/dev/bus/usb` and `lsusb` could not initialize libusb. Running `adb devices -l` with ADB 34.0.4 failed before device enumeration because the sandbox denied the listener on port 5037. Handset authorization, model, and Android version remain unverified.
- OpenJDK 21.0.13 and the pinned Gradle wrapper are present. SDK Platform 36, Build-Tools 36.0.0, and a cached Gradle 8.13 distribution were unavailable. The requested Gradle command again failed during the wrapper download with `SocketException: Operation not permitted`, before tests, lint, or compilation.
- All six host checks and `git diff --check` passed again. There was no APK to install. No handset actions, screenshots, interface comparisons, or performance measurements were performed. App source is unchanged.

## Resume from the computer with the phone attached

Extract the project ZIP into `~/Projects` if needed. In Android Studio’s SDK Manager, install Android SDK Platform 36, Build-Tools 36.0.0, and Platform-Tools. Enable USB debugging on the unlocked handset and accept the debugging prompt for this computer.

From a terminal on the computer with the USB cable attached, set the SDK path if Android Studio uses a different one. Run these commands with one physical handset attached.

```bash
cd ~/Projects/OWN
export ANDROID_HOME="$HOME/Android/Sdk"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
adb devices -l
adb -d shell getprop ro.product.model
adb -d shell getprop ro.build.version.release
```

ADB should report the handset as `device` before proceeding. If it reports `unauthorized`, check the unlocked phone for the USB debugging prompt. If Ubuntu reports a USB permission error, check your `plugdev` membership and the Android `udev` rules. [Android hardware-device setup](https://developer.android.com/studio/run/device)

Start the Codex CLI from that same local terminal with `codex`. Ask it to continue the physical-device testing in this file and approve host execution for the Gradle build and USB ADB commands if prompted. The build and install commands are:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb -d install -r app/build/outputs/apk/debug/app-debug.apk
```

Follow the [README.md](README.md) checklist. Capture only OWN screens with `adb -d exec-out screencap -p > own-screen.png` while the intended screen is visible. Use synthetic thoughts, avoid collecting unrelated app information, and restore the previous launcher after testing. Take measurements only after obtaining a usable build and record the build type and handset details.

## Next verification

Extract or clone the transfer package on the Android development machine. Install Platform 36, Build-Tools 36.0.0, Platform-Tools, and JDK 17 or 21, then run the build commands and handset checklist in [README.md](README.md). Begin with role adoption and recovery before testing the schedule and app grants.

The working copy is in `outputs/OWN`. The previously requested `/home/sefcurity/Projects` location remains outside this session's writable roots.
