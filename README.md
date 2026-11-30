# Bhromondishari · ভ্রমন্দিশারি

Milestone 2 is the CSE489 demonstration app for Android and iOS. It connects a device-local account to the hosted course landmark catalog. You can browse the map, select a marker, and contribute a landmark with an optional photo.

## Run on Android

1. Open this directory in Android Studio with JDK 17 and Android SDK Platform 36 installed.
2. Select the **composeApp** run configuration and an Android API 26 or later device or emulator, then run.

To build a debug APK from a terminal, use `bash ./gradlew :composeApp:assembleDebug` or `.\gradlew.bat :composeApp:assembleDebug` on Windows. The APK is under `composeApp/build/outputs/apk/debug/`.

## Run on iOS

On a Mac with JDK 17 and Xcode, open `iosApp/iosApp.xcodeproj`. Select the **iosApp** scheme and an iOS 15.5 or later simulator, then run. The Xcode build phase runs Gradle to build and embed the shared framework. Swift Package Manager resolves the pinned MapLibre package.

## Demo

1. Tap **Create local account**, set a username and password, then **Sign in**. You can register and sign in while offline.
2. On **Connect course API**, enter your assigned CSE489 key. The key is entered in the app.
3. On the map, choose **Add landmark**. Enter a recognizable title, choose **Pick a pin** and tap the map, or enter coordinates and tap **Use coordinates**. A JPEG, PNG, or WebP photo up to 2 MB is optional.
4. Tap **Submit landmark**. The app reloads the catalog and opens the returned marker when it appears. Use **Refresh** if the saved marker is still pending. If the submission status is unknown, choose **Check map** to reconcile before trying again.
5. Select **Sign out**, then relaunch to see the local sign-in screen. Sign in again with the same local account.

## Verification

Run the shared tests with `bash ./gradlew :composeApp:jvmTest` or `.\gradlew.bat :composeApp:jvmTest` on Windows. The tests use local SQLite and fixture HTTP responses. The live demo uses your authorized course key.

The combined Gradle command below passed on Windows with JDK 17 and Android API 36.

```powershell
.\gradlew.bat :composeApp:jvmTest :composeApp:assembleDebug --continue --console=plain
```

| Check | Result |
| --- | --- |
| Shared tests | All 9 passed. They cover local profiles, tolerant API decoding, multipart fields and bytes, course-key isolation, and submission recovery. |
| Android build | Debug APK assembled successfully. |
| Android emulator | The debug APK registered and signed in in airplane mode, rejected a wrong password, and retained the account after sign-out and cold launch. |
| Android map with fixture course responses | The native map rendered OpenStreetMap tiles and attribution around Dhaka. The emulator selected a marker, panned, picked a pin, accepted manual coordinates, submitted a landmark, and selected the returned marker after refreshing. |
| Platform checks pending | iOS build and simulator run require macOS and Xcode. Live course verification requires an assigned CSE489 key. Android pinch zoom and the system photo-picker interaction still need a device check. |
