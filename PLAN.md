# DSI Android App — Suggestions & Implementation Plan

Nov 18, 2026 · @Desvelao

## Overview

One native Android codebase built from compile-time plugins, shipped as two Gradle product flavors: **Contacts** (DSI address book) and **Social** (Contacts + feeds timeline + publishing your own feed).

- **Contacts flavor**: a folder of `.vcf` files is the source of truth. Add a contact from a URL (downloaded locally), view DSI profiles, refresh on demand or on a schedule, and create new vCards.
- **Social flavor**: everything above, plus a timeline built from each contact's `X-FEED` RSS URLs, and a *My feed* area where you write posts through a pluggable **publish provider**. The first provider drives a repo based on [dsi-publish-template-github-pages](https://github.com/Desvelao/dsi-publish-template-github-pages).

DSI gives the app three things plain vCard does not: a canonical `SOURCE` URL to refresh from, `X-FEED` links that turn a contact into a follow, and Ed25519 keys that let the app verify signed posts and endorsements ([dsi-spec](https://github.com/Desvelao/dsi-spec)).

## Accounts (both flavors)

An account is a self-contained DSI workspace: its own identity card, keys, contacts folder, refresh settings and, in Social, its own timeline and publish connections. You switch accounts from the avatar at the top of every screen, so a personal and a work identity never mix.

| Belongs to | Per account | Global (app-wide) |
| --- | --- | --- |
| Identity | `me.vcf`, Ed25519 keys | — |
| Contacts | SAF folder, subscribed/own cards, history, refresh schedule | — |
| Feeds (Social) | Followed feeds, posts, read state, filters | — |
| Publishing (Social) | Provider connections, tokens, drafts | Installed providers |
| App | Account name, colour, avatar | Theme, UI language, app lock, account list |

**How it works**

- **Storage isolation**: one SAF folder and one Room database file per account (`dsi-<accountId>.db`); a small global DataStore lists the accounts and the active one. Removing an account deletes its index and tokens; its folder is kept unless the user also chooses to delete it.
- **Account scope in code**: a Hilt custom component `AccountComponent` is rebuilt when the active account changes. Repositories receive an `AccountContext(id, folderUri, db)`; plugins never read global state directly.
- **Plugin contract**: `DsiPlugin` gains `accountSettings()` so each plugin adds its own per-account options (e.g. refresh interval, linked providers).
- **Background work**: workers are enqueued per account with an `account:<id>` tag; refresh runs for every account, and notifications show the account's name and colour.
- **Adding an account**: *Create new* (pick an empty folder, then optionally the identity wizard) or *Open existing folder* (detects `me/me.vcf` and indexes `contacts/`). The folder carries a small `.dsi-account.json` (name, colour) so it can move to another device.
- **Social specifics**: each account links zero or more publish provider connections (for example GitHub personal and a self-hosted server). The *My feed* screen posts through the account's default connection, with a picker when there are several.
- **Later option**: an *All accounts* combined timeline, kept read-only to avoid posting from the wrong identity.

## What the client must implement from DSI (draft-01)

The client needs a vCard 4.0 parser that keeps unknown `X-` properties, plus Ed25519 verification for feed items and endorsements. Source: [draft-desvelao-dsi-01](https://github.com/Desvelao/dsi-spec/blob/main/draft/draft-desvelao-dsi-01.rfc).

| Property | Cardinality | App use |
| --- | --- | --- |
| `SOURCE` | Required | Refresh URL; identity check on every fetch |
| `KEY;TYPE=public;ALG=ed25519;PREF=1;ENCODING=b` | 0..n | Verify posts and endorsements; `PREF=1` = current key |
| `REVKEY;REASON=…;DATE=…` | 0..n | Decide which old signatures stay valid |
| `X-FEED;LANGUAGE=…;TAGS=…` | 0..n | Feeds to follow; filter by language and tag |
| `X-ENDORSE;SIG=…;DATE=…;CONFIDENCE=…` | 0..n | Web-of-trust badges |
| `X-SOCIAL;PLATFORM=…` | 0..n | Links to other platforms on the profile |
| `X-DSI-VERSION;FEATURES=…` | 0..1 | Missing = revision `00` |

**Rules that shape the code**

- **Identity check**: fetch from `SOURCE`; if the fetched card's `SOURCE` differs from the requested URL after normalization (case-insensitive scheme/host, default port and trailing dot removed), reject it as that identity.
- **TLS**: validate certificates; refuse HTTP once HTTPS was seen for the same resource.
- **Feed item signature** (RSS 2.0 only): `<signature alg="ed25519" key-id="KEY_ID">hex</signature>` over the UTF-8 string `pubDate\ntitle\ndescription_plain`. Key-ID is the exact base64 `KEY` value.
- **Endorsement signature**: Ed25519 over `endorse:<ENDORSEE_KEY_B64>`, hex in `SIG`; verified with the endorser's `KEY`. Invalid ones are ignored.
- **Revocation**: `compromised` invalidates old and new signatures; `rotated` keeps signatures dated before `DATE`; `deprecated` stays valid with a warning. Missing `DATE` = immediate.
- **Resilience**: a failing `X-FEED` marks only that feed unavailable. Cache verification results; cap and lazy-load large lists.
- **Round-trip**: unknown `X-` properties MUST survive re-serialization.

## Suggestions

The biggest wins are treating the folder as the truth, separating *subscribed* from *own* cards, and making trust visible.

**Product**

1. **Two kinds of contact.** *Subscribed* cards come from a `SOURCE` URL and are read-only (refresh overwrites them). *Own* cards (your identity, or hand-made contacts) are editable. This avoids local-vs-remote merge conflicts.
2. **Folder picked with the Storage Access Framework.** Any folder works, so Syncthing or Nextcloud can sync contacts across devices for free. Room is only a rebuildable index.
3. **Trust badges.** Per profile: *Identity verified* (SOURCE matched, HTTPS), *Key rotated / revoked* warnings, *N endorsements from your contacts*. Per post: *Signed*, *Unsigned*, *Invalid signature*.
4. **Change history.** Keep the previous version of each subscribed card and show a diff on refresh, highlighting key changes. A silently swapped `KEY` is the main attack to surface.
5. **Easy adding.** Paste URL, share-sheet intent for `.vcf` links, QR scan, and a QR of your own `SOURCE` URL.
6. **Identity wizard.** "Create my DSI identity": fill profile, generate an Ed25519 keypair, choose where to host it (the publish provider), validate, publish.
7. **Timeline filters.** By contact, `LANGUAGE`, `TAGS`, signed-only; unread state; open link in browser.
8. **Endorse a contact** from the app (signs `endorse:<their key>` with your key and adds `X-ENDORSE` to your own card).
9. **Import/export.** Export the whole folder as a zip; import from Android Contacts as plain vCards (no DSI fields).

**Technical**

1. **Compile-time plugins, not dynamic loading.** Android discourages loading code at runtime; Gradle modules + Hilt multibindings give a clean plugin boundary at no cost.
2. **Conditional HTTP** (`ETag`, `If-Modified-Since`) for cards and feeds to keep scheduled refresh cheap on battery and data.
3. **Write your own small RSS parser** on `XmlPullParser`: you need the raw `pubDate` string and the `<signature>` element, which generic parsers drop or normalize.
4. **Private keys never leave encrypted storage**: Ed25519 keys via BouncyCastle, wrapped with an AES key in Android Keystore.
5. **Pure Kotlin core** (`:core:dsi`) with no Android imports, so parsing and crypto tests run fast in Docker on the JVM.
6. **Golden test vectors**: generate cards and signed feeds with `dsi-cli` and check the app verifies them identically.

## Architecture and plugin system

Each plugin is a Gradle module that contributes a `DsiPlugin` to a Hilt `Set`; a flavor is just the list of plugin modules it depends on.

&#91;embedded content: module architecture · 2 flavors, 4 plugins, 5 core modules\]

The Contacts flavor bundles one plugin; Social bundles all four, and the GitHub provider plugs into the publish plugin's interface.

**Gradle modules**

| Module | Contents | Android? |
| --- | --- | --- |
| `:core:dsi` | vCard 4 parse/serialize, DSI model, URL normalization, Ed25519, revocation rules | No (pure Kotlin) |
| `:core:rss` | RSS 2.0 parser keeping raw `pubDate` and `<signature>` | No |
| `:core:storage` | SAF folder repo, Room index, key store | Yes |
| `:core:network` | OkHttp client, conditional GET, HTTPS-pinning-per-resource rule | Yes |
| `:core:ui` | Theme, shared Compose components, navigation host | Yes |
| `:plugin:contacts` | List, profile, add-from-URL, editor, refresh worker | Yes |
| `:plugin:feeds` | Feed fetch worker, timeline, filters | Yes |
| `:plugin:publish` | *My feed* UI, post editor, `PublishProvider` API | Yes |
| `:provider:github-pages` | GitHub implementation of `PublishProvider` | Yes |
| `:app` | Flavors `contacts` and `social` | Yes |

**Flavor wiring** (`app/build.gradle.kts`)

```kotlin
flavorDimensions += "edition"
productFlavors {
    create("contacts") { applicationIdSuffix = ".contacts" }
    create("social")   { applicationIdSuffix = ".social" }
}
dependencies {
    implementation(project(":plugin:contacts"))
    "socialImplementation"(project(":plugin:feeds"))
    "socialImplementation"(project(":plugin:publish"))
    "socialImplementation"(project(":provider:github-pages"))
}
```

**Plugin contract** (in `:core:ui`)

```kotlin
interface DsiPlugin {
    val id: String
    fun destinations(): List<NavDestination>      // screens + bottom-nav entries
    fun profileSections(): List<ProfileSection>   // e.g. feeds adds "Recent posts" to a profile
    fun workers(): List<PeriodicWorkSpec>         // scheduled refresh jobs
    fun settings(): List<SettingsEntry>
}

@Module @InstallIn(SingletonComponent::class)
abstract class FeedsPluginModule {
    @Binds @IntoSet abstract fun plugin(p: FeedsPlugin): DsiPlugin
}
```

The app shell asks the `Set<DsiPlugin>` for nav entries, profile sections, workers and settings, so Contacts never knows Feeds exists.

**Publish provider contract** (in `:plugin:publish`)

```kotlin
interface PublishProvider {
    val id: String; val displayName: String
    val capabilities: Set<Capability>   // CREATE_SITE, CONNECT_EXISTING, IMAGES, SIGNING, PUBLISH_VCARD
    suspend fun setup(input: SetupInput): Result<ProviderAccount>    // create new site
    suspend fun connect(input: ConnectInput): Result<ProviderAccount> // attach existing
    suspend fun status(acc: ProviderAccount): PublishStatus           // last build, feed URL, vCard URL
    suspend fun listPosts(acc: ProviderAccount): List<RemotePost>
    suspend fun upsertPost(acc: ProviderAccount, post: PostDraft): Result<RemotePost>
    suspend fun deletePost(acc: ProviderAccount, id: PostId): Result<Unit>
    suspend fun uploadMedia(acc: ProviderAccount, file: Uri): Result<Url>
    suspend fun publishProfile(acc: ProviderAccount, card: VCard): Result<Url>
    fun feedUrl(acc: ProviderAccount): Url
    fun profileUrl(acc: ProviderAccount): Url
}
```

Providers register with `@IntoMap @StringKey("github-pages")`. Future providers that fit the same shape: Codeberg Pages, WebDAV/SFTP to a self-hosted server, or a plain *export folder* provider.

## Data model and storage

Files in the chosen folder are canonical; Room holds a disposable index that a "Rebuild index" action recreates from the folder.

**Folder layout** (user-picked via SAF)

```
<account folder>/                # one SAF folder per account
  .dsi-account.json              # account name, colour (portable)
  me/
    me.vcf                       # this account's identity card
  contacts/
    alice-example-com.vcf        # subscribed, filename = slug of SOURCE
    bob-local-3f9a.vcf           # own/hand-made contact
  .history/
    alice-example-com/2026-11-18T10-00Z.vcf
```

**Room tables**

| Table | Key columns |
| --- | --- |
| `contact` | `id`, `file_uri`, `kind` (SUBSCRIBED/OWN/ME), `source_url`, `fn`, `photo_uri`, `etag`, `last_modified`, `last_checked`, `last_error`, `identity_status` |
| `contact_key` | `contact_id`, `key_b64`, `pref`, `revoked_reason`, `revoked_date` |
| `feed` | `id`, `contact_id`, `url`, `language`, `tags`, `etag`, `last_fetched`, `status` |
| `post` | `id`, `feed_id`, `guid`, `pub_date_raw`, `pub_date`, `title`, `description`, `link`, `image`, `sig_status` (SIGNED/UNSIGNED/INVALID/REVOKED\_KEY), `read` |
| `endorsement` | `endorser_id`, `endorsee_key_b64`, `confidence`, `date`, `valid` |
| `provider_account` | `provider_id`, `config_json`, `token_ref` (Keystore alias) |
| `post_draft` | `id`, `account_id`, `remote_path`, `remote_sha`, `front_matter_json`, `body_md`, `state` (DRAFT/PUSHED/PUBLISHED) |

These tables live in the account's own database file. The global store holds only `account(id, name, colour, avatar_uri, folder_uri, db_name, is_active, created_at)`.

**Refresh flow** (WorkManager, per contact)

1. Conditional GET on `SOURCE` (send `ETag`/`If-Modified-Since`); `304` = done.
2. Parse; check fetched `SOURCE` equals requested URL after normalization, else mark *identity mismatch* and keep the old file.
3. Diff keys against the stored version; flag new, removed or revoked keys.
4. Move old file to `.history/`, write new file, update index.
5. Social flavor: enqueue feed fetch for each `X-FEED`.

Scheduling: user-chosen interval (default 12 h, Wi-Fi only option), plus pull-to-refresh and per-contact *Refresh now*.

## GitHub Pages provider

The provider only talks to the GitHub REST API: posts are Markdown files in `feeds/` on `main`, and the template's workflow builds and signs `feeds.rss` into `gh-pages`. Source: the template's [README and workflow](https://github.com/Desvelao/dsi-publish-template-github-pages).

**How the template works**

- `main` holds Markdown sources in `feeds/`; a push touching `feeds/**` (or `workflow_dispatch`) runs `.github/workflows/publish-feeds.yml`.
- That calls `Desvelao/dsi-cli/.github/workflows/gha-build-feeds.yml@v0.1.0-alpha1`, which runs `dsi feeds build`, then pushes `feeds.rss` to `gh-pages` with `keep_files: true`.
- Metadata comes from secrets: `FEEDS_TITLE`, `FEEDS_DESCRIPTION`, `FEEDS_AUTHOR`, `FEEDS_EMAIL`, optional `FEEDS_VARS`, `FEEDS_LINK`, and the signing pair `FEEDS_SIGN_PRIVATE_KEY` / `FEEDS_SIGN_PUBLIC_KEY` (PEM). Custom domain = variable `PAGES_CNAME`.
- The vCard and images are **not** built: you commit them to `gh-pages` yourself.
- Feed URL: `https://<user>.github.io/<repo>/feeds.rss` (or the custom domain).

**Post file the app writes** (`feeds/2026/11/18-hello.md`)

```markdown
---
id: 2026-11-18-hello
title: Hello DSI
date: 2026-11-18T10:00:00Z
link: {{ gh_repo_source_base_url }}/{{ file_path }}
image: https://alice.github.io/dsi/images/hello.jpg
use_html_content: false
---
First post from the app.
```

**Provider operations mapped to API calls**

| Operation | GitHub REST call |
| --- | --- |
| Sign in | OAuth device flow (client ID only, no secret in the APK) or a fine-grained PAT |
| Create site | `POST /repos/Desvelao/dsi-publish-template-github-pages/generate` if it is marked as a template; otherwise create an empty repo and `PUT` the 3 template files |
| Connect existing | `GET /repos/{o}/{r}` + check `.github/workflows/publish-feeds.yml` exists |
| Set metadata | `GET .../actions/secrets/public-key`, then `PUT .../actions/secrets/{NAME}` (libsodium sealed box) |
| Custom domain | `POST .../actions/variables` (`PAGES_CNAME`) |
| Enable Pages | `POST .../pages` with `source.branch = gh-pages` after the first run creates the branch |
| List posts | `GET .../git/trees/main?recursive=1`, filter `feeds/**/*.md` |
| Create / edit post | `PUT .../contents/feeds/...md` (base64 body, `sha` when editing) |
| Delete post | `DELETE .../contents/...` with `sha` |
| Upload image | `PUT .../contents/images/...?branch=gh-pages` |
| Publish vCard | `PUT .../contents/<name>.vcf` on `gh-pages`; `SOURCE` = its public URL |
| Build status | `GET .../actions/workflows/publish-feeds.yml/runs?per_page=1` |
| Rebuild | `POST .../actions/workflows/publish-feeds.yml/dispatches` (`ref: main`) |

**Setup wizard steps**

1. Sign in to GitHub.
2. Choose *Create new* (repo name) or *Connect existing*.
3. Enter feed title, description, author, email; optional custom domain.
4. Generate an Ed25519 keypair: public key goes into `me.vcf` as `KEY;...;PREF=1`, both PEMs into the repo secrets.
5. Write `me.vcf` with `SOURCE` and `X-FEED` pointing at the Pages URLs; validate locally; push to `gh-pages`.
6. Push a first post, wait for the run, enable Pages, then fetch `feeds.rss` and `me.vcf` back and verify the signature end to end.

The signing key must sit in GitHub secrets because the workflow signs, so the wizard should say so plainly and offer *no signing* as an option.

## Tech stack and Docker-based development

Kotlin + Jetpack Compose, built and unit-tested entirely in Docker; only the emulator (or a phone) lives on the host.

| Concern | Choice |
| --- | --- |
| Language / UI | Kotlin, Jetpack Compose, Material 3, Navigation Compose |
| DI | Hilt (multibindings for plugins and providers) |
| Storage | Storage Access Framework + DocumentFile, Room, DataStore |
| Background | WorkManager (periodic refresh, feed fetch, publish retries) |
| Network | OkHttp + kotlinx.serialization (Retrofit for the GitHub API) |
| vCard | Own parser in `:core:dsi` (keeps every `X-` property and parameter verbatim); evaluate ez-vcard as a reference |
| Crypto | BouncyCastle Ed25519; Keystore-wrapped AES for private keys; lazysodium or BouncyCastle for GitHub secret sealing |
| RSS | Own `XmlPullParser` parser in `:core:rss` |
| Markdown | commonmark-java for preview; plain text editor with toolbar |
| Images | Coil |
| Tests | JUnit5 + Kotest for core, Robolectric + Compose UI tests, MockWebServer |
| Min SDK | 26 (Android 8), target latest |

**Docker setup**

```dockerfile
FROM eclipse-temurin:17-jdk
ENV ANDROID_HOME=/opt/android-sdk
RUN apt-get update && apt-get install -y unzip git && \
    mkdir -p $ANDROID_HOME/cmdline-tools && cd /tmp && \
    curl -sSLo tools.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip && \
    unzip -q tools.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest
ENV PATH=$PATH:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools
RUN yes | sdkmanager --licenses && sdkmanager "platform-tools" "platforms;android-36" "platforms;android-37.0" "build-tools;36.0.0"
WORKDIR /workspace
```

```yaml
# compose.yaml
services:
  android:
    build: .
    volumes: [".:/workspace", "gradle-cache:/root/.gradle"]
    extra_hosts: ["host.docker.internal:host-gateway"]
volumes: { gradle-cache: {} }
```

Everyday commands:

- `docker compose run --rm android ./gradlew :core:dsi:test` (fast JVM tests)
- `docker compose run --rm android ./gradlew assembleContactsDebug assembleSocialDebug`
- Install on the host emulator: start `adb` on the host with `adb -a nodaemon server`, then inside the container `adb -H host.docker.internal install app-social-debug.apk`.
- A `tools/dsi` container with `dsi-cli` generates test vCards, keys and signed feeds for golden tests.
- Pin the SDK/build-tools versions to whatever is current when you start; the numbers above are placeholders.

## Implementation plan

Seven phases; the Contacts flavor is shippable after phase 3, the Social flavor after phase 6. Each phase ends with its acceptance check.

### Phase 0 — Foundations

- [ ] Multi-module Gradle project with version catalog, `contacts` and `social` flavors
- [ ] Dockerfile + compose, Gradle cache volume, `make test` / `make apk` wrappers
- [ ] `DsiPlugin` contract, Hilt `Set` wiring, app shell with plugin-driven bottom nav
- [ ] Account layer from day one: global account list, `AccountComponent` scope, per-account DB factory, account switcher in the top bar
- [ ] CI (GitHub Actions) running JVM tests and building both flavors

**Done when** both flavors build in Docker and an empty plugin shows up in only the flavor that includes it.

### Phase 1 — DSI core (pure Kotlin)

- [ ] vCard 4 tokenizer (line folding, escaping, params) and serializer with lossless round-trip of unknown properties
- [ ] DSI model: `SOURCE`, `KEY`, `REVKEY`, `X-FEED`, `X-ENDORSE`, `X-SOCIAL`, `X-DSI-VERSION`
- [ ] URL normalization and identity check
- [ ] Ed25519 verify/sign; key-ID handling; revocation rule table
- [ ] Validator matching `dsi vcard validate`
- [ ] Golden tests from `dsi-cli` output

**Done when** every golden vCard parses, re-serializes byte-equivalent for unknown fields, and validation results match `dsi-cli`.

### Phase 2 — Contacts: storage and viewing

- [ ] SAF folder picker per account, folder scanner, Room index, *Rebuild index*
- [ ] Accounts screen: create new, open existing folder, rename, colour, remove
- [ ] Contact list (search, sort, subscribed/own filter) and profile screen (photo, fields, social links, keys, endorsements, feeds list)
- [ ] Add from URL: download, identity check, save to the active account's `contacts/`
- [ ] Share-sheet and QR import (asks which account when there are several)

**Done when** a card added by URL appears as a file in the active account's folder, survives an index rebuild, and is invisible from a second account.

### Phase 3 — Contacts: refresh and editing

- [ ] Refresh worker with conditional GET, history folder, key-change diff and warnings
- [ ] Schedule settings (interval, Wi-Fi only) and *Refresh now*
- [ ] vCard editor for own contacts and *Create my identity* (keypair in Keystore-wrapped storage)
- [ ] Export folder as zip; release the **Contacts flavor**

**Done when** changing a hosted card is picked up on schedule, and a rotated key shows a warning.

### Phase 4 — Feeds: following

- [ ] RSS 2.0 parser with raw `pubDate` and `<signature>`; Atom read-only (no signature check)
- [ ] Feed fetch worker, per-feed status, cap + lazy loading
- [ ] Signature verification against the contact's keys and revocation rules, cached in `post.sig_status`
- [ ] Timeline, per-contact posts on profile, filters (language, tags, signed-only), read state

**Done when** a feed signed by `dsi-cli` shows *Signed*, and a tampered title shows *Invalid*.

### Phase 5 — Publish framework

- [ ] `PublishProvider` API, provider registry, account storage
- [ ] *My feed* screen: local drafts, post editor with Markdown preview, image picker
- [ ] Outbox worker with retries; state DRAFT → PUSHED → PUBLISHED
- [ ] A fake in-memory provider for UI tests

**Done when** the full post lifecycle works against the fake provider offline.

### Phase 6 — GitHub Pages provider

- [ ] Device-flow sign-in, token in Keystore, bound to the app account
- [ ] Create-from-template and connect-existing flows; secrets, variables, Pages enablement
- [ ] Post CRUD via Contents API with `sha` handling; image upload to `gh-pages`
- [ ] Publish `me.vcf`, build status polling, manual rebuild
- [ ] Several provider connections per account, with a default and a picker in the editor
- [ ] End-to-end self-check: fetch own vCard and feed, verify signature; release the **Social flavor**

**Done when** a new user goes from zero to a verified, followable DSI profile from the phone only.

### Phase 7 — Polish and extras

- [ ] Endorse a contact from the app
- [ ] Multilanguage UI (English, Spanish to start)
- [ ] Second provider (e.g. WebDAV/SFTP to a home server)
- [ ] Notifications for new posts and key changes

## Risks, spec gaps and open questions

The largest risks are spec gaps around signing and the private signing key living in GitHub secrets.

**Spec gaps to handle defensively**

- The vCard itself is not signed, so a compromised host can swap `KEY`. Mitigation: key-change diff and a *trust on first use* warning.
- `ENCODING=b` is vCard 3.0 syntax inside a 4.0 card; the parser must accept it (and maybe data URIs too).
- Endorsement `DATE` and `CONFIDENCE` are not covered by the signature; show them as unverified.
- The spec does not say which key is the endorser's; assume the endorser card's `PREF=1` key, then any non-revoked key.
- `REVKEY` grammar allows `PREF=1` on a revoked key; ignore `PREF` on revoked keys.
- Atom feeds are out of scope for signatures; show them as *Unsigned*.
- The template pins `dsi-cli` at `v0.1.0-alpha1`; formats may change, so keep golden tests per version.

**Product and platform risks**

- Private signing key stored as a GitHub secret: anyone with repo admin can sign as you. Make it explicit, allow no-signing.
- Signing happens in CI, so the app cannot sign a post locally with the same key without the key leaving the phone. Long term, consider an app-signs-then-commits mode if `dsi-cli` supports pre-signed items.
- Contents API commits each post separately, triggering one workflow run per edit; batch edits with the Git Data API (one commit) if runs pile up.
- GitHub device flow needs a registered OAuth App with device flow enabled.
- SAF folder access can be revoked by the user; detect and re-prompt.

**Open questions for you**

- [ ] Should subscribed cards ever be editable locally (e.g. private notes), stored as a sidecar file instead?
- [ ] Is the template marked as a GitHub *template repository*, or should the app create the repo and copy the 3 files?
- [ ] Do you want one feed or several (`X-FEED` per language or tag) managed from the app?
- [ ] Should the Social flavor also show Atom feeds, or RSS only?
- [ ] Is Android 8 (SDK 26) an acceptable minimum?

## Sources

- [Desvelao/dsi-spec](https://github.com/Desvelao/dsi-spec) and [draft-desvelao-dsi-01](https://github.com/Desvelao/dsi-spec/blob/main/draft/draft-desvelao-dsi-01.rfc)
- [Desvelao/dsi-publish-template-github-pages](https://github.com/Desvelao/dsi-publish-template-github-pages) (README and `publish-feeds.yml`)
