# OWN. phase one

## Source ready for build verification

- Created a single native Android module with Kotlin, XML Views, the supplied wordmark icon artwork and colors, and a checksum-pinned Gradle 8.13 wrapper. Android 10 is the minimum, and Android 16 is the build target.
- Added the Home-role request, role status on return, access to Android's Home settings, a current-user app list, and handoffs to the system dialer and alarm list. The setup screen states the launcher limitations and reports protection as inactive during this phase.
- Configured cloud backup and device-transfer exclusions for the private storage locations the MVP will use. The source manifest declares no permissions. Storage, schedule and protection rules, the approved morning dashboard, sessions, and Thoughts are later milestones.

## Verified here

- Verified the Gradle wrapper JAR against Gradle's published SHA-256 and started the wrapper. The distribution download failed with `SocketException: Operation not permitted` before Gradle ran.
- Static checks passed for the XML and resource references, Home and launcher intent filters, backup exclusion rules, and the source manifest's lack of permissions.
- Initialized a local Git repository. The first milestone remains uncommitted pending the Android build and device checks.

## Blockers

- `/home/sefcurity/Projects` is read-only to this session. The checkout is staged in the chat workspace under `outputs/OWN`.
- The Android SDK platform and build tools are absent. Dependency downloads are blocked, and ADB cannot start its server. No APK, device result, or performance measurement is available. Backup and transfer behavior remains unverified on devices.

## Next step on the Android development machine

Open the project at `/home/sefcurity/Projects/OWN`. Use JDK 17 or 21 and install **Android SDK Platform 36**, **Android SDK Build-Tools 36.0.0**, and **Android SDK Platform-Tools** in Android Studio's SDK Manager. Connect a personal Android 10 or newer handset with USB debugging enabled, accept its debugging prompt, then run these commands from the project folder.

```bash
./gradlew :app:lintDebug :app:assembleDebug
adb devices -l
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Install after ADB lists one authorized physical device. With multiple devices, select the handset explicitly with `adb -s <serial> install -r ...`.

1. Launch OWN from the existing Home app. Decline the role first and verify that protection reads inactive and the app list is still usable.
2. Choose OWN as Home. Open another installed app from the list and use the Android Home gesture or button to return to OWN. Confirm Android Back and Recents still work.
3. Open Phone and check access to the system dialer and the Android lock-screen emergency entry point separately. Use an ordinary call for call testing. Open System alarms, confirm that an existing test alarm is visible and rings, and verify the app leaves Wi-Fi, Bluetooth, and mobile data usable.
4. Use **Choose another Home app** to restore the previous launcher. Reopen OWN from it and confirm that OWN reports the lost role and offers to set it again.
5. Record the phone model, Android version, launcher, navigation mode, and results. Commit the milestone after it builds and these checks pass, then begin the approved morning flow.

Official setup reference. [Install and manage Android SDK packages](https://developer.android.com/studio/intro/update#sdk-manager) and [run on a hardware device](https://developer.android.com/studio/run/device).
