# Developing Plys

This page is for contributors and maintainers. To install Plys, see the [README](../README.md).

## Development setup

Only Docker (with Compose) is required on the host.

> **Warning:** The development setup has no hardening. Run it only on a trusted local network, never exposed to the internet.

```sh
cp .env.example .env   # set UID/GID to `id -u` / `id -g` if they are not 1000
cp compose.override.example.yaml compose.override.yaml   # list the media folders, mounted read-only under /media
docker compose up
```

- Front-end: http://localhost:5173 (hot reload, proxies `/api` to the API)
- API: http://localhost:8080 (hot reload with air, migrations applied at startup)
- PostgreSQL: `localhost:5432`

The Go module and the development Compose project still use the old internal name `toto` (`toto-dev`, database and user `toto`).

### Everyday commands

```sh
docker compose exec api go test ./...         # API unit + integration tests (uses the toto_test database)
docker compose exec api go test ./internal/api -run TestCatalogBrowsing   # a single test
docker compose exec api go vet ./...
docker compose exec api go run ./cmd/server reset-password admin   # set a new password for a local account
docker compose run --rm sqlc generate          # after editing api/db/queries or api/db/migrations
docker compose exec web npm test               # front-end tests
docker compose exec web npm run typecheck
docker compose exec web npm install <package>  # add a front-end dependency
```

### Test database

API tests that need PostgreSQL run in their own schema of the `toto_test` database, named by `TEST_DATABASE_URL`, and are skipped when it is unset (`TESTDB_REQUIRED=1` makes them fail instead, as in CI). A fresh `db-data` volume creates `toto_test` through `docker/postgres/init`; on an older volume, create it once with `docker compose exec db createdb -U toto toto_test`.

### Android TV and phone

Android tooling is optional and does not start with `docker compose up`. Both apps use the same build image; `android-build` builds the TV app (`apps/android-tv/`) and `android-mobile-build` the phone app (`apps/android/`):

```sh
docker compose --profile android build android-build
docker compose --profile android run --rm android-build :app:assembleDebug
docker compose --profile android run --rm android-mobile-build :app:assembleDebug
./scripts/build-android-signed.sh [tv|mobile]  # release APK signed with the specified keystore (same key for both apps)
docker compose --profile android run --rm android-build :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
docker compose --profile android run --rm android-mobile-build :app:testDebugUnitTest :app:testReleaseUnitTest :app:lintDebug :app:lintRelease
```

See the [Android TV README](../apps/android-tv/README.md) for the emulator, installing on a TV and signing, and the [Android phone README](../apps/android/README.md).

### Vega OS

The Fire TV app for Vega OS (`apps/vega/`) is built in Docker, on an x86-64 machine. Tests, type checks and lint do not need Amazon's SDK; the first build downloads it (about 7 GB):

```sh
docker compose --profile vega build vega-build
docker compose --profile vega run --rm vega-build npm ci
docker compose --profile vega run --rm vega-build npm test
docker compose --profile vega run --rm vega-build npm run typecheck
docker compose --profile vega run --rm vega-build npm run lint
docker compose --profile vega run --rm vega-build npm run build:release
```

See the [Vega OS README](../apps/vega/README.md) for the simulator.

### iOS

