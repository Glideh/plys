# Plys for iPhone and iPad

iOS and iPadOS client of [Plys](https://github.com/Glideh/plys), the self-hosted media library. It is based on the
Android phone app (`../android/`) and offers the same features with the platform's own controls:

- the same splash screen and sign-in card; the refresh token is kept in the Keychain, on this device only;
- the same home: continue watching, next episodes, library tiles, pinned libraries and the latest additions of each
  kind, with the global search on top;
- a tab bar (home, search, movies, series, watchlist), each tab keeping its own navigation history; "Other" videos
  are opened from the home's library tiles;
- catalogs with their search, sort, library and advanced filters, loaded page by page;
- the item page with the backdrop across the top, the version, audio and subtitle choices (which teach the track
  rules shared with the other clients), seasons, episodes, cast, crew, collection and saga; titles held by several
  servers merge their versions;
- the player: HLS from the server through AVPlayer, touch controls (tap to show or hide, double tap to move 10
  seconds, draggable timeline), audio and subtitle tracks, online subtitle search, subtitle size, weight and background,
  quality and bandwidth limit with auto mode, autoplay of the next episode (prepared shortly before the end),
  progress saved on the server, the lock screen and Control Center;
- AirPlay in place of the Android app's DLNA casting: the AirPlay button of the top bar, of the item page and of the
  player sends the video to an Apple TV or an AirPlay TV, and it keeps playing while the phone is locked.

The app stays upright on a phone; the player rotates freely. On an iPad every orientation is allowed and the layouts
adapt to the width. The device announces what it decodes (H.264, HEVC and AV1 when the chip has it, up to 4K, HDR on
HDR screens), so the server copies the video instead of transcoding it whenever it can.

Requires iOS or iPadOS 17 or newer and a running Plys server. Initialize the server and create an account through the
web client first, then sign in with the server's root URL. HTTP should only be used on a trusted local network.

Not ported: the Android apps' self-update (iOS apps are installed through Xcode, TestFlight or the App Store) and
DLNA casting (iOS only lets apps reach DLNA renderers with a multicast entitlement granted by Apple; AirPlay covers
the same need).

## Build

A Mac with Xcode and [XcodeGen](https://github.com/yonaskolb/XcodeGen) (`brew install xcodegen`) is required. The
Xcode project is generated from `project.yml` and is not versioned:

```sh
cd ios
xcodegen generate
open Plys.xcodeproj
```

Pick a development team in the target's *Signing & Capabilities* to run it on a device.

## Release

Automatic IPA publication is paused unless the repository's GitHub Actions variable `ENABLE_IOS_CI` is set to `true`.
Run the [iOS workflow](../../.github/workflows/ios.yml) manually to get the unsigned `plys-ios.ipa` as a workflow artifact.
Sideloading tools (AltStore, SideStore, Sideloadly...) sign it with the user's Apple ID when installing it.
The same build by hand:

```sh
xcodebuild build -project Plys.xcodeproj -scheme Plys -configuration Release -destination 'generic/platform=iOS' \
  -derivedDataPath build CODE_SIGNING_ALLOWED=NO
mkdir -p Payload && cp -R build/Build/Products/Release-iphoneos/Plys.app Payload/
ditto -c -k --norsrc --noextattr --keepParent Payload plys-ios.ipa
```

## Tests

```sh
xcodebuild test -project Plys.xcodeproj -scheme Plys -destination 'platform=iOS Simulator,name=iPhone 17'
```

CI only runs them on a macOS runner when `ENABLE_IOS_CI` is set to `true`.

## Versioning

The app follows the Plys version: `scripts/bump.sh` writes it to `MARKETING_VERSION` in `project.yml` and derives the
build number from it (`x * 1,000,000 + y * 1,000 + z`); the release checks refuse to publish when it differs from
`VERSION`.

## Code layout

- `Plys/Data/`: API client, models, Keychain session and how titles are grouped and played across servers.
- `Plys/Logic/`: track rules, languages, bandwidth, WebVTT cues, filters and formatting, shared by the screens.
- `Plys/UI/`: the app model, navigation, theme and screens.
- `Plys/Player/`: the player, its controller and what the device decodes.
- `Plys/Resources/`: translations (`en`, `fr`, `pt-BR`, converted from the Android apps' strings, whose names they
  keep as keys), the Nunito font and the asset catalog.
- `PlysTests/`: unit tests.
