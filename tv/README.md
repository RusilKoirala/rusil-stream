# Rusil Stream for Android TV

The TV app, written in Kotlin with Jetpack Compose. It runs on Android TV, Google TV and Android phones (Android 7 and up).

## What it does

- **Sign in with a QR code.** Scan it with a phone, sign in on the website, and pick a profile on the TV. The app needs an account.
- **Sync.** Watchlist, Continue Watching and recent searches match the website, both ways. It also starts without internet once signed in.
- **Browse.** Banners, posters, details, seasons, cast and trailers from TMDB.
- **Play.** Seven free films, such as *Sintel* and *His Girl Friday* (the list is in `Data.kt`), streamed by torrent or from their official host, and your own video files. Other titles have information and trailers only.

## Build

You need the Android SDK (platform 36) and JDK 21.

1. Create `local.properties` with your SDK path and your own free [TMDB key](https://www.themoviedb.org/settings/api). Git ignores this file.

   ```properties
   sdk.dir=/path/to/Android/sdk
   TMDB_API_KEY=your_key
   ```

   The key ends up inside the APK, so do not share an APK built with yours. You can also leave it out and type it in the app's Settings.

2. Build and install:

   ```sh
   ./gradlew assembleRelease
   adb install -r app/build/outputs/apk/release/app-armeabi-v7a-release.apk   # most TVs
   adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk     # phones and 64-bit TVs
   ```

To test against another server, add `-Psite=http://localhost:3000`. Add `-Psuffix=.test` to install that build next to the normal app.

## Website side

Linking uses `web-app/app/link-device` and `web-app/app/api/device-auth`.

This product uses the TMDB API but is not endorsed or certified by TMDB. The font is [Inter](https://rsms.me/inter/), under the licence in `app/src/main/assets/Inter-LICENSE.txt`.
