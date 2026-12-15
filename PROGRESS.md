# OWN. development checkpoint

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