The iPhone and iPad app (`apps/ios/`) needs a Mac with Xcode and [XcodeGen](https://github.com/yonaskolb/XcodeGen); it is not built in Docker. The Xcode project is generated from `apps/ios/project.yml` and is not versioned:

```sh
cd apps/ios && xcodegen generate
xcodebuild test -project Plys.xcodeproj -scheme Plys -destination 'platform=iOS Simulator,name=iPhone 17'
```

See the [iOS README](../apps/ios/README.md).

### Website

The presentation site (`website/`, https://plys.app) is generated without dependencies by `website/build.mjs`, which reads `VERSION`, `docker/compose.minimal.yaml` and the icons of `apps/web/public`:

```sh
docker compose --profile website up website                     # preview on http://localhost:5180
docker compose --profile website run --rm website node --test   # tests
```

Texts are in `website/src/i18n` (`en`, `fr`, `pt-BR`). See the [website README](../website/README.md).

### Federation

`docker compose -f docker/compose.peer.yaml up -d` starts a second, independent instance on the same machine (front-end :5175, API :8081) to test server pairing.

Who a client asks depends on what it needs:

- **Lists** come from the user's own server, which asks its peers, then merges, sorts and groups the answers: catalog, filters, search, home rails and watchlist.
- **A title** is read from the server holding it, with a federated token (`POST /me/federation-token`): item page, images, progress, watched state, subtitles, playback and downloads.

The URLs a server returns for its own items are relative to it. When an item is read from a peer, resolve them against that peer's address, images included. In merged lists, the user's server has already made the image URLs of the peers absolute. Each merged entry names its server in `source` or `sources`: links to the item page and the player must carry it.

## Layout

- `api/`: Go API (chi, pgx, sqlc, goose, ffmpeg). Migrations in `api/db/migrations`, SQL queries in `api/db/queries`; `api/internal/store` is generated by sqlc.
- `apps/`: the client apps.
- `apps/web/`: Vue 3, Vite, TypeScript, Pinia, Tailwind and vue-i18n. Translations in `apps/web/src/i18n` (`en`, `fr`, `pt-BR`).
- `apps/android-tv/`: Android TV client (Kotlin, Compose for TV, Media3).
- `apps/fire/`: Fire TV client, built from the Android TV app's sources.
- `apps/vega/`: Vega OS (Fire TV) client, a skeleton for now (React Native, Amazon's Vega SDK). See its [README](../apps/vega/README.md) to build it.
- `apps/android/`: Android phone client (Kotlin, Compose, Media3, Google Cast and DLNA casting), based on the TV app.
- `apps/ios/`: iPhone and iPad client (Swift, SwiftUI, AVFoundation, AirPlay), based on the Android phone app.
- `website/`: the presentation site published at https://plys.app, in English, French and Brazilian Portuguese.
- `docs/openapi.yaml`: the API contract shared by the web, Android and iOS clients.
- `docker/compose.minimal.yaml` and `docker/compose.prod.yaml`: the two end-user compose files, embedded verbatim in the README as its first and second `yaml` blocks. Update the README when editing them: the release checks refuse to publish if they differ.

Horizontal web lists use `HorizontalRail`: hidden scrollbars, native touchpad/touch and keyboard scrolling, and previous/next buttons overlaid at the left/right edges when content overflows, without adding a row. Only the buttons intercept pointer events; the rest of the overlay leaves cards and scrolling accessible. Buttons move by the number of whole cards that fit in the viewport and respect reduced-motion preferences. Vertical scrollbars remain unchanged.

## Releasing

Commit messages follow `Area - Summary` (for example `Release - 0.7.4`).

1. On `develop`, run `./scripts/bump.sh [patch|minor|major]` (minor by default). It writes the version to `VERSION` and to the files that repeat it (web package, OpenAPI, `.env.example`, README, the TV app's `versionName`/`versionCode`, the phone app's version, from which its version code is derived, the iOS app's `MARKETING_VERSION`/`CURRENT_PROJECT_VERSION` in `apps/ios/project.yml`, and the Vega OS app's `version`/`build-number` in `apps/vega/manifest.toml` and its npm package).
2. Commit and push to `develop`.
3. The **Tests** workflow runs. When it passes and `VERSION` differs from `master`'s, it fast-forwards `master` to that commit and starts the **Release** workflow, which builds the Android TV, Fire TV and Android phone APKs, the Vega OS package and the Docker images, tags `x.y.z` and creates the GitHub release with the apps and notes grouped by area. Each Android app updates itself from the APK with its own name. It then republishes https://plys.app with the new version (**Website** workflow, which can also be started by hand on `master`).

iOS simulator tests and IPA publication are paused by default. To re-enable both, set the repository's GitHub Actions variable `ENABLE_IOS_CI` to `true`. The standalone **iOS** workflow can still be run manually to build the unsigned IPA as a workflow artifact.

The promotion to `master` requires the checks of the Vega OS app, but not the build of its packages, which downloads Amazon's SDK. The **Vega OS** workflow builds them for both the Tests and Release workflows, and can also be started by hand; they are kept as the `vega-vpkg` artifact of the run. The release holds the armv7 one as `plys-vega.vpkg`. When that build fails, the release goes out without it: run the failed job again to add it. To send a package to the Amazon Appstore between two releases, raise `build-number` in `apps/vega/manifest.toml` by hand.

Never commit to `master` directly. The Release workflow can also be started by hand on `master` to re-run the current version.

Docker tags are `x.y.z`, `x.y` and `latest`, plus `x` from 1.0.0 on. Images are built for `linux/amd64` with `docker/bake.hcl`, with provenance and SBOM attestations.

### Manual fallback

Log in to Docker Hub (`docker login`), then, from a clean working tree:

```sh
./scripts/release.sh           # builds both images at the version in VERSION and pushes the tags, after confirmation
./scripts/release.sh --local   # builds :dev into the local Docker only
NAMESPACE=myaccount ./scripts/release.sh   # publish under another Docker Hub account
```

To try a local build, run `PLYS_VERSION=dev docker compose -f docker/compose.prod.yaml up -d` with a `.env` as in the README.

A major version can break the compatibility between paired servers; paired server versions are shown on the servers page.

1.0.0 cannot pair with 0.x servers: every paired server must be upgraded to 1.0.0. The clients of 1.0.0 also require a 1.0.0 server, since the fallbacks for fields that 0.x servers left out were removed.

## Database

- [Database schema](database-schema.md)
