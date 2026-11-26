# Screenshots

Debug builds on an emulator (1080 x 2400, light theme, English). All people, addresses and posts are fictional.

## Contacts

| Contact list | Contact profile |
| --- | --- |
| <img src="screenshots/contacts-list.png" width="270" alt="Contacts: list of three contacts with search and filters"> | <img src="screenshots/contacts-profile.png" width="270" alt="Contacts: a contact's profile with email, phone, keys and feeds"> |

| Identity | Settings |
| --- | --- |
| <img src="screenshots/contacts-identity.png" width="270" alt="Contacts: own identity card with matching key, QR sharing and key backup"> | <img src="screenshots/contacts-settings.png" width="270" alt="Contacts: appearance, language and background sync settings"> |

## Social

| Timeline | Post |
| --- | --- |
| <img src="screenshots/social-timeline.png" width="270" alt="Social: timeline of posts from followed contacts, with filters"> | <img src="screenshots/social-post.png" width="270" alt="Social: a post opened in the app, with formatting and an Open link button"> |

| Composer | My feed |
| --- | --- |
| <img src="screenshots/social-composer.png" width="270" alt="Social: writing a new post in Markdown"> | <img src="screenshots/social-my-feed.png" width="270" alt="Social: publishing status of the demo provider and a published post"> |

"My feed" uses the offline demo provider, which only debug builds offer.

## Retaking them

1. Build with `make debug` and install both APKs from `dist/`:
   `docker compose run --rm dev adb install -r dist/<file>.apk`.
2. Give each app its own account folder with fictional cards only (`contacts/<name>.vcf`, `example.org` addresses).
   Timeline posts need cards whose `X-FEED` points to a feed the emulator can reach; debug builds allow plain HTTP
   to the host at `10.0.2.2`.
3. Capture with `docker compose run --rm -T dev adb exec-out screencap -p > shot.png`.
4. Resize to 540 px wide, save here under the same names, and look at every image before committing it.
