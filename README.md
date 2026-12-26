# Homestay Diary

**A simple, offline-first booking manager for small homestays and villas (4–12 rooms), built to be simple and easy to use.**

Homestay Diary keeps your room bookings, arrivals, payments and availability on your own phone — no account, no sign-up and no server. It is designed for people who are comfortable with a diary and a phone call, not with dashboards: large text, high-contrast colours, big buttons and plain language ("Arriving today", "Mark paid", "Hold these dates"). It replaces the paper register and the wall calendar, and it warns you before you double-book a room.

> Status: **0.3.0**. Latest release: [v0.3.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.3.0), signed with the maintainer's release key. Earlier releases: [v0.2.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.2.0) (release-signed) and [v0.1.0 (pre-release)](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.1.0) (debug-signed). Licensed under GPL-3.0. See [Release signing](#release-signing) for what that means when upgrading.

---

## Features

- **Today** – at a glance: who is arriving today, who is staying now, who is leaving today, and arrivals for the next 7 days. Per guest: **Call**, **WhatsApp**, **Edit** and **Mark paid** (with a confirmation showing the amount received). The screen rolls over at midnight and when you return to the app.
- **Availability grid (tape chart)** – 120 days of dates down the side, one column per room. Coloured cells show Confirmed bookings (teal), holds (amber) and blocked dates from other sources (grey). Whole-villa bookings appear as a band across every room. Tap a free night to create a booking or a one-tap hold; tap a booking to edit it. At large system font sizes the grid allows 150% text growth and scales its row heights and column widths with it, keeping two lines per guest name.
- **Add / edit booking** – whole-villa switch, room chips, check-in/check-out date pickers with a live night count, guest name and phone, adult/child steppers, total and advance in rupees with automatic balance and a "Fully paid" shortcut, booking source, status (Confirmed / Hold / Cancelled), notes. The draft survives rotation and process death; if a booking disappears before the form opens, the app says so instead of showing a blank form.
- **Clash protection** – a booking that overlaps another active booking or an external block in the same room (or anywhere in the villa) triggers a plain-language dialog. You can go back or explicitly choose **Book anyway (override)**. Editing a booking never clashes with itself.
- **Bookings list** – search by guest name or phone (searching looks across all months), filter (All, Confirmed, Hold, Balance due, Cancelled), month-by-month summary of collected, pending and total amounts.
- **Your bookings ↔ your calendars (two-way sync)** – mirrors bookings into calendars on your phone using Android's own calendar storage (`CalendarContract`). **Each room can have its own calendar**, and an optional **shared calendar** holds every booking. Your phone or Google account carries them to Google Calendar or any CalDAV calendar. A room booking is copied to that room's calendar and to the shared calendar; a whole-villa booking is copied to every connected calendar; other rooms' calendars are left alone. You can pick an existing calendar or create a phone-only "Homestay Diary — <room>" calendar (Google accounts need calendars created in Google Calendar first; the app explains this and warns before importing a calendar that already has events). Edits made in any connected calendar come back into the app and are copied to the other connected calendars for that booking. Deletions made in a calendar are applied with a per-calendar safety guard: one missing event out of several is marked Cancelled, but zero events or a large share missing in that calendar cancels nothing until you confirm **Accept these deletions** in Settings. Each stored connection is re-checked by account, type, name, owner and write access on every sync, and the app refuses to touch a calendar that no longer matches.
- **Two-way sync with go-mmt** – Google Calendar can sit in the middle: create one Google calendar per room, connect each one in Settings, and paste that room's **Secret address in iCal format** into go-mmt's Import calendar step. go-mmt then sees your direct bookings and you see go-mmt's blocks. See [Two-way sync with go-mmt](#two-way-sync-with-go-mmt-google-calendar-in-the-middle).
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

> **Note:** The Settings screenshot above is from **v0.2.0** and shows the old single-calendar card ("Your bookings ↔ one calendar"). In v0.3.0 Settings shows **Your bookings ↔ your calendars** with one row per room plus an optional shared calendar. The other screenshots are unchanged by the multi-calendar update.

---

## Install the APK from GitHub Releases

