# Implementation report

Status of the original design after iteration #3 (2026-11-18). Iteration #1 delivered phases 0–3 (Contacts flavor); #2 phases 4–7 (Social flavor and polish); #3 the unified publishing model, on-device feed building, posts as files, WebDAV and the identity key backup.

## Scope of the iterations

| Iteration | Design phases | Result |
| --- | --- | --- |
| #1 | 0 Foundations, 1 DSI core, 2 Contacts storage and viewing, 3 Contacts refresh and editing | Done, tested on the emulator |
| #2 | 4 Feeds, 5 Publish framework, 6 GitHub Pages provider, 7 Polish | Done except the items under "Not done"; GitHub could not be exercised for real |
| #3 | Unified publish model, generalized provider configuration, on-device feed, posts as files, WebDAV, key backup | Done; verified on the emulator against a real WebDAV server |

**Acceptance used:** `make check` passes with 0 lint errors (both flavors), both flavors build, the minified release builds build, and the flows named in each phase work on an emulator or in JVM tests.

## Iteration #3: unified publishing

**Goal:** one behaviour for every provider. The app always has the sources (Markdown posts) and the assets, can build the signed feed, the profile, the shared contacts' vCards and the followed feeds, and sends a provider only what its connection asks for and only what changed. The provider decides how to store it.

### Done
- **Publish pipeline** (`OutboxService`, `ArtifactBuilder`): builds the artifacts a connection accepts, diffs them against what the receiver holds (`Diff`, with a per-connection manifest in Room v4) and sends a `ChangeSet`. The old per-operation provider calls are gone.
- **Where each product is built is configurable per connection**: feed, connections (`connections.vcf`) and followed feeds (`following.opml`) can each be built on the phone, on the receiving server (the app then sends the raw inputs) or not published, within what each provider kind supports (`BuildMatrix`). Source copy and signing are options; the source copy is off by default.
- **Provider configuration** is now a kind (`GIT_HOST`, `FILE_HOST`, `LOCAL_FOLDER`) plus reusable blocks (site, options), and the setup form is generated from them. Existing connections need no migration: missing options fall back to their kind's defaults.
- **Posts are Markdown files in the account folder** (`posts/YYYY/MM/DD-slug-<id>.md`, images in `assets/images/`); the post table is a rebuildable index. Signatures made on the phone are stored in the file, so any rebuild reuses them. Sync-tool conflict copies are listed and not published.
- **Sharing contacts** in the published connections and following list is opt-in per contact (default none), stored in `.dsi-account.json`.
- **Providers ported to the new contract**: GitHub Pages (sources to `main`, built files to `gh-pages`), export folder, demo provider; **WebDAV added** (PROPFIND/MKCOL/PUT/DELETE with `If-Match`).
- **Key backup**: passphrase-encrypted file and QR code (PBKDF2-SHA256 600,000 rounds, AES-256-GCM, authenticated header) with restore; "Check my feed" fetches the published card and feed and verifies them like a follower for any provider with a web address.
- **Visible outcomes**: each connection shows its last sync result; the scheduled refresh also syncs publishing; the profile "Share" toggle and option changes trigger a sync.
- Tests: 65 core, 4 Contacts, 35 Social, all passing; lint clean for both flavors.

