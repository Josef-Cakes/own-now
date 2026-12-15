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

## Next verification

Extract or clone the transfer package on the Android development machine. Install Platform 36, Build-Tools 36.0.0, Platform-Tools, and JDK 17 or 21, then run the build commands and handset checklist in [README.md](README.md). Begin with role adoption and recovery before testing the schedule and app grants.

The working copy is in `outputs/OWN`. The previously requested `/home/sefcurity/Projects` location remains outside this session's writable roots.
