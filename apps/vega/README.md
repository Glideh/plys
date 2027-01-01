# Plys for Vega OS

Client for the Amazon Fire TV devices that run Vega OS, which cannot install Android apps. Fire OS devices use the
[Fire TV app](../fire/README.md). Built with React Native and Amazon's Vega SDK.

**Status:** sign-in, browsing and basic playback. The app signs in to a server with a password or a phone, shows the home
rows, the catalogs and the page of a title, down to the episodes, plays it with a choice of audio and subtitles, saves the
position and goes on with the next episode. It searches titles, filters the catalogs and lists the watchlist. It runs on
Amazon's simulator but has not been tested on a device.

## Build

Only Docker with Compose is required, on an x86-64 machine. From the repository root:

```sh
docker compose --profile vega build vega-build
docker compose --profile vega run --rm vega-build npm ci
docker compose --profile vega run --rm vega-build npm test
docker compose --profile vega run --rm vega-build npm run typecheck
docker compose --profile vega run --rm vega-build npm run lint
docker compose --profile vega run --rm vega-build npm run build:release
```

The first `build:*` downloads the Vega SDK into the `plys-vega-sdk` volume (about 7 GB, several minutes). Tests, type
checks and lint do not need it. The SDK version is pinned in `vega-sdk-requirements.json`. Amazon's telemetry is turned
off in the image.

The SDK is covered by Amazon's [Program Materials License Agreement](https://developer.amazon.com/support/legal/pml):
do not publish an image or a volume that contains it.

The Tests workflow runs the same checks and builds the packages (`vega-vpkg` artifact of the run).

Output, one package per architecture:

| Architecture | Package |
|---|---|
| armv7 | `build/armv7-release/plys-vega_armv7.vpkg` |
| aarch64 | `build/aarch64-release/plys-vega_aarch64.vpkg` |
| x86_64 | `build/x86_64-release/plys-vega_x86_64.vpkg` |

## Fonts and icons

`assets/` is packaged as is. Vega finds a font by its family, which must also be the name of its file.

- `Nunito*.ttf`: the font of the other clients (SIL Open Font License 1.1), cut into one file per face by
  `scripts/nunito.py`, because Vega neither picks a weight in a variable font nor slants the text.
