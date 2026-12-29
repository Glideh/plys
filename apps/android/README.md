# Plys for Android

Android phone client of [Plys](https://github.com/Glideh/plys), the self-hosted media library. It is based on the
Plys Android TV app (`../android-tv/`) and offers the same features, laid out for a touch screen:

- the same custom splash screen and sign-in card;
- the same home page: continue watching, next up, library tiles (two per line on a phone), pinned libraries and the
  latest additions of each kind, with the global search on top;
- a catalog grid that keeps cards readable on small screens: as many columns of at least 100 dp as fit, two at least;
- responsive filters: the search takes the whole width, the filters, sort and library buttons scroll sideways, and
  the filters dialog shows one criterion per line on a narrow screen;
- the item page with the backdrop across the top of the screen; the poster thumbnail only shows on wide screens;
- the Media3 player with touch controls (tap to show or hide, double tap to move 10 seconds, draggable timeline);
- casting to the DLNA/UPnP renderers (Samsung TVs, NovaCast and other renderer apps) and Google Cast devices
  (Chromecast, Google TV, Android TV with Cast built in) of the local network: the cast button of the top bar and of
  the item page lists them together, Google Cast devices first, each with its protocol, and while one is picked,
  every video started plays on it with the phone as its remote. The receiver gets an H.264/AAC stream of at most 1080p
  and plays it from the server, so it must reach the server's address: HLS for Google Cast, one continuous MPEG-TS
  stream with stereo audio for DLNA renderers, since TVs such as Samsung's do not play HLS. Renderers announcing audio
  formats only, such as amplifiers, are not listed. Text subtitles are not shown on the receiver, image subtitles are
  burned in. Google Cast uses Google's Default Media Receiver (no Plys app on the TV, but Google
  Play services on the phone); it cannot decode 5.1 AAC, so the app asks for stereo audio (`maxAudioChannels`), and
  the server must allow the receiver's origin through CORS: casting to Google Cast needs a server with both changes.

The app stays in portrait for now; the player rotates freely. The orientation is decided in one place
(`app/src/main/java/fr/plys/mobile/ui/Orientation.kt`) and the layouts adapt to their width, so landscape can be
enabled later. Navigation uses a bottom bar (home, search, movies, series, watchlist); "Other" videos are opened
from the home's library tiles. Sign out, the versions and an available update are in the menu opened by the user's avatar, in the top bar.

Requires Android 8.0 (API 26) or newer and a running Plys server. Initialize the server and create an account
through the web client first, then sign in with the server's root URL. HTTP should only be used on a trusted local
network.

## Build

Only Docker with Compose is required. From the repository root, with the `UID`/`GID` of `.env`:

```sh
docker compose --profile android build android-build
docker compose --profile android run --rm android-mobile-build :app:assembleDebug
```

Output: `apps/android/app/build/outputs/apk/debug/app-debug.apk`. The debug APK installs as **Plys Test**
(`fr.plys.mobile.debug`), next to the release application (`fr.plys.mobile`), and does not check for app updates.

The `android-mobile-build` service uses the same image as the TV app's `android-build` (JDK 17, Gradle 8.11.1 and
SDK 35, Linux/amd64; ARM hosts need Docker's amd64 emulation) and shares its Gradle cache. For native builds, use
the same tool versions and set `ANDROID_HOME` or `sdk.dir` in `local.properties`. No Gradle wrapper is included.

## Tests

```sh
docker compose --profile android run --rm android-mobile-build :app:testDebugUnitTest :app:lintDebug
```

CI runs the unit tests and lint of the debug and release variants, next to the TV app's.

## Updates

Release builds read the latest GitHub release of `Glideh/plys` (`plys.updateRepo` Gradle property) and offer its
`plys-mobile.apk` from the top bar's menu; the same release holds the TV app's `plys-tv.apk`. Android only accepts an
update signed with the installed app's key: both apps are signed with the same pinned keystore.

The app was first released on its own, as 0.1.x from the former `Glideh/plys-android` repository. Those installations
look for updates there, so they move to the Plys releases by installing `plys-mobile.apk` once by hand; the version
code is higher, so it installs over them and keeps their data.

## Signed build

From the repository root:

```sh
PLYS_KEYSTORE_FILE=path/to/release.keystore ./scripts/build-android-signed.sh mobile
```

The keystore defaults to `apps/android/release.keystore` (ignored by git). The key alias and passwords are read from
`PLYS_KEY_ALIAS`, `PLYS_KEYSTORE_PASSWORD` and `PLYS_KEY_PASSWORD`, or asked for. Output:
`apps/android/app/build/outputs/apk/release/app-release.apk`.

## Versioning and release

The app follows the Plys version: `scripts/bump.sh` writes it to `appVersion` in `app/build.gradle.kts`, which derives
the version code from it (`x * 1,000,000 + y * 1,000 + z`), and the release checks refuse to publish when it differs
from `VERSION`. The Release workflow builds the signed APK and attaches it to the GitHub release as
`plys-mobile.apk` (see the [development guide](../../docs/development.md#releasing)).

## Code layout

- `app/src/main/java/fr/plys/mobile/data/`: API client, models, sessions and pagination (shared with the TV app).
- `app/src/main/java/fr/plys/mobile/ui/`: screens, view models, theme, navigation and playback.
- `app/src/main/res/`: translations (`en`, `fr`, `pt-BR`), fonts and Android resources.
- `app/src/test/`: unit tests.
