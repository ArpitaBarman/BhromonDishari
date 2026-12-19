# Bhromondishari · ভ্রমন্দিশারি

Bhromondishari is an Android and iOS travel guide for Bangladesh. It includes a built-in tourist catalog and connects a device-local account to the hosted CSE489 landmark catalog for contributions.

## Run on Android

1. Open this directory in Android Studio with JDK 17 and Android SDK Platform 36 installed.
2. Select the **composeApp** run configuration and an Android API 26 or later device or emulator, then run.

To build a debug APK from a terminal, use `bash ./gradlew :composeApp:assembleDebug` or `.\gradlew.bat :composeApp:assembleDebug` on Windows. The APK is under `composeApp/build/outputs/apk/debug/`.

## Run on iOS

On a Mac with JDK 17 and Xcode, open `iosApp/iosApp.xcodeproj`. Select the **iosApp** scheme and an iOS 15.5 or later simulator, then run. The Xcode build phase runs Gradle to build and embed the shared framework. Swift Package Manager resolves the pinned MapLibre package.

## Tourist guide

1. Tap **Tourist spots** from the sign-in screen or the course map. The 67 built-in spots cover all eight divisions and can be browsed offline in the list.
2. Search in English or Bangla, filter by category, or tap **Map** to browse pins. Tap **Near me** and grant foreground location permission to sort by straight-line distance. To use another area, pan the map and tap **Use map center**.
3. Open a spot, tap **Get directions**, and choose driving, walking, or public transit. Google Maps uses the device location when available and lets the traveler enter a starting point. For boat destinations such as Karamjal and Ratargul, the details show where to change transport.

Attraction references include the [Bangladesh Tourism Board](https://beautifulbangladesh.gov.bd/), [UNESCO World Heritage Centre](https://whc.unesco.org/en/statesparties/bd), and [OpenStreetMap](https://www.openstreetmap.org/copyright). Directions use [Google Maps URLs](https://developers.google.com/maps/documentation/urls/get-started).

## Course demo

1. Tap **Create local account**, set a username and password, then **Sign in**. You can register and sign in while offline.
2. On **Connect course API**, enter your assigned CSE489 key. The key is entered in the app.
3. On the map, choose **Add landmark**. Enter a recognizable title, choose **Pick a pin** and tap the map, or enter coordinates and tap **Use coordinates**. A JPEG, PNG, or WebP photo up to 2 MB is optional.
4. Tap **Submit landmark**. The app reloads the catalog and opens the returned marker when it appears. Use **Refresh** if the saved marker is still pending. If the submission status is unknown, choose **Check map** to reconcile before trying again.
5. Select **Sign out**, then relaunch to see the local sign-in screen. Sign in again with the same local account.

## Verification

Run the shared tests with `bash ./gradlew :composeApp:jvmTest` or `.\gradlew.bat :composeApp:jvmTest` on Windows. The tests cover the bundled catalog, search, nearby ordering, directions URLs, local SQLite, and fixture HTTP responses. The live course demo uses your authorized key.

Use this command to run the shared tests and assemble the Android APK together.

```powershell
.\gradlew.bat :composeApp:jvmTest :composeApp:assembleDebug --continue --console=plain
```

| Check | Result |
| --- | --- |
| Shared tests | All 13 passed. They cover the tourist guide and course workflows including local profiles, API decoding, and submission recovery. |
| Android build | Debug APK assembled successfully. |
| Android tourist guide | The emulator browsed the catalog offline, searched and filtered destinations, used a map pin, sorted from a simulated current location, switched to map-center sorting after denying location access, and opened Google Maps at Karamjal's boat departure point. |
| Android emulator | The debug APK registered and signed in in airplane mode, rejected a wrong password, and retained the account after sign-out and cold launch. |
| Android map with fixture course responses | The native map rendered OpenStreetMap tiles and attribution around Dhaka. The emulator selected a marker, panned, picked a pin, accepted manual coordinates, submitted a landmark, and selected the returned marker after refreshing. |
| iOS shared code | `:composeApp:compileKotlinIosSimulatorArm64` passed. The Swift host build and simulator run require macOS and Xcode. |
| Course checks pending | Live course verification requires an assigned CSE489 key. Android pinch zoom and the system photo-picker interaction still need a device check. |
