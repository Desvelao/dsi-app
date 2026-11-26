# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/). Add every user-visible change under `Unreleased`; the release
workflow publishes the matching section as the GitHub Release notes.

## [Unreleased]

### Added
- "Add to phone contacts" in a contact's profile menu opens the phone's new-contact screen, filled in with the name, phone numbers, e-mail addresses, organisation, title and web links; numbers and addresses keep their mobile, home, work, fax or pager label. It is a one-time copy that you review and save.
- A contact's profile lists every phone number and e-mail address on the card, not only the first.
- `make debug` copies the debug APKs to `dist/` named after the app and the build date, e.g. `dsi-contacts-20261120-1432.apk`.
- Tapping a post opens it in full inside the app, with its formatting, images and clickable links, and an "Open link" button to read it on the original site. Posts whose signature fails show only the signed plain text.

### Changed
- The apps have new application ids (ending in `.contacts` and `.social`), so they install beside earlier test builds and do not take over their data.
- Each app now has its own name: Contacts and Social no longer both show the same name on the launcher.
- New launcher icons: a "DS" wordmark with a lime accent for Contacts, and the same mark in orange with broadcast arcs for Social, so the two apps are easy to tell apart.
- New installs refresh cards and feeds only on Wi-Fi (an unmetered network) and keep no card history by default; both can be changed in Settings.
- My feed shows one status: a failed sync is no longer shown next to a green "Last build OK". The provider card has a labelled "Add provider" button, "Sync now" is highlighted after a failure, and Rebuild moved into a menu.
- Timeline filters that open a menu (Language, Tags) show an arrow, so they no longer look like toggles.
- The Identity screen is simpler: Edit is an icon on the card, and "view as contacts see it", replace and remove (in red) are in its menu; "Load or create" only shows when there is no identity yet.
- The contact list no longer repeats an "Own" chip on every contact you created; the chip slot is left for statuses that need attention.
- A changed key now shows as the contact's status in the list (above "unreachable"), the warning banner has an icon and a highlighted "View changes", and "I checked it" is offered in the review dialog so a key change is looked at before it is dismissed.
- On a contact profile, tapping the status chip explains it; "Refresh now" becomes the highlighted action when the last check failed; "Endorse" asks for confirmation and explains what it does before signing.
- Network and sync errors are explained in your language (cannot connect, server not found, timeout, certificate, access denied, not found, server problem); the technical message is one tap away.
- Settings and Identity titles have breathing room, so scrolling content no longer touches the title.
- Switches in Settings have a visible outline when off, so they no longer look disabled.

### Fixed
- Calling dials the right number: an extension is no longer glued to it, `*` and `#` are kept, numbers written as `tel:` links show without the prefix, and an entry that cannot be dialled no longer offers a call.
- An unreviewed "key changed" warning on a contact is no longer cleared by the next ordinary update; only "I checked it" clears it.
- The contact editor keeps what you typed through rotation and theme or language changes, and Title and Organization are separate fields (no more comma splitting). Account dialogs and the rename field also survive rotation.
- The Timeline no longer says "No posts yet" when a filter hides everything: it keeps loading older posts, and a "no posts match" message offers Clear filters. Refreshing can no longer overlap itself or crash on an error, and "Mark all as read" only touches the filtered posts.
- A post edited while publishing is running stays queued instead of being marked as pushed, and a cancelled sync is no longer reported as a failed connection.
- Posts dated in an unreadable way no longer break the sync, vCards that start with a byte order mark are read, cards served in another charset are decoded, feeds drop control characters that made them invalid, and IPv6 or trailing-slash addresses compare equal to their plain forms.
- Rate limits, revoked tokens and deleted repositories on GitHub are shown in My feed with a clear message; export-folder deletes that fail are retried, and conflicts are no longer retried automatically.
- Bottom navigation labels no longer touch each other with large system text.
- The identity warning "No key on this device" is no longer cut off, and it offers "Restore identity key" right there.
- The notifications switch is shown off while the system blocks notifications, and turning it on asks for permission or opens the system settings.
- Posts of a newly added or individually refreshed contact appear on the timeline right away, without a full refresh.
- Adding a contact whose URL is your own identity card no longer overwrites your identity and hides the contact from the list.
- Social platform names are shown exactly as defined in the card, not capitalised.
- Long social handles or platform names no longer squeeze the value into a one-character column on a contact profile.
- Post titles with backslashes, or such as "Yes", "No", a date or "- Notes", are written to the post file in a form Jekyll reads back unchanged.
- Editing a contact in the vCard editor keeps extra e-mail and phone entries, their parameters and multi-part organisations that you did not touch.
- vCard lines with accents, CJK text or emoji are folded at 75 bytes without splitting characters.
- Importing followed feeds from an OPML file now finds feeds inside folders.
- "Use as my identity" no longer adds the same key to the card twice.
- Background refresh keeps going when one contact fails, and a failed refresh no longer erases a contact's verified status (it is shown as unreachable instead).
- You are notified when background sync stops because the account folder can no longer be accessed.
- Card, key and settings files are written safely, so a crash mid-write can no longer leave an empty or partial file; an unreadable identity key no longer crashes the app.
- Removing a contact also removes its saved history versions.
- If the system cannot list the account folder (for example a misbehaving storage provider), rebuilding the index no longer deletes every contact and post from the index, and the app no longer creates duplicate `contacts (1)` / `me (1)` folders.
- Touch targets (icon buttons, account and filter pills, colour swatches, remove-dialog checkboxes) are at least 48dp, and the add-contact checks announce pass or problem to screen readers.
- Identity loading errors are translated instead of showing English text.
- Publishing: files already sent before a failed sync are remembered, so the next sync no longer reports false conflicts; a post stays queued until every connection has it; queuing a post during a sync no longer cancels it; a feed whose first fetch failed no longer floods "new post" notices.
- WebDAV connections require https (plain http only for the device itself); GitHub template copies keep binary files and large files intact; incomplete GitHub or WebDAV listings are reported instead of causing wrong uploads.

