# Plys TV

Android TV / Google TV client built with Kotlin, Compose for TV, Paging 3 and
Media3. Requires Android 8.0 (API 26) or newer and a running [Plys server](../../README.md).
The API contract is documented in [OpenAPI](../../docs/openapi.yaml).

On the home screen, the neutral **All libraries** tile follows the Movies, TV
shows and Other tiles and displays the number of libraries you can access on
your server. You can pin or unpin each one there or use the pin switch on its
tile on the web home. Pinned libraries appear as shortcuts below the Movies, TV
shows and Other tiles. The same account sees them on every device when it
reloads the home or library list.

## Build

Only Docker with Compose is required. From the repository root:

```sh
#docker compose --profile android build android-build
docker compose --profile android run --rm android-build :app:assembleDebug
```

Output: `apps/android-tv/app/build/outputs/apk/debug/app-debug.apk`.
The debug APK installs as **Plys TV Test** (`fr.plys.tv.debug`), separately from
the release application (`fr.plys.tv`). It has its own local data and does not
check for app updates. Its launcher banner and icon carry an orange **DEV** badge
(resources overridden in `app/src/debug/res`) and its version name ends with `-dev`,
shown after the server version above "Sign out" in the side menu. Playback and watch history remain shared when both apps
use the same server account.

The image includes JDK 17, Gradle 8.11.1 and SDK 35. Build files use the host
UID/GID from `.env`. Gradle caches and the debug signing key persist in Docker
volumes; keep them to preserve signed updates and installed sessions. The build
image uses Linux/amd64; ARM hosts need Docker's amd64 emulation. This does not
restrict the architectures supported by the APK.

For native builds, use the same tool versions, SDK build-tools 35.0.0 and set
`ANDROID_HOME` or `sdk.dir` in `local.properties`. No Gradle wrapper is included.

### Signed APK

From the repository root, place the signing keystore at
`apps/android-tv/release.keystore` and run:

```sh
./scripts/build-android-signed.sh
```

The command prompts for the key alias and both passwords without echoing the
passwords. For non-interactive use, set `PLYS_KEY_ALIAS`,
`PLYS_KEYSTORE_PASSWORD` and `PLYS_KEY_PASSWORD` in the environment. Set
`PLYS_KEYSTORE_FILE` to use a different local keystore path. Never commit the
keystore or credentials.

This builds the same non-debuggable **release variant** as the release
workflow, signed with the specified key, at
`apps/android-tv/app/build/outputs/apk/release/app-release.apk`. To update an
existing installation, use the same keystore and key as the installed APK,
including APKs from earlier releases built with the debug variant. Android
does not allow installing a lower version code over a newer version.

## Tests

```sh
docker compose --profile android run --rm android-build :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
# Optional headless TV emulator (Linux x86_64 with /dev/kvm):
docker compose --profile android-test build android-build android-emulator
docker compose --profile android-test run --rm android-test
docker compose --profile android-test stop android-emulator
```

`android-test` starts the emulator and waits for Android to boot. No ADB ports are
published; the profiles do not affect a normal `docker compose up`. Existing
volumes from earlier standalone builds are reused (Compose may warn that it did
not create them). Do not run builds and instrumented tests concurrently on the same checkout.

Instrumented tests use fixture data. Also check real-media playback, resume and
background/foreground transitions on the target device.

Returning from a detail page with the remote's Back button restores the home
screen's vertical scroll, each row's horizontal scroll and the focused card.
Refreshing the home data on return does not reset this navigation state.
The watchlist does the same with its scroll and focused card; if that title was
removed from its page, its neighbour gets the focus.

## Run on a TV

Enable ADB debugging on the device, then run from the repository root:

```sh
./scripts/install-android.sh DEVICE_IP:5555
```

The script uses ADB inside the Android build container and installs Plys TV Test
by default. Accept its ADB key on the TV within 60 seconds when prompted. For a
USB device, pass its serial or omit it when only one device is connected; Docker must
have access to the host's USB devices. Use `--release` before the device identifier
to build and install the signed release variant. Updating an existing installation
requires the same signing key.

For **Wireless debugging** with a pairing code, first select **Pair device with
pairing code** on the TV and leave that dialog open. Run the following command
with the address and pairing port shown in that dialog, then enter the code
locally when ADB asks for it:

```sh
docker compose --profile android run --rm \
  --user "$(id -u):$(id -g)" -e HOME=/root \
  --entrypoint adb android-build pair DEVICE_IP:PAIRING_PORT
```

This uses the installer's persistent ADB key. Next, run
`./scripts/install-android.sh DEVICE_IP:CONNECTION_PORT` with the address and
port on the main **Wireless debugging** screen, not the pairing dialog's port.
The connection port can change when wireless debugging is restarted. This mode
uses the pairing code rather than the legacy ADB authorization prompt.

The initial ADB connection is limited to 30 seconds, followed by up to 60 seconds
to wait for an authorized device. If the connection fails, check the current
port, pairing and network reachability before retrying. Compose warnings about
existing Android cache volumes do not prevent an ADB connection.

Initialize the server and create an account through the web client first. Sign in
on the TV with the server's root URL. After entering the URL, choose **Phone** to
sign in by scanning a QR code instead of typing your credentials on the TV.

Several accounts can stay signed in, on the same server or on different ones. The
entry with your avatar, above "Sign out" in the side menu, opens the accounts of
the device: switch to another one, add one or sign out of any of them. The app
starts with the account used last. After signing out, it asks which of the
remaining accounts to use. Each account has its own search history on the
device. Accounts are not protected from one another on the TV:
anyone using it can switch without a password.

For the development API, use
`http://<LAN-IP>:8080` on a TV or `http://10.0.2.2:8080` on the Android emulator.
`localhost` refers to the device itself. Use HTTP only on a trusted local network;
HTTPS certificates must be trusted by Android.

## Playback

When autoplay is enabled, the next episode starts immediately at the end of the
current one, without a countdown, as in the web player. When disabled, playback
stops at the end and the next episode remains available through the player controls.
On Android TV, automatic transitions keep the controls hidden, including while
the next episode loads; playback errors still reveal the controls.

On Android TV, the player targets a refill below 50 seconds, including after a
pause, with a 60-second upper target. Time takes precedence over Media3's default
byte target, within a memory budget of one third of the app heap, capped at
128 MiB. High-bitrate titles may therefore buffer less than 50 seconds; loading
resumes as soon as playback frees memory, without waiting for an empty buffer.
Once 50 seconds are buffered (or the rest of the title is fully
buffered), autoplay can prepare 15 seconds of the next episode, from its resume
position, with the account's audio and subtitle preferences.

Prefetching yields between segments whenever the current buffer falls below
that threshold. It uses a disk cache limited to 256 MiB and no second decoder;
the same server session and cached segments are reused when advancing.
Disabling autoplay, seeking, changing tracks or leaving the player cancels the
preparation. A failed prefetch is logged and leaves the normal next-episode
action available. Preparation uses an additional server session and can be
refused when the server's video-transcoding limit is reached.

While the player stays in the foreground, it refreshes the current and prepared
sessions every 30 seconds, including while paused, so they do not expire after
five minutes without stream requests. Backgrounding the app still stops its
sessions.

### HDR Playback

On SDR displays, Android 12 and newer can request HDR-to-SDR tone mapping from the
selected hardware decoder for HEVC or AV1 PQ/HLG video. If the decoder rejects the
request or fails, playback retries with server-side tone mapping. Devices on older
Android versions use the server unless their specific software build has been tested.
The server must provide the video's color transfer for local tone mapping to be tried.

## Updates

The app reads the latest GitHub release at launch and then once a day while it
runs (with the release's ETag, so an unchanged release costs nothing). A newer
version shows an entry above the versions in the side rail: selecting it downloads
the release's `plys-tv.apk` (the same release also holds the phone app's
`plys-mobile.apk`) and opens the system installer. Android asks once to allow Plys to
install unknown apps.

Android only accepts an update signed with the installed app's key. Release APKs
are signed with the keystore pinned in the `release` environment of the
repository (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`). Ordinary local debug builds keep
their own debug key; use the signed APK command above with the matching
keystore and credentials to build an update-compatible APK. An app installed
from a build signed with another key must be uninstalled and reinstalled by
hand once.

## Code Layout

- `app/src/main/java/fr/plys/tv/data/`: API client, models, sessions and pagination.
- `app/src/main/java/fr/plys/tv/ui/`: screens, view models, theme and playback.
- `app/src/main/res/`: translations, fonts and Android resources.
- `app/src/test/` and `app/src/androidTest/`: unit and instrumented tests.