### Verified on the emulator (Social debug, real servers on the host)
| Flow | Result |
| --- | --- |
| Export folder, feed built on the phone: `feeds.rss`, `me.vcf` and `assets/images/` written | Pass |
| The signature in that feed verified independently with Python (`cryptography`), key found on the published card | Pass |
| Connections and following built on the phone: nothing published until a contact is shared; then `connections.vcf` (card byte for byte) and `following.opml` | Pass |
| WebDAV (wsgidav, Basic auth): files and `assets/images/` uploaded, feed verified independently over HTTP | Pass |
| WebDAV change after a `SOURCE` edit | Found a bug: wsgidav returns ETags bare in PROPFIND and quoted in PUT, so the stored version never matched and the changed file was skipped as a "conflict"; fixed by normalizing ETags, with a test |
| "Check my feed" reports a `SOURCE` that does not match the served address, then passes after fixing it | Pass |
| Key backup file created, decrypted independently with Python (right passphrase works, wrong one rejected, key equals the card's current key) | Pass |
| Wipe all app data, reconnect the same folder: the post is back from the files; restore the key from the backup file | Pass ("matches the key published on your card") |
| Reconnect WebDAV over files already on the server, publish a new post: both signatures verify with the same key as before the wipe | Pass |

### Bugs found by testing and fixed
- WebDAV ETag quoting (above).
- The export folder wrote `following.opml.xml` (the system appended an extension for the XML MIME type); files are now renamed to the exact name and OPML uses a MIME type with no extension.
- A failed sync was invisible; each connection now shows its result.

### Deviations from the original design and from the iteration plan
- **No 24-word recovery phrase.** I dropped it on your decision (BIP-39 not wanted for now); the backup is the encrypted file and QR only.
- **`GIT_HOST` cannot build connections or following on the host** yet (the template workflow builds only the feed), so GitHub offers phone-built or not published for those two. `LOCAL_FOLDER` offers all three; a host-built product there only receives the raw inputs.
- **"Restore from feed"** exists but is lossy (plain-text bodies) and was not run on the emulator.
- **Last writer wins** for concurrent edits, as decided; a conflict copy left by a sync tool is listed but there is no compare screen.
- A WebDAV or export-folder connection without a public address can still sync, but "Check my feed" needs one.

### Not done
- Nothing was run against real GitHub, a real Nextcloud or any HTTPS host; the WebDAV test used a local wsgidav over plain HTTP (debug build only).
- SFTP and S3 providers, Codeberg/Forgejo; a connections/following build step for the GitHub template.
- Scan QR (the backup QR can be shown but not scanned by the app; use the file or the text), a compare screen for conflict copies.
- The "restore from feed" flow, the source-copy option, the HOST build locations and `NONE` were covered by JVM tests only, not on the emulator.
- Release builds of this iteration were built but not run.

### Things to know
- The Contacts APK still contains none of the Social classes; `FeedBuilder` and the other publish helpers are in the shared pure-Kotlin module, so they are in both.
- Several `adb` calls through the Docker wrapper once hung because stale dev containers and a heavily loaded host made each container start take about a minute; batching the commands in one container call avoided it.
- `build/release/` holds the new release files signed with a throwaway key again (do not publish): see the checksums in `build/release/SHA256SUMS`.

## Done (iterations #1 and #2)

### Phases 0–3 (iteration #1)
- **DSI core (`core/dsi`)**, pure Kotlin: vCard 4 parser/serializer that keeps unknown `X-` properties byte for byte, DSI model, URL normalization and identity check, revocation rules, Ed25519 verification of feed items and endorsements, card diff, validator, card editor, post-file helpers.
- **Contacts app:** list, profile, add from URL / `.vcf` / shared link, editor, accounts (several, each with its own folder, Room database and settings), scheduled and manual refresh with `.history/` and key-change warnings, identity key sealed with Android Keystore, endorse, zip export, rebuild index. Light and dark themes.

### Phase 4 — Feeds
- RSS 2.0 and Atom parsing with a small dependency-free XML reader (raw `pubDate` kept, DTD entities never expanded); signature verdict per item: Signed, Unsigned, Invalid, Revoked key, following the contact's key rotation and revocation rules.
- Feed fetch with conditional GET, a cap of 50 posts per feed, "Load more" paging, per-feed status; a failing feed only marks itself.
- Timeline (filters: signed only, language, tag; unread marks; opens links, web schemes only) and a "Posts" block on profiles through `DsiPlugin.profileSections()`.
- Room v2 with a real migration (`feed`, `post`).

### Phase 5 — Publish framework
- `PublishProvider` contract, registry (`@IntoMap`), outbox with retries (WorkManager, exponential backoff), state Draft → Pushed → Published once a build that started after the push succeeded.
- "My feed" screen, post editor (Markdown with native preview, bold/italic helpers, image attach, HTML-content flag), provider setup form generated from each provider's fields.
- Room v3 with a real migration (`provider_account`, `post_draft`). Debug-only demo provider for offline testing.

### Phase 6 — GitHub Pages provider
- GitHub REST client and provider: create from the template (copies the template's files when it is not marked as a template repository) or connect an existing repository; repository secrets via a libsodium-compatible sealed box; `PAGES_CNAME` variable; post create/edit/delete with `sha` handling; image upload and profile publish to `gh-pages`; build status from workflow runs; rebuild; self-check that fetches the published profile and feed and verifies signatures.
- Token stored encrypted (`SecretStore`); signing is opt-in and the UI states that the private key becomes a repository secret.
- Sealed box checked against a PyNaCl/libsodium vector; 8 provider tests against a mock GitHub server.

### Phase 7 — Polish
- Endorsement verification on profiles (only valid signatures shown; confidence and date labelled as unsigned claims).
- English and Spanish (all three resource sets, checked for missing keys and format placeholders), language entry in the account switcher on Android 13+.
- Second provider: export folder (writes the same Markdown files a Git provider would commit).
- Notifications for new posts and key changes, per account, titled with the account's name and colour.

### Build and docs
- Flavors `contacts` and `social`; Makefile and release workflow build and test both; `CHANGELOG.md`, `README.md`, `AGENTS.md` updated.
- Tests: 40 in `core/dsi`, 4 in the Contacts flavor, 14 in the Social flavor, all passing. Lint: 0 errors for both flavors.
- The Contacts APK contains none of the Social classes (checked in the dex).

## Verified on the emulator

| Flow | Result |
| --- | --- |
| Onboarding, folder picker, existing folder detected | Pass |
| Contacts: add from URL, refresh, key change, wrong source, identity key, endorse | Pass (two bugs found and fixed, see below) |
| Room v1 → v2 → v3 upgrade over real data | Pass, data kept |
| Timeline: signed feed shows Signed, tampered title shows Invalid signature, Signed-only filter | Pass |
| Provider setup, post written with Markdown preview, Draft → Published | Pass (demo provider) |
| Export folder provider: file written to `feeds/2026/11/18-export-test.md` | Pass |
| Endorsement shown on a profile after endorsing | Pass |
| Spanish UI | Pass |
| Notifications from the background worker (new post and key change) | Pass |

### Bugs found by testing and fixed
- Fetching any card failed with `EOFException` (iteration #1).
- Own-contact file names had a stray `-x` (iteration #1).
- Endorse without a device identity key failed silently with a raw "fail" toast; messages are now localized and explain the cause.
- Relative times in mid-sentence ("Comprobado Hace 26 minutos") were capitalized.
- Changing the refresh schedule kept the old schedule; it is now re-enqueued and refreshes immediately.

## Release builds (2026-11-18)

Both flavors were built as minified (R8) release APKs and AABs and collected in `build/release/` (git-ignored):

| File | Size | SHA-256 |
| --- | --- | --- |
| `dsi-contacts-release.apk` | 3.0 MB | `e296659e74829247cd339b1d04b8d939cade0b52a5833d7661a809aecdee7708` |
| `dsi-contacts-release.aab` | 5.8 MB | `197c256649918d8a8771a979e08459fecf457063e5cd0abd51f68425fe48d6f4` |
| `dsi-social-release.apk` | 3.2 MB | `83c08ca86e30ea668ff92a456ce65a2dcb60cdf0881ebd86aa04b07dc08ede65` |
| `dsi-social-release.aab` | 6.2 MB | `470f9340724dd73170db7ac9f44155b17b56cc79f0b165163578fe2aedb6fb00` |

`build/release/SHA256SUMS` has the same sums.

**These are signed with a throwaway test key, not a real release key.** The project has no `release.jks` or `keystore.properties`, and a released app's signing key cannot be regenerated, so I did not create one. The test key was deleted after the build. Do not publish these files: build again with your own key (`make release` with `SIGNING_KEYSTORE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`, see the README) before distributing. An app signed with a different key cannot be updated over this one.

**Run on the emulator (Social release, replacing the debug install, so the earlier test data of that install is gone):**

| Check | Result |
| --- | --- |
| Starts, onboarding, existing folder opened, Hilt, Room and DataStore initialise | Pass |
| Refresh with an `http://` contact | Refused as designed (release builds block cleartext); contact shows "Unreachable", no crash |
| "My identity" key generation (BouncyCastle and Android Keystore) | Pass, new `KEY` written to `me.vcf` |

**Not run in the release build:** fetching and verifying a signed feed (needs an HTTPS host; my test host is plain HTTP, which release builds refuse), the GitHub provider, notifications, publishing. The Contacts release APK was built but not installed. R8 can break reflection-based code only at runtime, so treat these paths as unverified in release until tested with an HTTPS source.

## Deviations from the original design

- **One Android module.** Only `:core:dsi` is a separate Gradle module. Social-only code is a flavor source set (`src/social/`), which keeps it out of the Contacts APK without extra modules.
- **No Hilt `AccountComponent`**: the active account comes from `AccountRegistry`; `DatabaseProvider` opens one Room database per account.
- **One Room database per account holds all tables** (contacts, feeds, posts, drafts, connections) instead of separate stores; the Contacts flavor leaves the Social tables empty.
- **Own XML reader instead of `XmlPullParser`**, so parsing is pure Kotlin and testable on the JVM.
- **GitHub setup is one form**, not the six-step wizard of the mockup: all inputs on one screen, the steps run in sequence when "Connect" is pressed.
- **Personal access token only** for GitHub; the OAuth device flow is not implemented (it needs a registered OAuth app and client id).
- **Own contacts versus subscribed:** own cards are files whose name starts with `own-`.
- Fonts (Inter, Space Grotesk) are not bundled; the system sans-serif is used. The dark theme is my own derivation.

## Not done

- **Nothing was run against real GitHub.** The provider is tested against a mock server and its sealed box against libsodium, but real repository creation, secrets, Pages enablement and the workflow have not been exercised, so expect fixes on first real use. The template's own `dsi-cli` signing format (`description_plain`) is implemented from the spec text; golden vectors from `dsi-cli` were not available.
- GitHub OAuth device flow; custom-domain DNS guidance; the first-build wait (the `gh-pages` branch only exists after the first workflow run, so image upload and profile publish fail with a clear message until then).
- Scan QR (the app shows a QR for the key backup but cannot scan one; the zxing decoder is not used).
- Android-layer tests (Room, SAF, WorkManager, Keystore) beyond the emulator runs above; `FeedService` and `OutboxService` have no JVM tests.
- Not exercised on the emulator: real HTTPS, zip export, folder-lost re-pick, a second account, share-sheet entry, dark theme, the image-attach path, GitHub provider screens.
- WebDAV/SFTP provider (the export-folder provider covers "a second provider"), per-feed management screen (`posts_feeds_status` and `feed_problem` strings are defined but unused), "All accounts" timeline.

## Things to know

- The first account of the iteration-#1 test was named "work" although "Personal" was typed; the cause is unexplained and needs a fresh install to recheck.
- The original design has no example of a `REVKEY` or `DATE` value. An unquoted `DATE=2026-02-21T00:00:00Z` is invalid vCard (the colons); the app writes it quoted. Check against real `dsi-cli` output.
- Debug builds allow plain HTTP to `10.0.2.2` (host of an emulator); release builds never allow cleartext.
- Each flavor install has its own data and its own identity key: a folder shared between the Contacts and the Social install will contain keys that only one of them can sign with.
- WorkManager will not run a periodic job before its period, even when forced with `cmd jobscheduler run`; use a settings change (which re-enqueues) to trigger a run when testing.
- Lint crashed once with "unexpected failure" when run in the same Gradle invocation as all tests and builds; it passed alone and on re-run, so it looks resource-related, not a code problem.
- `make debug` and `make release` now build both flavors; CI publishes both.
- The project is not a git repository; nothing was committed.

## Settings tab (iteration: options menu)

- Verified: `make check` (unit tests of both flavors incl. `SettingsTest`, lint of both flavors) passes. Not verified: any of it on a device/emulator, and the release build (no local keystore; R8 with AppCompat/Biometric untested).
- Settings tab (order 90, both flavors): theme, dynamic colour, text size, start tab, language (AppCompat per-app locales), background-sync pause / Wi-Fi only, notification master switch, app lock, hide in recents, history retention + clear, version/About dialog with licenses.
- `MainActivity` now extends `AppCompatActivity` (per-app language on API < 33, `BiometricPrompt`); the `AppTheme` window theme parent is `Theme.AppCompat.NoActionBar`.
- Global Wi-Fi only and the pause switch apply to background refresh only; publishing from the outbox is a user action and is not affected.
- The lock screen replaces the app, so after unlocking from a cold re-lock the navigation back stack starts again at the start tab. Dynamic colour only affects Material components; the `Dsi` palette (backgrounds, chips) stays fixed.
- The window background before Compose draws is still dark, so a light theme on a dark system may flash dark for a frame.