- `Material Icons Outlined.otf`: the icons of the Android TV app, from
  [google/material-design-icons](https://github.com/google/material-design-icons) (Apache License 2.0). To use another
  icon, add its code to `src/ui/Icon.tsx`.

## Intro

`scripts/splash.py` draws the intro of the Android TV app as a picture. The system shows it while the app loads
(`assets/raw/SplashScreenImages.zip`), then the app itself until the session is restored (`src/images/splash.png`). The
simulator shows a black screen in place of the first one.

## Background

`scripts/background.py` draws the radial glow and the watermark of the other clients as a picture
(`src/images/background.png`), shown by `App` behind every screen.

## Simulator

The Vega Virtual Device runs in a container, on Linux with KVM. It has no window: take screenshots to see the app.

```sh
export KVM_GID=$(stat -c %g /dev/kvm)
docker compose --profile vega-test up -d --wait --no-deps vega-emulator
docker compose exec vega-emulator vega run-app build/x86_64-release/plys-vega_x86_64.vpkg fr.plys.vega.main -d VirtualDevice
docker compose exec -T vega-emulator vega-screenshot > screenshot.png
docker compose --profile vega-test down vega-emulator
```

Drive it with `inputd-cli`, for example:

```sh
docker compose exec -T vega-emulator vega exec vda shell "inputd-cli button_press KEY_DOWN"
docker compose exec -T vega-emulator vega exec vda shell "inputd-cli send_text 'http://192.168.1.10:8080'"
```

The simulator does not resolve the names of Compose services: use the IP address of the API.

It does not reproduce the hardware decoders, the performance or the remote of a Fire TV.

## Navigation

`Browser` keeps a stack of screens. Covered screens stay mounted but hidden, so Back finds the same scroll position.
`Focusable` records the element focused last on its screen, and `ScreenHost` gives it the focus back: every element
reached with the remote must use it. From the content, Left always enters the menu on the current section, never on
"Sign out".

## Session

Several accounts can stay signed in, on the same server or on different ones. The entry with the avatar, above "Sign out" in
the menu, opens their list (`AccountList`), to switch, add one or sign out of any of them. It is also shown after signing out
when other accounts remain. `PlysApi` holds the accounts and writes them after each change. The server revokes a session whose
refresh token is used twice: a token renewed for an account that the user has just left is saved too.

`modules/vault/` is a native module (C++ TurboModule) that keeps one secret, the server address and the refresh token of each
account, with the name shown in the list:

- an AES-256-GCM key, not exportable, is generated in the KeyVault of the device;
- the encrypted secret is in the private storage of the app, `/data/session.bin`, replaced atomically;
- signing out of the last account deletes the file, then the key.

When the KeyVault fails, `VaultSessionStore` keeps the accounts in memory until the app closes, and logs `The session is not
saved` with the step that failed. The token is never written unencrypted.

**The KeyVault itself has never run.** In the simulator of SDK 2.0.15159, Amazon's `libcrypto_component_keyvault.so` cannot be
loaded: its 42 `cxxbridge1$kv_*` symbols are undefined and no library of the image provides them. The simulator therefore
always takes the memory path, and asks to sign in at each start. The rest of the module was checked there with a
throwaway build that used the software cipher of the system, which has the same interface, and a fixed key: the session
survived a restart of the app. Check on a Fire TV that the session survives a restart of the
app, then of the device, before a release.

`build:release` compiles the module before the app. To compile it alone: `npm run build:vault:release`.

## Plain HTTP servers

`manifest.toml` allows unencrypted HTTP to any host, because self-hosted servers are often reached that way on a local
network. Without that policy, the native player ignores `http://` URLs without reporting an error.

## Search

`SearchScreen` asks for the titles of every kind while the user types, from 3 characters, on the user's server and its
paired servers. When a kind has more than 20 matches, the end of its row opens them all in `CatalogScreen`. Past searches
are not kept, unlike in the Android TV app.

The search key of the on-screen keyboard should move to the first match. This is untested: the simulator shows no keyboard,
and OK on the remote only starts or ends the typing. Down reaches the matches in any case.

## Paired servers

The titles of the paired servers are listed with those of the user's own server. The app asks a paired server directly for
the page, the images and the stream of what it holds, with a short-lived token given by the user's server: the TV must
reach its public address.

`Catalog.title` opens a title on the user's own server when it has it. When that copy cannot be played, the first one that
can is shown instead. The position and the watched state belong to each copy, the watchlist to the title.

## Choices of a page

Like in the Android TV app, the page of a title shows the version, the audio and the subtitles that will play, and OK opens
the choices of a line (`PlaybackChoices`, `ChoiceDialog`). The version is always shown with its server:

- a movie offers the versions of all the servers that hold it, the heaviest first. The page appears first, then the other
  servers are asked for theirs; the ones that do not answer are left out;
- an episode offers the versions of the server that its page comes from, like in the other apps;
- a series or a season plays its next episode: its page offers the versions of that episode, then the other servers, which
  switch the whole series.

The version selected first (`defaultVersion`) follows the same rule in every app: the one being watched, otherwise the
heaviest that needs no video conversion, on the user's own server before the others, otherwise the heaviest. When the
other servers of a movie answer, the page may therefore move to one of their copies, unless the user already did something.

## Playback

Left and right move by 10 seconds, rewind and fast forward by a minute; presses add up into one seek. OK and the play key
pause: Vega sends the same `play` event for the play, the pause and the play/pause keys. Down or Menu opens the choice of the
tracks and the next episode.

At the end of an episode, the next one starts at once when the user turned "Autoplay" on, in this app or another one;
otherwise its page comes back. `PlayerScreen` is replaced by a new one, and Back then opens the page of the episode being
played, or returns to the series or the season when the playback was started there. The next episode is not loaded ahead, unlike in the Android TV app: a few seconds pass between the two.

- `PlaybackController` opens the sessions of the server, saves the position (every 10 seconds, on pause and on leaving) and
  opens the stream again when it breaks, at most 3 times a minute. It also does so when the player stops for 10 seconds
  with the next pictures loaded, which was seen once in the simulator, after a pause; the cause is unknown.
- `feed` loads the playlist and its segments: 30 seconds ahead of the picture, and 30 to 40 behind it.
- `VegaEngine` is the only file that talks to Amazon's player.

- `tracks` chooses the tracks a title opens with, like the other apps: those saved with the position, otherwise the rules
  learnt from the user, which the server shares between devices. Picking a track teaches a rule.
- `subtitles` loads the text subtitles as WebVTT, again every 10 seconds while the server writes them, and `Subtitles` draws
  them over the video. The server draws image subtitles (PGS, VobSub) on the video itself.

The app announces H.264, stereo AAC, no HDR and 1080p; the server converts everything else. Subtitles have the default look
of the Android TV app. Their style cannot be changed, and searching them online is left to the other
apps; those already downloaded are offered.

Do not add `com.amazon.media.playersession.service` to `manifest.toml`: with it, Amazon's library also obeys the media keys
by itself, so that each press acts twice (a pause is cancelled, a seek leaves the loaded part of the stream). Without it,
Alexa and the Fire TV phone app cannot control the playback; that needs Vega Media Controls.

Plys streams must go through Media Source Extensions (MSE), not through the player's `src`. Tested on the simulator (SDK
2.0.15159, `@amazon-devices/react-native-w3cmedia` 2.3.5) with a copied H.264/AAC stream started at a non-zero position:

| | Playlist URL in `src` | MSE |
|---|---|---|
| Start | 30 s too late: the `EVENT` playlist is taken for a live stream | at the start of the stream |
| Seek | ignored, although `seeked` is fired | works |
| Buffered and seekable ranges | unknown | known |

To check on a Fire TV:

- **Home during a pause.** Vega kills an app that still holds a player 0.3 seconds after it leaves the screen. In the
  simulator a paused decoder sometimes takes longer to stop (about one time in four): the app then starts again from its
  first screen. The position is not lost, it is saved on pause. Home while a video plays works: the app comes back paused, at the
  same position.
- The memory of the player, with high bitrate files. In the simulator it drops what was played above 100 MB.
- The names of the keys sent by a real remote.
