# DSI

Native Android app (Kotlin, Jetpack Compose, Material 3). Everything builds inside Docker; nothing but Docker
(and `make`) is needed on the host.

## Screenshots

### Contacts

| Contact list | Contact profile | Identity |
| --- | --- | --- |
| <img src="docs/screenshots/contacts-list.png" width="240" alt="Contacts: list of three contacts with search and filters"> | <img src="docs/screenshots/contacts-profile.png" width="240" alt="Contacts: a contact's profile with email, phone, keys and feeds"> | <img src="docs/screenshots/contacts-identity.png" width="240" alt="Contacts: own identity card with matching key, QR sharing and key backup"> |

### Social

| Timeline | Composer | My feed |
| --- | --- | --- |
| <img src="docs/screenshots/social-timeline.png" width="240" alt="Social: timeline of posts from followed contacts, with filters"> | <img src="docs/screenshots/social-composer.png" width="240" alt="Social: writing a new post in Markdown"> | <img src="docs/screenshots/social-my-feed.png" width="240" alt="Social: publishing status of the demo provider and a published post"> |

More in [docs/screenshots.md](docs/screenshots.md).

## Commands

```bash
make image      # build the dev image (once, and after Dockerfile changes)
make check      # unit tests and lint (Contacts and Social)
make dev        # debug APKs of both flavors (dev-contacts / dev-social for one) in dist/<app-name>-<version>-<yyyymmddhhmm>.apk (versionName `<version>-YYYYMMDDHHmm`, versionCode `yyMMddHH`)
make install    # install on a device/emulator
make release    # signed APK and AAB (needs signing, see below)
make help       # every target
```

Without `make`: `docker compose run --rm dev ./gradlew :core:dsi:test testContactsDebugUnitTest testSocialDebugUnitTest lint lintSocialDebug`.
CI runs the same targets with `RUN=` (no Docker wrapper).

## App parameters

The name, id and URL are build parameters. Precedence: `-P` Gradle property, then environment variable, then the
tracked `app.properties`, then the default in `app/build.gradle.kts`.

| Parameter | `app.properties` |
|---|---|
| `APP_NAME` | `DSI` |
| `APP_NAME_CONTACTS` / `APP_NAME_SOCIAL` | `DSI Contacts` / `DSI Social` (the launcher name of each flavor; default `<APP_NAME> Contacts` / `<APP_NAME> Social`) |
| `APP_ID` | `io.github.desvelao.dsi` (each flavor appends `.contacts` / `.social`) |
| `APP_URL` | `https://github.com/Desvelao/dsi-app` |
| `APP_VERSION_NAME` / `APP_VERSION_CODE` | not set (the release workflow sets them; defaults `0.1.0` / `1`) |

```bash
APP_NAME="My App" APP_ID=com.example.myapp make dev
```

## Release signing

Create a keystore inside the container (kept out of git) and `keystore.properties`:

```bash
docker compose run --rm dev bash -c '
  PW=$(head -c 24 /dev/urandom | base64 | tr -dc A-Za-z0-9 | head -c 24)
  keytool -genkeypair -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=Release" -storepass "$PW" -keypass "$PW"
  printf "storeFile=release.jks\nstorePassword=%s\nkeyAlias=release\nkeyPassword=%s\n" "$PW" "$PW" > keystore.properties'
```

Or pass `SIGNING_KEYSTORE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` as environment
variables. A release build without signing details fails on purpose. Back up the keystore: losing it means you
cannot update an installed app.

## Releases

`.github/workflows/ci.yml` runs `make check` and `make debug` on every push to `main` and every pull request, and
uploads both debug APKs as a workflow artifact (kept 14 days). They are signed with a throwaway debug key, so
uninstall any other build before installing one.

`.github/workflows/release.yml` tests, signs and builds the app on GitHub and publishes a GitHub Release.

1. Add repository secrets: `SIGNING_KEYSTORE_BASE64` (`base64 -w0 release.jks`), `SIGNING_STORE_PASSWORD`,
   `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.
2. Move the `Unreleased` entries in `CHANGELOG.md` under a new `## [x.y.z] - date` heading.
3. Tag and push: `git tag v1.2.3 && git push origin v1.2.3`. Pre-release tags (`v1.2.3-rc.1`, `-beta.N`, `-alpha.N`)
   create a GitHub pre-release.

Release tags use `versionCode = major*10000 + minor*100 + patch` and `versionName` `1.2.3+<sha>`.

Manual (`workflow_dispatch`) dev builds use the GitHub run number as `versionCode` and `versionName` `x.y.z-dev+<sha>`.
Their codes are not comparable with release codes (a run number can be equal to or higher than a release's), so
uninstall a dev build before installing a release, and do not expect Android to upgrade one into the other.

## Download and verify

Each release on the repository's Releases page has, for both flavors (`contacts` and `social`), the APK (to
install), the AAB and the R8 mapping file, plus a `SHA256SUMS` file with the SHA-256 of all of them.

```bash
# Download the checksums, then an APK they list (replace contacts with social for the other app):
BASE=https://github.com/<owner>/<repo>/releases/download/v1.2.3
curl -fLO "$BASE/SHA256SUMS"
APK=$(awk '/-contacts-.*\.apk$/ {print $2}' SHA256SUMS)
curl -fLO "$BASE/$APK"

# 1. Check the file was not corrupted or replaced:
sha256sum --check --ignore-missing SHA256SUMS      # prints "<file>.apk: OK"

# 2. Check who signed it (apksigner is in the Android SDK build-tools):
apksigner verify --print-certs "$APK" | grep 'SHA-256 digest'
```

Step 1 only proves the APK matches `SHA256SUMS` from the same release. For step 2, the digest must be the same as
in the releases you already trust: Android refuses to update an installed app with an APK signed by a different key.

## License

MIT, see [LICENSE](LICENSE).
