# Plys for Fire TV

Amazon Fire TV client (Fire OS 7 or newer, Android 8.0 / API 26 or newer). It is
the [Android TV app](../android-tv/README.md) built a second time: this project has
no sources of its own. `app/build.gradle.kts` points its source sets at
`../android-tv/app/src` and applies the TV app's dependencies
(`../android-tv/app/dependencies.gradle.kts`), so every change to the TV app ships
in both. The version follows the TV app's `versionName`/`versionCode`.

What differs from the TV app, all set in `app/build.gradle.kts`:

| | Android TV | Fire TV |
|---|---|---|
| Application id | `fr.plys.tv` | `fr.plys.fire` |
| Launcher label | Plys TV | Plys |
| Release asset (in-app updates) | `plys-tv.apk` | `plys-fire.apk` |
| `User-Agent` (playback history) | `Plys-TV/<version>` | `Plys-Fire/<version>` |
| Deep link scheme | `plys` | `plys-fire` |
| Launcher *Watch Next* row | published | off (`BuildConfig.WATCH_NEXT`): the Fire TV launcher has none |

The sources keep the `fr.plys.tv` namespace, so `R` and `BuildConfig` stay in that
package. The app is only distributed as an APK in the GitHub releases, not on the
Amazon Appstore.

## Build

Only Docker with Compose is required. From the repository root:

```sh
docker compose --profile android build android-build
docker compose --profile android run --rm fire-build :app:assembleDebug
docker compose --profile android run --rm fire-build :app:testDebugUnitTest :app:lintDebug
```

The `fire-build` service uses the TV app's build image and mounts `android-tv/`
read-only next to this project. Output:
`apps/fire/app/build/outputs/apk/debug/app-debug.apk`, installed as **Plys Test**
(`fr.plys.fire.debug`) with the TV app's orange **DEV** badge; it does not check
for updates.

Signed release APK, with the same key as the other apps:

```sh
./scripts/build-android-signed.sh fire
```

## Install

Allow apps from unknown sources (*Settings* > *My Fire TV* > *Developer options*),
then install with the *Downloader* app or over the network:

```sh
adb connect <fire-tv-ip>
adb install plys-fire.apk
```

In-app updates download `plys-fire.apk` from the latest release and hand it to the
system installer, which needs the same "unknown sources" permission for Plys.
