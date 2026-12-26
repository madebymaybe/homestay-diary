# Homestay Diary

**A simple, offline-first booking manager for small homestays and villas (4–12 rooms), built to be simple and easy to use.**

Homestay Diary keeps your room bookings, arrivals, payments and availability on your own phone — no account, no sign-up and no server. It is designed for people who are comfortable with a diary and a phone call, not with dashboards: large text, high-contrast colours, big buttons and plain language ("Arriving today", "Mark paid", "Hold these dates"). It replaces the paper register and the wall calendar, and it warns you before you double-book a room.

> Status: **0.2.0**. Latest release: [v0.2.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.2.0), signed with the maintainer's release key. Previous preview: [v0.1.0 (pre-release)](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.1.0), which was debug-signed. Licensed under GPL-3.0. See [Release signing](#release-signing) for what that means when upgrading.

---

## Features

- **Today** – at a glance: who is arriving today, who is staying now, who is leaving today, and arrivals for the next 7 days. Per guest: **Call**, **WhatsApp**, **Edit** and **Mark paid** (with a confirmation showing the amount received). The screen rolls over at midnight and when you return to the app.
- **Availability grid (tape chart)** – 120 days of dates down the side, one column per room. Coloured cells show Confirmed bookings (teal), holds (amber) and blocked dates from other sources (grey). Whole-villa bookings appear as a band across every room. Tap a free night to create a booking or a one-tap hold; tap a booking to edit it. At large system font sizes the grid allows 150% text growth and scales its row heights and column widths with it, keeping two lines per guest name.
- **Add / edit booking** – whole-villa switch, room chips, check-in/check-out date pickers with a live night count, guest name and phone, adult/child steppers, total and advance in rupees with automatic balance and a "Fully paid" shortcut, booking source, status (Confirmed / Hold / Cancelled), notes. The draft survives rotation and process death; if a booking disappears before the form opens, the app says so instead of showing a blank form.
- **Clash protection** – a booking that overlaps another active booking or an external block in the same room (or anywhere in the villa) triggers a plain-language dialog. You can go back or explicitly choose **Book anyway (override)**. Editing a booking never clashes with itself.
- **Bookings list** – search by guest name or phone (searching looks across all months), filter (All, Confirmed, Hold, Balance due, Cancelled), month-by-month summary of collected, pending and total amounts.
- **Your bookings ↔ one calendar (two-way sync)** – mirrors bookings into one calendar on your phone using Android's own calendar storage (`CalendarContract`). Your phone or Google account carries it to Google Calendar or any CalDAV calendar. You can pick an existing calendar or create a phone-only "Homestay Diary" calendar (Google accounts need the calendar created in Google Calendar first; the app explains this and warns before importing a calendar that already has events). Edits made in Google Calendar come back into the app. Deletions made in the calendar are applied with a safety guard: one missing event out of several is marked Cancelled, but zero events or a large share missing cancels nothing until you confirm **Accept these deletions** in Settings. The stored connection is re-checked by account, type, name, owner and write access on every sync, and the app refuses to touch a calendar that no longer matches.
- **Booking website links (iCal)** – paste calendar links from booking websites; the app downloads them itself every 6 hours, with Google Calendar not involved. Blocked dates appear in the grid, cannot be double-booked, and are read-only. go-mmt gives one link per room, so each link is added as its own source and mapped to that room; a single property-wide link is mapped to Whole Villa. HTML login pages, truncated files and other non-calendar responses never wipe existing blocks. A valid but empty answer keeps the previous blocks on the first try and only clears them if a second consecutive fetch is also empty. Simple repeating events (daily / weekly / monthly / yearly) are expanded for the next 9 months.
- **Mirror another calendar (read-only)** – an optional fallback for sites that give no link to paste: tick another calendar (for example a Google Calendar where you subscribed to a booking site's link) to mirror its events, including repeating events, as read-only Whole Villa blocks. Updates arrive at Google's slower pace (often hours). Mirrored blocks are keyed per calendar, so two calendars with the same display name do not overwrite each other.
- **Backup and restore** – export an unencrypted JSON backup (rooms, bookings, source links, property name) to a file you choose and import it later. Import validates the whole file (dates, amounts, guest counts, text lengths, room colours) before replacing anything, runs in the background with a blocking progress state, and cleans up calendar events of bookings that are not in the backup.
- **Simple and easy to use** – body text 18–19sp, buttons 19sp semibold and at least 52–56dp tall, high-contrast light theme with a calm teal primary, dark theme following the system. No swipe gestures, no long-press-only actions and no icon-only controls without a spoken description. Calendar permission is explained in plain language; if Android stops asking, the app offers a direct button to its app settings.
- **Works without internet** – the only network request the app ever makes is fetching the iCal links you add yourself.

---

## Screenshots

<p>
  <img src="docs/screenshots/today.png" width="160" alt="Today screen: an arrival with Room, Balance, Call, WhatsApp, Edit and Mark paid buttons"> <img src="docs/screenshots/calendar-grid.png" width="160" alt="Availability calendar: free cells, a confirmed booking and Whole Villa blocked dates"> <img src="docs/screenshots/add-booking.png" width="160" alt="New booking form with room chips, dates and guest fields"> <img src="docs/screenshots/bookings.png" width="160" alt="Bookings list with search, status filters and a monthly totals summary"> <img src="docs/screenshots/settings-calendar-sync.png" width="160" alt="Settings showing a connected calendar with Sync now and Disconnect calendar">
</p>

*Screenshots from a real phone (Pixel 6a, Android 17, dark theme) with demo data: Today, Calendar (a confirmed booking plus Whole Villa blocks from an iCal source), New booking, Bookings with the December summary, and Settings with the calendar connected.*

---

## Install the APK from GitHub Releases

1. Open the [v0.2.0 release page](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.2.0) (or the [Releases page](https://github.com/madebymaybe/homestay-diary/releases) for newer releases).
2. Download `homestay-diary-0.2.0-release.apk` on your Android phone.
3. Open the downloaded file. If Android asks, allow "Install unknown apps" for your browser or file manager.
4. Open **Homestay Diary** from the app drawer.

Every push and pull request also builds a debug APK in GitHub Actions; you can download it from the workflow run's **Artifacts** section.

Requirements: Android 8.0 (API 26) or newer.

### Release signing and upgrades

- **v0.1.0** was a preview release signed with the **debug key**, for sideloading and personal use only.
- **From v0.2.0 on, GitHub releases are signed with the maintainer's release key.** The keystore is kept outside this repository (never committed); releases are built by the maintainer with `keystore.properties` or the `HOMESTAY_*` environment variables described under [Release signing](#release-signing).
- **Upgrading from v0.1.0:** the release key is different from the debug key, so Android will not install v0.2.0 over v0.1.0. First use **Settings → Backup → Export backup (JSON)** in v0.1.0, uninstall v0.1.0, install `homestay-diary-0.2.0-release.apk`, then use **Import backup (JSON)**. Bookings and sources come back from the backup; the calendar connection needs to be set again in Settings, and existing calendar events are adopted rather than duplicated.
- **Upgrading from v0.2.0 onward:** every release is signed with the same release key, so newer APKs install over older ones and keep your data.
- **For forks and local builds:** without a keystore the release build stays unsigned and the debug build uses the standard debug key. The debug key is well known, so do not distribute debug-signed builds as production releases.

---

## Build from source

You need:

- **JDK 17** (Temurin 17 is used in CI). The Gradle wrapper 8.9 and Android Gradle Plugin 8.7.3 do not support running on JDK 25; if Android Studio's bundled runtime is newer, point `JAVA_HOME` at a JDK 17.
- **Android SDK** with platform **android-36** and build-tools **36.0.0**. No `cmdline-tools` are required if these are already installed.
- The SDK location in `local.properties` (not committed):
  ```properties
  sdk.dir=C\:\\Users\\<you>\\AppData\\Local\\Android\\Sdk
  ```

Build and test (Windows PowerShell):

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17..."   # any JDK 17
$env:ANDROID_HOME = "C:\Users\<you>\AppData\Local\Android\Sdk"
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug --console=plain
```

macOS / Linux:

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=$HOME/Android/Sdk
./gradlew testDebugUnitTest lintDebug assembleDebug --console=plain
```

The debug APK is written to:

```
app/build/outputs/apk/debug/app-debug.apk
```

### Release signing

Official GitHub releases from **v0.2.0** onward are signed with the maintainer's release key; the keystore and its passwords are kept outside this repository. (v0.1.0 was debug-signed and therefore cannot be upgraded in place — see [Release signing and upgrades](#release-signing-and-upgrades).)

For forks and local builds, `assembleRelease` works without any signing setup and produces `app/build/outputs/apk/release/app-release-unsigned.apk`. To produce a signed release APK, create a keystore **outside the repository** and provide its details either in a git-ignored `keystore.properties` in the repo root:

```properties
storeFile=C\:\\keys\\homestay-diary-release.jks
storePassword=…
keyAlias=homestay-diary
keyPassword=…
```

or through environment variables `HOMESTAY_KEYSTORE_FILE`, `HOMESTAY_KEYSTORE_PASSWORD`, `HOMESTAY_KEY_ALIAS`, `HOMESTAY_KEY_PASSWORD`. When all four values are present the release build is signed with that key; when any is missing it stays unsigned. Never commit a keystore or `keystore.properties` (both are ignored by `.gitignore` and `.jks`/`.keystore` files are already excluded).

### Database and migrations

Room schema JSON is exported to `app/schemas/` on every build (`AppDatabase`), so migrations can be reviewed like code. Database **version 2** adds the `deleted_bookings` tombstone table, `ical_feeds.emptyStreak`, and `external_blocks.sourceKey`; `MIGRATION_1_2` upgrades existing v1 installs in place. Imported bookings are re-queued and old event links are rebuilt by the next calendar sync.

### Tech stack

| Piece | Version / choice |
| --- | --- |
| Gradle wrapper | 8.9 |
| Android Gradle Plugin | 8.7.3 |
| Kotlin + Compose compiler plugin | 2.0.21 |
| Compose BOM | 2024.12.01 (Material 3) |
| compileSdk / targetSdk / minSdk | 36 / 36 / 26 |
| Room + KSP | 2.6.1 + 2.0.21-1.0.28 |
| WorkManager | 2.10.0 |
| UI | Jetpack Compose Material 3, simple state-based navigation |
| DI | none (manual `AppContainer`) |

---

## Booking website links (iCal)

External sources work with **iCal / ICS calendar links**. Open the app → **Settings → Booking website links (iCal)** → **Add booking source**. A sheet titled **Add a booking website link** opens: give it a name (for example `go-mmt`), paste the link, choose which room it blocks (or **Whole Villa**) and tap **Add source**. The app fetches it immediately and then every 6 hours (and whenever you press **Fetch now** or **Sync now**); Google Calendar is not involved in this path.

**go-mmt gives one link per room.** Add each room's link as a separate source and map it to that room. If you have a single link that covers the whole property, add it once and map it to **Whole Villa**.

- **Airbnb** – in your hosting account, open a listing's calendar → Availability settings → **Sync calendars** → **Export calendar** and copy the iCal link.
- **Booking.com** – in the extranet, open **Calendar** → **Sync calendars** (or "Connect to other calendars") → export the iCal link.
- **MakeMyTrip / Goibibo / go-mmt** – there is no universally available self-serve iCal link. Many properties only get one from their account manager or extranet, and some do not offer one at all.
  - If your host or account manager has given you one or more calendar links, paste each one under **Booking website links (iCal)** and choose its room (or **Whole Villa** for a single property-wide link). For go-mmt, add the per-room links separately and map each to its room.
  - If the link is a subscription and you cannot paste it here, **subscribe to it in Google Calendar** (or another calendar app on the phone), then come back here → **Mirror another calendar (read-only)** → tick that calendar. Its events, including repeating events, are mirrored as grey Whole Villa blocks so you cannot double-book. Use this only as a fallback: updates arrive at Google's slower pace (often hours), and every event blocks the Whole Villa.
  - If no link is available, add the go-mmt reservations by hand as soon as you receive them.

**What to expect from external feeds**

- Feeds usually contain **blocked dates only**. Guest names, phone numbers and amounts are often missing (displayed as "(no guest name in feed)").
- Some sites update their feed with a delay (minutes to hours). Do not treat an external feed as instant confirmation of a new booking.
- You can map each link to one room or to the whole villa. A link mapped to the whole villa blocks every room.
- **Safety checks:** if the link returns an HTML login page, an error page, an incomplete file or any body that is not a complete iCalendar (`BEGIN:VCALENDAR` … `END:VCALENDAR`), the app keeps the previous blocked dates and shows a plain-language error. If a valid answer contains zero events, the first such answer keeps the previous blocks with a notice; only a second consecutive empty answer clears them. This protects you from a temporary glitch wiping your calendar.
- **Repeating events** with `RRULE` using `DAILY`, `WEEKLY` (including `BYDAY`), `MONTHLY` or `YEARLY`, with `INTERVAL`, `COUNT` and `UNTIL`, are expanded for the next 9 months, capped at 2,000 events per source. Exceptions (`RECURRENCE-ID`) are skipped, and rules the app cannot expand (for example hourly rules) keep only the first date and show a notice on the source card.
- **Fetch now** re-downloads a feed. Errors (wrong link, no internet, server down) are shown on the source card and never crash the app.
- Calendar links may contain a private token, so they are hidden in Settings (only scheme and host are shown) until you tap **Show link**.

**When feeds are fetched:** the 6-hourly background worker and manual **Sync now** fetch every enabled source. App start only refreshes sources that were never fetched or are older than 30 minutes, and skips the refresh entirely if the last full sync finished cleanly in the last 5 minutes. A sync that ended in a warning, an unreadable calendar, a "needs reconnect" state, a failed push or a failed feed does not start that 5-minute gate, so the next start retries.

---

## Calendar sync: how it works

- The app writes **all-day events** (UTC dates, check-out exclusive) into one calendar you choose or create via **Settings → Your bookings ↔ one calendar → Connect calendar**. This is the only Settings section that writes to Google Calendar or CalDAV.
- Event title: `Guest Name · Room 1` or `Guest Name · Whole Villa`. Guest names may themselves contain ` · `; the room suffix is resolved from the right using the active room names (longest match first), otherwise the last separator is used.
- Event description: a readable summary (phone, check-in/out, nights, guests, total/advance/balance, source, notes) followed by a small machine footer:
  ```
  --- homestay diary ---
  hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED;total=5000;advance=2000;adults=2;children=1;source=CALL
  ```
- If you edit an event in Google Calendar (title, dates, availability busy/tentative, or the readable fields/footer), the app updates the matching booking on the next sync. If the `Phone:` or `Notes:` lines are missing from an edited event, the app keeps the existing phone and notes instead of blanking them. Cancelling a booking in the app deletes its event.
- **Deleting events in the calendar:** if you delete an event in Google Calendar while the app has other bookings whose events are missing, the app protects you from mass cancellation: one missing event out of several is marked Cancelled, but zero events or a large share missing (more than 25% of linked bookings, and more than one) shows a warning and cancels nothing. If you really deleted those events, open **Settings → Your bookings ↔ one calendar** after the warning and press **Accept these deletions (cancel N)**; a confirmation dialog explains that the missing bookings will be marked Cancelled, and only then does the app cancel them.
- Events created directly in the connected calendar (without the footer) are imported as new bookings. If the title ends with ` · <room name>`, they go to that room; ` · Whole Villa` or an unknown suffix goes to Whole Villa (with a note for an unknown room name). Their source is set to "Other". Duplicate events carrying the same footer id are cleaned up: the linked event is kept and extras are deleted.
- **Choosing a calendar:** every event already in a calendar is imported the first time you sync it, so the connect dialog shows how many events each writable calendar contains and asks for explicit confirmation before using a calendar that is not empty. **Never pick the same calendar that holds a booking website's subscription** — its events would be imported as your bookings. Booking website links, including go-mmt's one-link-per-room feeds, belong under **Booking website links (iCal)**, not here: add each go-mmt room link separately and choose its room, and map a single property-wide link to Whole Villa. Third-party apps generally cannot create calendars inside Google accounts, so the app only offers "Create Homestay Diary calendar" for phone-only (local) accounts; for Google accounts it asks you to create a separate "Homestay Diary" calendar in Google Calendar first and then pick it here. If no writable calendar exists at all, a phone-only calendar can be created as a fallback.
- **Deletion safety:** deleting a booking writes the row delete and a tombstone in one database transaction, then removes the calendar event. If the event cannot be removed right away (calendar disconnected, permission off, provider error), the tombstone survives. Later syncs delete any event whose event id or footer booking id matches a tombstone and never import it as a new booking. Disconnecting and reconnecting — even to the same calendar — cannot resurrect a deleted booking. To stop tombstones piling up forever, each sync first forgets tombstones older than 30 days that do **not** belong to the currently connected calendar; tombstones for the connected calendar are never aged out while their event is still unconfirmed.
- **Out-of-sync protection:** if a successful calendar read suddenly shows zero events while active bookings are linked, or more than 25% of linked events (and more than one) are missing, the app cancels nothing, shows "Calendar looks out of sync — no bookings were cancelled. Sync again to check, or accept these deletions only if you really deleted them in your calendar.", and does not record a successful sync time. When this warning was the last sync result, Settings shows the same message with an **Accept these deletions (cancel N)** button and a confirmation dialog; accepting re-runs the cancellation ignoring the guard. A read error (null cursor) is a complete no-op.
- **Connection identity:** the calendar's account, account type, display name, owner and write access are saved when you connect and re-checked on every push and sync. If the calendar row no longer matches (for example after a phone migration or restore), the app refuses to read, push, import or cancel anything from it, and Settings shows a **Reconnect calendar** button.
- **Concurrent edits:** every booking mutation runs under the same lock as calendar sync, and sync-state writes are compare-and-set on the booking's update time. If a booking changes while a calendar write is in flight, the newer revision is pushed again — an edit is never silently marked as synced.
- Sync runs when the first screen opens (once per process, non-blocking), when you press **Sync now / Sync pending bookings**, after every booking save, and every 6 hours through WorkManager. Calendar sync itself needs no internet; the phone's calendar account does the syncing in the background.

> Note: the app stores its sync fingerprint in the event's normal title/description/availability fields, not in CalendarContract extended properties, because extended properties are not synced to Google servers.

---

## Backup and restore

- **Export backup (JSON)** asks for confirmation first (the file contains guest names, phone numbers, amounts and source links), then writes `homestay-diary-backup-YYYY-MM-DD.json` to a location you pick. It contains rooms, bookings, external source links (including URLs) and the property name. The file is **not encrypted** — keep it somewhere safe.
- **Import backup (JSON)** reads and validates the complete file first, then asks **"Replace all current data?"**. While it works, a blocking progress dialog stays up; the work runs in the ViewModel so switching tabs or rotating the phone does not cancel it. The result is shown as a persistent message in the Backup card until dismissed.
- Validation rejects corrupted files, wrong apps, newer formats, dates outside 2000–2100, stays longer than 3,650 nights, amounts outside 0–10,00,00,000, unreasonable guest counts, over-long text, unknown room references and room colours outside the accessibility palette.
- Data and property name are replaced inside the calendar and external-source locks. Bookings that were linked to the connected calendar but are **not** in the backup have their events removed (or tombstoned if removal has to wait for the next sync), so the sync right after an import cannot import them back as new bookings. Restored active bookings get fresh calendar links and are re-pushed; if an event with the same footer id already exists in the connected calendar, it is adopted instead of duplicated. Tombstones for restored ids are cleared. Existing events in the calendar that belong to bookings still present in the backup are not deleted.
- Calendar connection details, sync state and mirrored external blocked dates are not part of the backup.

---

## Privacy

Homestay Diary has **no servers, no accounts, no login, no analytics and no ads**.

- All rooms, bookings and settings stay in the app's private database on your phone.
- **Android cloud backup and device-to-device transfer are disabled** (`allowBackup="false"` plus backup/data-extraction rules excluding everything), so guest details are not sent to Google Drive backup. Use the in-app backup export to move data deliberately; the exported JSON is unencrypted and contains guest details and source links.
- Calendar sync uses Android's calendar storage and your own calendar account; the app never calls Google APIs.
- The only internet requests are downloads of the iCal links you add yourself (or sync performed by your phone's calendar account). Legacy `http://` links are allowed for older booking/OTA sources, but plain HTTP is not encrypted — prefer `https://` whenever the source offers it.
- Calendar permission is used only to read/write the calendar you connect and optionally read other calendars you tick for mirroring.

See [PRIVACY.md](PRIVACY.md) for the full statement.

---

## Limitations (0.2.0)

- **No cloud sync of the app's own database** — the calendar is the sync mirror. Two phones do not share bookings except through events in a shared calendar.
- **OTA feeds**: external sites may update their iCal links with a delay; go-mmt / Goibibo / MakeMyTrip feeds usually do not include guest names, phone numbers or amounts. Feeds that return HTML, error pages or incomplete files are rejected safely, and a first empty answer keeps the previous blocks.
- **Repeating events in iCal feeds** support `DAILY`, `WEEKLY` (with `BYDAY`), `MONTHLY` and `YEARLY` with `INTERVAL`, `COUNT` and `UNTIL`, bounded to the next 9 months and 2,000 events per source. Exceptions (`RECURRENCE-ID`) are skipped, and rules such as hourly repeats are not expanded (only the first date is blocked and a notice is shown).
- **Device calendar mirroring** uses `CalendarContract.Instances`, so repeating events and their exceptions are expanded for roughly the next 9 months. All mirrored events block the **Whole Villa** (there is no per-calendar room mapping). Changes beyond 9 months are picked up as time moves forward.
- **Calendar sync `AVAILABILITY`** is treated as Hold only when `TENTATIVE`; any other value is Confirmed.
- **Unknown room names** in imported calendar events are saved as Whole Villa with a note, so they still block the property safely.
- **Google account calendars** cannot be created by the app; create the "Homestay Diary" calendar in Google Calendar and pick it in the app, or use a phone-only calendar.
- **No recurring bookings, no invoices/PDF, no GST reports, no multi-property support yet.**
- **UI strings are English only and hard-coded in Kotlin** for now (a future refactor will move them to string resources with translations).
- **Release signing history:** v0.1.0 was debug-signed. From v0.2.0 on, GitHub releases are signed with the maintainer's release key, so v0.2.0 must be installed as a fresh install after exporting/importing a backup from v0.1.0; later releases upgrade in place (see [Release signing and upgrades](#release-signing-and-upgrades)).
- Android 10+ restricts background app starts, but the app does not rely on them; sync runs through WorkManager.

---

## Roadmap

- [ ] Hindi and other Indian language UI strings, moved into Android string resources
- [ ] Printable/shareable booking confirmation and simple receipt (PDF or image)
- [ ] Advanced conflict override audit note and day-level notes/reminders
- [ ] Optional recurring blocks (e.g. owner-use weekends) and owner-stay mode
- [ ] CSV export of monthly collections
- [ ] Per-calendar room mapping for mirrored device calendars; `BYSETPOS`/ordinal `BYDAY` and `RECURRENCE-ID` overrides for iCal feeds
- [ ] Google Drive / user-chosen folder automatic backup

---

## Tests

185 pure-JVM unit tests cover the logic that must never break, including in-memory fakes for the calendar sync, external source and backup restore logic:

- calendar grid row builder (free days, multi-night and clipped ranges, Whole Villa bookings and blocks, unit blocks, booking-over-block precedence, earliest start then lowest-id tie-breaks, cancelled/unknown-unit/out-of-window items, zero day count, precomputed date labels)
- overlap and conflict rules (half-open intervals, whole villa, external blocks, cancelled bookings, editing self-exclusion)
- nights, balances, advance clamping and monthly collected/pending/total sums
- Indian rupee formatting and phone normalisation for `tel:` and `wa.me`
- iCal parsing (folding, all-day, timed, TZID, missing DTEND, METHOD:CANCEL, escaped text) and validation of HTML/truncated/header-only bodies
- RRULE expansion (daily interval, weekly COUNT/UNTIL/BYDAY, monthly, yearly leap day, horizon bounds, instance cap, unsupported rules, RECURRENCE-ID)
- calendar description encoding/parsing, tolerant parsing, guest names containing ` · `, sync signatures
- tombstoned deletions (footer and event-id matching, failed deletes, disconnect + reconnect, 30-day age pruning that never touches the connected calendar), duplicate footer-id cleanup, empty/mass-missing calendar guards, the confirmed **Accept these deletions** override, concurrent-edit compare-and-set push, calendar identity refusal
- external feed safety (HTML/truncated bodies keep blocks, two-empty rule, warnings), targeted enable toggle that preserves fetch results, stale-vs-forced fetching, per-calendar source keys
- startup freshness gate: only clean syncs advance `lastSyncRunAt` (warnings, reconnect-needed, unreadable calendars, failed pushes and failed feeds do not)
- backup validation and round trip, backup restore cleanup and tombstone reconciliation
- epoch-day ↔ UTC calendar millis mapping, timed-event day rounding, and CalendarContract.Instances row mapping

```bash
./gradlew testDebugUnitTest
```

---

## License

Homestay Diary is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** as published by the Free Software Foundation. See [LICENSE](LICENSE) for the full text.

This program is distributed in the hope that it will be useful, but **without any warranty**; without even the implied warranty of merchantability or fitness for a particular purpose.
