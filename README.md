# Airwave

A simple, fast internet radio app for Android, with full **Android Auto** support.

**[Download the latest APK](https://github.com/andreiculeva/airwave-radio/releases/latest/download/Airwave.apk)** (built automatically from `main`).

## Features

- **50,000+ stations** from [radio-browser.info](https://www.radio-browser.info), the largest open radio directory. Search by name or genre, and browse by country, language or any of thousands of tags.
- **Home**: favorites as a tidy grid and recently played stations, with a greeting for the time of day.
- **Explore**: what's popular in your country, what's trending worldwide, colorful genre shortcuts, plus every country and language.
- **Player**: big logo, colors taken from the station's logo, live song titles (ICY metadata), next/previous station, sleep timer with fade-out, share, and a link to the station's website.
- **Android Auto**
  - Browse Favorites, Recent, Popular near you, Trending, Genres and Countries right on the car screen.
  - Voice search: *"Play Radio Deejay on Airwave"*, *"Play jazz on Airwave"*.
  - **Auto-resume**: when the car connects, the station you were listening to starts playing again (switch it off in Settings).
  - Song titles and station logos on the car display, a heart button to save favorites while driving, and next/previous to flip through the list you picked from.
- **Keeps playing**
  - Reconnects automatically with back-off when the stream drops, and immediately when the network returns (tunnels, cell handovers).
  - A large buffer smooths over short dead zones.
  - Jumps back to live audio after a long pause.
  - Keeps playing in the background, and restarts from Bluetooth/headset buttons even after the app was closed.
- Change any station's logo: pick a photo, use the station website's icon or paste an image link. Logos load in many formats (PNG, JPEG, WebP, SVG, ICO) and fall back to the website icon.
- Available in English, Italian, Romanian, Spanish, French, German, Portuguese, Russian, Ukrainian, Polish, Dutch and Turkish. It follows your phone's language by default, and you can pick another in Settings.
- Add any stream URL (MP3/AAC/HLS/PLS/M3U), import and export favorites as M3U (you can import your Transistor export), and choose light, dark or Material You colors.

## Android Auto with a sideloaded APK

Android Auto hides apps that weren't installed from the Play Store until you allow them once:
Android Auto settings → tap **Version** 10 times → ⋮ menu → **Developer settings** → enable **Unknown sources**.

## Building

```
./gradlew assembleRelease
```

Every push to `main` is built by GitHub Actions. To publish a new version, raise `VERSION_NAME` in `version.properties` and add a section for it to `CHANGELOG.md`; the build then creates the release `vX.Y.Z` with those notes.
To sign with your own permanent key, add these repository secrets:
`AIRWAVE_KEYSTORE_B64` (base64 of the .jks), `AIRWAVE_KEYSTORE_PASSWORD`, `AIRWAVE_KEY_ALIAS`, `AIRWAVE_KEY_PASSWORD`.

## Tech

Kotlin, Jetpack Compose (Material 3), Media3 (ExoPlayer + MediaLibraryService), OkHttp, Coil.

## Credits & license

Airwave is based on [Transistor](https://github.com/y20k/transistor) by y20k (MIT license). Its playback model, use of radio-browser.info and playlist handling were rebuilt on Media3/Compose.
Station data comes from [radio-browser.info](https://www.radio-browser.info) (community-maintained).

MIT License, see [LICENSE](LICENSE).