### Added
- Scan a contact's QR code with the camera when adding a contact, and scan a key backup QR when restoring your identity key. The camera is used only to read the code; nothing is recorded or sent.
- Refreshing contacts shows a progress bar, and the summary after "Refresh all" includes how many contacts could not be checked.
- Post editor: formatting buttons (bold, italic, heading, list, quote, code, link) act on the selected text or at the cursor, Publish says why it is disabled, the HTML option is explained, and leaving with unsaved changes asks first.
- My feed: each post row shows a short excerpt of its body.
- Timeline: pull down to refresh, and an empty timeline now says why (no feeds yet, feeds that failed, or nothing published yet) with a "Refresh now" or "Add contact" button.
- Contact profiles have "Send email" and "Call" buttons under the name.
- Add contact: a Paste button fetches a copied link in one tap, a new "Scan QR image" tile reads a contact QR code from a photo or screenshot, and the disabled Save button explains what is missing.
- On a contact profile, e-mail, phone and web rows open the matching app when tapped, and a long press copies the value.
- Settings tab (both flavors): language (system default, English or Spanish), theme (system, light or dark), dynamic colour, text size and the tab to open on.
- Settings: pause background sync or restrict it to Wi-Fi for all accounts, a master switch for notifications, and a button to the system notification settings.
- Settings: optional app lock with fingerprint, face or screen lock (with a lock-after delay) and hiding the content in the app switcher and screenshots.
- Settings: choose how many versions of a contact card are kept in its history and clear the history.
- Settings: version button with an About dialog (version, clickable project link, open-source licenses).
- Contacts: long-press to select several contacts, then remove them or refresh them in one go.
- Contact profile: the three-dots button now opens a menu (Refresh, Remove contact) instead of deleting directly.
- Identity section (both flavors): see your card as others read it, edit it, share it as a QR code, load it from a file or URL or create it, and restore the private key from a backup file, text or URL.
- Remove my identity from the Identity section (the private key is only deleted if you tick the option).
- "View as contacts see it" on the Identity tab opens my card in the regular profile view.
- Share any contact as a QR code (the vCard text) from its profile.
- Contacts flavor: DSI address book backed by a folder of `.vcf` files (one folder per account, picked with the system file picker).
- Add a contact from a vCard URL (identity check against `SOURCE`, HTTPS check), from a `.vcf` file, from a tapped `.vcf` link or shared text; or create one on the phone.
- Contact list with search and All / Subscribed / Own filters; profile with keys, key status (current, rotated, deprecated, compromised), feeds and social links.
- Refresh on a schedule (every 6, 12 or 24 h, optional Wi-Fi only) or on demand, using conditional requests; the previous version of a changed card is kept in `.history/` and key changes are flagged with a "View changes" screen.
- vCard editor that keeps every property it does not show; "Use as my identity" generates an Ed25519 key kept in Android Keystore-protected storage.
- Endorse a contact (signs the contact's key and adds `X-ENDORSE` to your own card).
- Several accounts with their own name, colour, folder and refresh settings; account switcher; zip export of the account folder; rebuild index.
- Light and dark themes following the system setting.
- Unified publishing: the app now builds what each connection needs from your posts (the signed feed, assets, profile, connections and followed feeds, or the raw sources) and sends only what changed; each provider stores it its own way.
- Choose per connection where the feed, your connections (shared contact vCards) and your followed feeds (OPML) are built: on this phone or on the receiving server, within what each provider supports. Feeds built on the phone are signed with a key that never leaves it.
- Share contacts in your published connections and following list one by one; nothing is shared by default.
- Posts are Markdown files in your account folder (`posts/`, images in `assets/images/`), so syncing or backing up the folder covers them; the post list is rebuilt from the files.
- WebDAV provider (Nextcloud and others) with conditional uploads, so a change made on the server is reported instead of overwritten.
- Export folder now writes the signed feed, assets and profile (or the raw posts) into the folder you pick.
- Back up the identity key as a passphrase-encrypted file or QR code and restore it on another install; "Check my feed" fetches what you published and verifies it the way a follower would.
- Each connection shows the result of its last sync, and the scheduled refresh also syncs publishing.
- Debug builds allow plain HTTP to `10.0.2.2` (the host of an emulator) for testing; release builds never allow cleartext traffic.
- Social flavor: a timeline of the posts your contacts publish (RSS 2.0, Atom read-only), with filters (signed only, language, tag), unread marks, and a "Posts" block on each profile.
- Every post shows whether its Ed25519 signature is valid: Signed, Unsigned, Invalid signature or Revoked key, following the contact's key rotation and revocation rules.
- Social flavor: "My feed" to write posts (Markdown with preview, optional image) and publish them through a provider; drafts move through Draft, Pushed and Published and are retried in the background.
- Publishing providers: GitHub Pages (create a repository from the DSI publish template or connect an existing one, signed posts through the template workflow) and an export folder; a demo provider in debug builds.
- Profiles show who endorses a contact, counting only endorsements whose signature verifies.
- Notifications for new posts and key changes, per account and optional.
- English and Spanish; Android 13+ lists both under the app's language settings.
- Changing the refresh interval or the Wi-Fi-only option now applies at once and refreshes immediately.
- Fixed: endorsing without an identity key on the device now explains what is missing.

## [0.1.0] - 2026-11-18

First release.

### Added
- Project scaffolded from the `android-compose` template.