1. Open the [v0.3.0 release page](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.3.0) (or the [Releases page](https://github.com/madebymaybe/homestay-diary/releases) for newer releases).
2. Download `homestay-diary-0.3.0-release.apk` on your Android phone.
3. Open the downloaded file. If Android asks, allow "Install unknown apps" for your browser or file manager.
4. Open **Homestay Diary** from the app drawer.

Every push and pull request also builds a debug APK in GitHub Actions; you can download it from the workflow run's **Artifacts** section.

Requirements: Android 8.0 (API 26) or newer.

### Release signing and upgrades

- **v0.1.0** was a preview release signed with the **debug key**, for sideloading and personal use only.
- **From v0.2.0 on, GitHub releases are signed with the maintainer's release key.** The keystore is kept outside this repository (never committed); releases are built by the maintainer with `keystore.properties` or the `HOMESTAY_*` environment variables described under [Release signing](#release-signing).
- **Upgrading from v0.1.0:** the release key is different from the debug key, so Android will not install v0.2.0 over v0.1.0. First use **Settings → Backup → Export backup (JSON)** in v0.1.0, uninstall v0.1.0, install `homestay-diary-0.2.0-release.apk`, then use **Import backup (JSON)**. Bookings and sources come back from the backup; the calendar connection needs to be set again in Settings, and existing calendar events are adopted rather than duplicated.
- **Upgrading from v0.2.0 onward:** every release is signed with the same release key, so newer APKs (including v0.3.0) install over older ones and keep your data. v0.3.0 migrates an existing single connected calendar into the new shared-calendar slot automatically; room calendars can then be connected one by one.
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

### Releasing (maintainers)

GitHub releases are produced by `.github/workflows/release.yml`, triggered by pushing a `v*` tag (for example `v0.3.0`):

1. The workflow runs the unit tests and lint, builds a signed `assembleRelease`, verifies the APK signature with `apksigner`, and publishes `homestay-diary-<version>-release.apk` on the release with generated notes.
2. Signing comes from repository secrets `HOMESTAY_KEYSTORE_BASE64` (base64 of the `.jks` file), `HOMESTAY_KEYSTORE_PASSWORD`, `HOMESTAY_KEY_ALIAS` and `HOMESTAY_KEY_PASSWORD`. They map to the same `HOMESTAY_KEYSTORE_FILE`/`HOMESTAY_KEYSTORE_PASSWORD`/`HOMESTAY_KEY_ALIAS`/`HOMESTAY_KEY_PASSWORD` environment variables used locally. Without all four the release build stays unsigned.
3. After the workflow finishes, the maintainer can refine the release notes with `gh release edit <tag> --notes-file <file>`.
4. For a local signed release use `keystore.properties` or the same `HOMESTAY_*` environment variables (see [Release signing](#release-signing)).
5. **Never commit** the keystore or `keystore.properties`. Keep the release keystore and its passwords in a secure **offline backup**: it is the only key that lets future releases upgrade v0.2.0+ installs in place.

### Database and migrations

Room schema JSON is exported to `app/schemas/` on every build (`AppDatabase`), so migrations can be reviewed like code. Database **version 2** adds the `deleted_bookings` tombstone table, `ical_feeds.emptyStreak`, and `external_blocks.sourceKey`. Database **version 3** adds the per-calendar tables `booking_events` (one row per booking per connected calendar slot, primary key `bookingId` + `slotKey`; rows of disconnected slots are kept as parked links) and `deleted_booking_events` (one deletion tombstone per booking per calendar, primary key `bookingId` + `calendarId`); `MIGRATION_1_2` and `MIGRATION_2_3` upgrade existing installs in place. Connected calendar slots live in SharedPreferences (`calendar_slots_v3`); on first launch after upgrading, the old single `calendar_id` preference becomes the shared-calendar slot, and any legacy `bookings.calendarEventId` / `deleted_bookings.calendarId` links are copied into the new per-slot tables once, idempotently, and never rewritten. The migration waits until a shared calendar is connected; v0.2 tombstones that had no event id (deleted while disconnected) are preserved immediately as an "unknown event" row (`calendarId = -1`, `eventId = -1`) so their booking ids stay suppressed until an event with that footer id is actually deleted or the row expires after 30 days.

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

## Two-way sync with go-mmt (Google Calendar in the middle)

go-mmt can both **read** a calendar from the room's listing and **export** its reservations. The app uses Google Calendar as the meeting point so your direct bookings reach go-mmt and go-mmt's blocks reach the app. The same steps are in the app under **Settings → Your bookings ↔ your calendars → How to connect go-mmt (two-way sync)**.

1. In **Google Calendar on the web**, create one calendar per room, for example `HD — Room 1`, `HD — Room 2`. Keep a separate shared calendar (for example `HD — All bookings`) only if you want one overview of every booking.
2. Open that Google calendar's **Settings and sharing** and copy the **Secret address in iCal format** (under "Integrate calendar"). Do **not** use the public calendar address: the events contain guest phone numbers and amounts. If you are ever forced to make a calendar public, set its access to **See only free/busy (hide details)** so guest details are not exposed.
3. In this app, open **Settings → Your bookings ↔ your calendars → Connect calendar for Room 1** and pick that room's Google calendar. Repeat for each room (and, optionally, the shared calendar). The app copies that room's bookings into that room's calendar and reads changes made there back into the app.
4. In **go-mmt**, open that room's **Import calendar** step and paste the room's Google **Secret iCal address**. go-mmt now sees your direct bookings for that room as blocked dates.
5. **Better, where available:** also paste each room's go-mmt **export** link under **Booking website links (iCal)** and map it to that room. The app then fetches go-mmt directly and does not depend on Google's refresh timing. Do **not** also subscribe go-mmt's export into the same Google calendar used in step 3 — its blocks would come back twice or be treated as bookings.
6. **Timing:** allow a few hours for go-mmt to re-fetch the calendar. For same-day direct bookings, still message go-mmt manually. **Holds block go-mmt too**: a direct booking for one room blocks that room's dates in go-mmt, and a whole-villa booking blocks every room.

---

## Calendar sync: how it works

- The app writes **all-day events** (UTC dates, check-out exclusive) into the calendars you connect under **Settings → Your bookings ↔ your calendars**. There is one slot per active room and one optional **shared calendar** for every booking. A booking is copied to its room's calendar (or, for a whole-villa booking, every connected room's calendar) and to the shared calendar when one is connected; other rooms' calendars are never touched. This is the only Settings section that writes to Google Calendar or CalDAV.
- **Moving or cancelling a booking:** moving a booking from Room 1 to Room 2 removes its event from Room 1's calendar and writes it to Room 2's and the shared calendar. Cancelling deletes its events from every connected calendar. If the old calendar is unreachable at that moment, the copy is removed as soon as that calendar syncs again.
- **Several calendars, one truth:** every booking keeps a separate link per connected calendar. A calendar that is not connected — or no longer passes its identity check — is skipped; the other calendars keep syncing. A booking stays queued as "not fully synced" until every connected calendar it belongs in has its copy.
- Event title: `Guest Name · Room 1` or `Guest Name · Whole Villa`. Guest names may themselves contain ` · `; the room suffix is resolved from the right using the active room names (longest match first), otherwise the last separator is used.
- Event description: a readable summary (phone, check-in/out, nights, guests, total/advance/balance, source, notes) followed by a small machine footer:
  ```
  --- homestay diary ---
  hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED;total=5000;advance=2000;adults=2;children=1;source=CALL
  ```
- If you edit an event in any connected calendar (title, dates, availability busy/tentative, or the readable fields/footer), the app updates the matching booking on the next sync and copies the change to the other connected calendars for that booking. If the `Phone:` or `Notes:` lines are missing from an edited event, the app keeps the existing phone and notes instead of blanking them. Cancelling a booking in the app deletes its events from every connected calendar.
- **Deleting events in the calendar:** deletions are judged per calendar. If you delete an event in a room's calendar while the app has other linked bookings in that same calendar, the app protects you from mass cancellation: one missing event out of several is marked Cancelled (and its copies in the other calendars are deleted), but zero events in that calendar or a large share missing (more than 25% of its linked bookings, and more than one) shows a warning and cancels nothing for that calendar. Emptying one room's calendar has no effect on other calendars. If you really deleted those events, open **Settings → Your bookings ↔ your calendars** after the warning and press **Accept these deletions (cancel N)**; a confirmation dialog explains that the missing bookings will be marked Cancelled, and only then does the app cancel them.
- Events created directly in a connected calendar (without the footer) are imported as new bookings and copied to the booking's other connected calendars in the same sync. In a **room calendar**, a new event always belongs to that room, whatever its title says. In the **shared calendar**, if the title ends with ` · <room name>` it goes to that room; ` · Whole Villa` or an unknown suffix goes to Whole Villa (with a note for an unknown room name). Their source is set to "Other". A matching footer id is adopted and updated in place, so reconnecting a calendar or restoring a backup never duplicates events. Duplicate events carrying the same footer id within one calendar are cleaned up: the linked event (or the first) is kept and extras are deleted. A footer id in a calendar where that booking does not belong is left untouched.
- **Choosing a calendar:** every event already in a calendar is imported the first time you sync it, so the connect dialog shows how many events each writable calendar contains and asks for explicit confirmation before using a calendar that is not empty. Each calendar can be connected to only one slot: calendars already used by another room or the shared slot are not offered, and connecting a calendar that is already in use by another slot is rejected with a plain-language message instead of silently moving it. **Never pick the same calendar that holds a booking website's subscription** — its events would be imported as your bookings. Booking website links, including go-mmt's one-link-per-room feeds, belong under **Booking website links (iCal)**, not here: add each go-mmt room link separately and choose its room, and map a single property-wide link to Whole Villa. Third-party apps generally cannot create calendars inside Google accounts, so the app only offers **Create "Homestay Diary — <room>" calendar** (or **Create "Homestay Diary" calendar** for the shared slot) for phone-only (local) accounts; for Google accounts it asks you to create a separate "Homestay Diary — <room>" calendar in Google Calendar first and then pick it here. If no writable calendar exists at all, a phone-only calendar can still be created with **Create a phone-only calendar** as a fallback.
- **Deletion safety:** deleting a booking writes the row delete, its links and one tombstone row per affected calendar (`deleted_booking_events`) plus a marker in `deleted_bookings` in one database transaction, then removes the calendar events. If an event cannot be removed right away (calendar disconnected, permission off, provider error), its tombstone survives. Later syncs delete any event whose event id or footer booking id matches a pending tombstone and never import it as a new booking. **Disconnect → delete → reconnect cannot resurrect a booking:** disconnecting a slot leaves its links parked (they are not deleted), so deleting a booking while that calendar is disconnected still writes a tombstone row for it. If you reconnect that same calendar within 30 days, its orphan event is deleted; if you never reconnect, the row simply expires after 30 days. Reconnecting or removing a slot — even the same calendar — never resurrects a deleted booking. A pending tombstone row is only treated as confirmed deleted when the calendar read is trustworthy: a zero-event read while the calendar still has pending tombstone rows changes nothing, and a partial read does not confirm more than a small minority (25%, and more than one) of those rows. To stop tombstones piling up forever, each sync forgets per-calendar tombstones older than 30 days that do **not** belong to a currently connected calendar; tombstones for connected calendars are never aged out while their event is still unconfirmed. A marker is removed once no calendar tombstone remains for that booking.
- **Out-of-sync protection:** if a successful calendar read of a slot suddenly shows zero events while active bookings are linked in that slot, or more than 25% of that slot's linked events (and more than one) are missing, the app cancels nothing for that slot, shows "Calendar looks out of sync — no bookings were cancelled. Sync again to check, or accept these deletions only if you really deleted them in your calendar.", and does not record a successful sync time. When this warning was the last sync result, Settings shows the same message with an **Accept these deletions (cancel N)** button and a confirmation dialog; accepting re-runs the sync with the guard bypassed **only for the calendar slot(s) that produced that warning** — another calendar that happens to look empty meanwhile stays protected. A read error (null cursor) skips that whole slot as a no-op — no cancellations, no cleanup, no imports — while other calendars keep syncing.
- **Connection identity:** each slot's calendar account, account type, display name, owner and write access are saved when you connect and re-checked on every push and sync. If a calendar row no longer matches (for example after a phone migration or restore), that slot is skipped — the app refuses to read, push, import or cancel anything from it — while other slots continue. Settings shows a per-slot "needs reconnecting" message with **Change calendar** and **Disconnect** buttons for that slot.
- **Concurrent edits:** every booking mutation runs under the same lock as calendar sync, and sync-state writes are compare-and-set on the booking's update time. If a booking changes while a calendar write is in flight, the newer revision is pushed again to every target calendar — an edit is never silently marked as synced.
- **Renaming a room** refreshes the event title (`Guest · New Room Name`) in that room's calendar and in the shared calendar on the next sync, even though the booking's dates and amounts did not change.
- **Disconnecting and reconnecting a calendar:** **Disconnect** only removes the slot from Settings. Events already in that calendar are left there, and the slot's links are kept as parked links. Reconnecting the same calendar (**Connect calendar** / **Change calendar**) adopts those events instead of duplicating them. If you pick a *different* calendar for the slot, the parked link is replaced by the new calendar's event and the old calendar is left untouched.
- Sync runs when the first screen opens (once per process, non-blocking), when you press **Sync now** in Settings, after every booking save, and every 6 hours through WorkManager. Calendar sync itself needs no internet; the phone's calendar account does the syncing in the background. **Sync now** is always available in Settings, even with no connected calendars, because it also fetches booking website links and mirrors device calendars.

> Note: the app stores its sync fingerprint in the event's normal title/description/availability fields, not in CalendarContract extended properties, because extended properties are not synced to Google servers.

---

## Backup and restore

- **Export backup (JSON)** asks for confirmation first (the file contains guest names, phone numbers, amounts and source links), then writes `homestay-diary-backup-YYYY-MM-DD.json` to a location you pick. It contains rooms, bookings, external source links (including URLs) and the property name. The file is **not encrypted** — keep it somewhere safe.
- **Import backup (JSON)** reads and validates the complete file first, then asks **"Replace all current data?"**. While it works, a blocking progress dialog stays up; the work runs in the ViewModel so switching tabs or rotating the phone does not cancel it. The result is shown as a persistent message in the Backup card until dismissed.
- Validation rejects corrupted files, wrong apps, newer formats, dates outside 2000–2100, stays longer than 3,650 nights, amounts outside 0–10,00,00,000, unreasonable guest counts, over-long text, unknown room references and room colours outside the accessibility palette.
- Data and property name are replaced inside the calendar and external-source locks. Bookings that were linked to any calendar but are **not** in the backup have their events removed from every connected slot where they exist (or tombstoned per calendar if removal has to wait for the next sync or the slot is disconnected), so the sync right after an import cannot import them back as new bookings. Restored active bookings have their links cleared and are queued to be pushed to every connected slot; if an event with the same footer id already exists in a connected calendar, it is adopted instead of duplicated. Tombstones for restored ids are cleared. Existing events in a calendar that belong to bookings still present in the backup are not deleted.
- Calendar connection details (including the per-room slots), sync state and mirrored external blocked dates are not part of the backup.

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

## Limitations (0.3.0)

- **No cloud sync of the app's own database** — the calendars are the sync mirror. Two phones do not share bookings except through events in a shared calendar (for example the shared calendar shared with family in Google Calendar, or a room calendar shared with a co-host).
- **OTA feeds**: external sites may update their iCal links with a delay; go-mmt / Goibibo / MakeMyTrip feeds usually do not include guest names, phone numbers or amounts. Feeds that return HTML, error pages or incomplete files are rejected safely, and a first empty answer keeps the previous blocks.
- **Repeating events in iCal feeds** support `DAILY`, `WEEKLY` (with `BYDAY`), `MONTHLY` and `YEARLY` with `INTERVAL`, `COUNT` and `UNTIL`, bounded to the next 9 months and 2,000 events per source. Exceptions (`RECURRENCE-ID`) are skipped, and rules such as hourly repeats are not expanded (only the first date is blocked and a notice is shown).
- **Device calendar mirroring** uses `CalendarContract.Instances`, so repeating events and their exceptions are expanded for roughly the next 9 months. All mirrored events block the **Whole Villa** (there is no per-calendar room mapping). Changes beyond 9 months are picked up as time moves forward.
- **Calendar sync `AVAILABILITY`** is treated as Hold only when `TENTATIVE`; any other value is Confirmed.
- **Unknown room names** in imported calendar events are saved as Whole Villa with a note, so they still block the property safely.
- **Google account calendars** cannot be created by the app; create one "Homestay Diary — <room>" calendar per room (and optionally a shared "Homestay Diary" calendar) in Google Calendar and pick each one in the app, or use phone-only calendars.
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

215 pure-JVM unit tests cover the logic that must never break, including in-memory fakes for the calendar sync, external source and backup restore logic and the per-room multi-slot sync:

- calendar grid row builder (free days, multi-night and clipped ranges, Whole Villa bookings and blocks, unit blocks, booking-over-block precedence, earliest start then lowest-id tie-breaks, cancelled/unknown-unit/out-of-window items, zero day count, precomputed date labels)
- overlap and conflict rules (half-open intervals, whole villa, external blocks, cancelled bookings, editing self-exclusion)
- nights, balances, advance clamping and monthly collected/pending/total sums
- Indian rupee formatting and phone normalisation for `tel:` and `wa.me`
- iCal parsing (folding, all-day, timed, TZID, missing DTEND, METHOD:CANCEL, escaped text) and validation of HTML/truncated/header-only bodies
- RRULE expansion (daily interval, weekly COUNT/UNTIL/BYDAY, monthly, yearly leap day, horizon bounds, instance cap, unsupported rules, RECURRENCE-ID)
- calendar description encoding/parsing, tolerant parsing, guest names containing ` · `, sync signatures
- per-room calendar slots: room bookings go only to their room calendar and the shared calendar, whole-villa bookings go to every connected calendar, pending detection writes only the missing copy, moving rooms deletes the old room event and pushes the new copies, reconnecting the same calendar keeps its links and adopts existing events by footer id without duplicates (and a different calendar replaces the parked link without touching the old calendar)
- parked links and disconnect: disconnect → delete → reconnect deletes the orphan event and never resurrects the booking, reconnect after the event was already removed cleans the tombstone row without re-importing, cancelling or moving a booking while its room slot is disconnected leaves the old calendar alone until reconnect, and parked links neither keep a booking dirty/pending nor block clearing dirty
- multi-calendar sync: external edits in one calendar propagate to the others without loops, room names are re-pushed to event titles in every target calendar, room-calendar-created events import into that room and copy to the shared calendar, single missing events cancel per calendar with copies removed everywhere, empty/mass-missing per-calendar guards, **Accept these deletions** overrides only the slot(s) that warned, invalid slots skipped while others sync, unreadable slots skipped entirely
- tombstone confirmation guards: pending tombstone rows survive a zero-event read and are confirmed on a later visible read, multiple absent rows are not confirmed from a partial read, and a small absent minority is confirmed; legacy v0.2 markers without an event id are migrated to unknown-event rows that suppress footer events in every calendar, are never auto-confirmed by absence, and expire after 30 days
- slot logic: target selection, pending detection with parked links, connect-dialog calendar exclusion, duplicate-calendar conflict detection/rejection, suggested calendar names, idempotent legacy-link migration plan and apply, migration deferred until a shared slot exists
- tombstoned deletions per calendar (footer and event-id matching, failed deletes, disconnect + reconnect before deletion confirmed, 30-day age pruning that never touches connected calendars, orphan marker cleanup), duplicate footer-id cleanup, concurrent-edit compare-and-set push, calendar identity refusal
- external feed safety (HTML/truncated bodies keep blocks, two-empty rule, warnings), targeted enable toggle that preserves fetch results, stale-vs-forced fetching, per-calendar source keys
- startup freshness gate: only clean syncs advance `lastSyncRunAt` (warnings, reconnect-needed, unreadable calendars, failed pushes and failed feeds do not)
- backup validation and round trip, backup restore cleanup per slot and tombstone reconciliation, post-restore adopt-and-push sync
- epoch-day ↔ UTC calendar millis mapping, timed-event day rounding, and CalendarContract.Instances row mapping

```bash
./gradlew testDebugUnitTest
```

---

## License

Homestay Diary is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License v3.0** as published by the Free Software Foundation. See [LICENSE](LICENSE) for the full text.

This program is distributed in the hope that it will be useful, but **without any warranty**; without even the implied warranty of merchantability or fitness for a particular purpose.
