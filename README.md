# Homestay Diary

**A simple, offline-first booking manager for small homestays and villas (4–12 rooms), built to be simple and easy to use.**

Homestay Diary keeps your room bookings, arrivals, payments and availability on your own phone — no account, no sign-up and no server. It is designed for people who are comfortable with a diary and a phone call, not with dashboards: large text, high-contrast colours, big buttons and plain language ("Arriving today", "Mark paid", "Hold these dates"). It replaces the paper register and the wall calendar, and it warns you before you double-book a room.

> Status: **0.5.0**. Latest release: [v0.5.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.5.0), signed with the maintainer's release key. Earlier releases: [v0.4.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.4.0), [v0.3.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.3.0), [v0.2.0](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.2.0) (release-signed) and [v0.1.0 (pre-release)](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.1.0) (debug-signed). Licensed under GPL-3.0. See [Release signing](#release-signing) for what that means when upgrading.

---

## Features

- **Today** – at a glance: who is arriving today, who is staying now, who is leaving today, and arrivals for the next 7 days. Per guest: **Call**, **WhatsApp**, **Edit** and **Mark paid** (with a confirmation showing the amount received). The screen rolls over at midnight and when you return to the app.
- **Availability grid (tape chart)** – 120 days of dates down the side, one column per room. Coloured cells show Confirmed bookings (teal), holds (amber) and blocked dates from other sources (grey). Whole-villa bookings appear as a band across every room. Tap a free night to create a booking or a one-tap hold; tap a booking to edit it. At large system font sizes the grid allows 150% text growth and scales its row heights and column widths with it, keeping two lines per guest name.
- **Add / edit booking** – whole-villa switch, room chips, check-in/check-out date pickers with a live night count, guest name and phone, adult/child steppers, total and advance in rupees with automatic balance and a "Fully paid" shortcut, booking source, status (Confirmed / Hold / Cancelled), notes. The draft survives rotation and process death; if a booking disappears before the form opens, the app says so instead of showing a blank form.
- **Clash protection** – a booking that overlaps another active booking or an external block in the same room (or anywhere in the villa) triggers a plain-language dialog. You can go back or explicitly choose **Book anyway (override)**. Editing a booking never clashes with itself.
- **Bookings list** – search by guest name or phone (searching looks across all months), filter (All, Confirmed, Hold, Balance due, Cancelled), month-by-month summary of collected, pending and total amounts.
- **Your bookings ↔ your calendars (two-way sync)** – mirrors bookings into calendars on your phone using Android's own calendar storage (`CalendarContract`). **Each room can have its own calendar**, and an optional **shared calendar** holds every booking. Your phone or Google account carries them to Google Calendar or any CalDAV calendar. A room booking is copied to that room's calendar and to the shared calendar; a whole-villa booking is copied to every connected calendar; other rooms' calendars are left alone. You can pick an existing calendar or create a phone-only "Homestay Diary — <room>" calendar (Google accounts need calendars created in Google Calendar first; the app explains this and warns before importing a calendar that already has events). Edits made in any connected calendar come back into the app and are copied to the other connected calendars for that booking. Deletions made in a calendar are applied with a per-calendar safety guard: one missing event out of several is marked Cancelled, but zero events or a large share missing in that calendar cancels nothing until you confirm **Accept these deletions** in Settings. Each stored connection is re-checked by account, type, name, owner and write access on every sync, and the app refuses to touch a calendar that no longer matches.
- **Share only dates (privacy mode)** – each connected calendar slot has a **Share only dates (hide guest details)** switch for calendars that are public (as go-mmt's help asks). Events in that calendar show only **Booked · Room 1** (or **Booked · Whole Villa**) with the dates and a minimal machine footer (`hd:v1;id=…;in=…;out=…;status=…`) — no guest name, phone, notes, amounts, pax or source. Other calendars keep full details. Turning it on or off rewrites only that calendar's events; date changes made in the public calendar still flow back; holds stay tentative and show `Booked`. The choice is **remembered per calendar**: disconnecting and reconnecting the same calendar restores **Share only dates** (and the connect dialog tells you *"Share only dates was on for this calendar before, so it stays on."*).
- **Two-way sync with go-mmt** – Google Calendar can sit in the middle: create one Google calendar per room, connect each one in Settings, and paste that room's **Secret address in iCal format** (ends in `/basic.ics`) into go-mmt's **3. Import Calendar → Paste Calendar Link** step. go-mmt then sees your direct bookings and you see go-mmt's blocks. See [Two-way sync with go-mmt](#two-way-sync-with-go-mmt-google-calendar-in-the-middle).
- **"Set up go-mmt" bottom-sheet wizard, per-room status and test hold** – every room row shows one compact status line (*go-mmt sync: sending and receiving / sending only / receiving only / not set up yet*) with guidance only when something is missing. **Set up go-mmt** opens a scrollable bottom sheet that mirrors go-mmt's real 3-step flow: (1) connect the room's Google calendar in the app (copy its Secret `/basic.ics` address), (2) go-mmt's **2. Export Calendar** via either an enabled booking-website link or a mirrored Google calendar mapped to that room, and (3) go-mmt's **3. Import Calendar → Paste Calendar Link** using the room's Secret address. Manual checkmarks are remembered per room; an optional **test hold** can be sent on the first free night in the next two weeks.
- **App updater** – **Settings → About → Check for updates** asks GitHub's public releases API for the latest release and, if a newer version exists, shows its version and notes with **Download & install** (validates the APK's package name and signing certificate, then opens Android's installer) and **Open release page**. An opt-in weekly background check (off by default) shows a notice on the About card when a new release is available. See [Updating the app](#updating-the-app).
- **Booking website links (iCal)** – paste calendar links from booking websites; the app downloads them itself every 6 hours, with Google Calendar not involved. Blocked dates appear in the grid, cannot be double-booked, and are read-only. go-mmt gives one link per room, so each link is added as its own source and mapped to that room; a single property-wide link is mapped to Whole Villa. The **Add a booking website link** sheet suggests a link from the clipboard (and has a **Paste from clipboard** button): it recognises booking-site iCal links (a path with `.ics`/`.ical`, or a known booking-site export path such as Booking.com's `/ical.html`; labels for Airbnb, Booking.com, Agoda, Vrbo, MakeMyTrip/Goibibo/go-mmt) with a suggested source name, warns before pasting a **Google Calendar** iCal address (that belongs in go-mmt's Import Calendar step, not here — it can still be pasted deliberately), and rejects non-links. Pasting the full exported link directly always works and is recommended. HTML login pages, truncated files and other non-calendar responses never wipe existing blocks. A valid but empty answer keeps the previous blocks on the first try and only clears them if a second consecutive fetch is also empty. Simple repeating events (daily / weekly / monthly / yearly) are expanded for the next 9 months.
- **Mirror another calendar (read-only)** – for sites that give no link to paste, or for go-mmt's "paste into Google Calendar" route: tick another calendar (for example a Google Calendar where you subscribed to go-mmt's export link or a booking site's link) to mirror its events, including repeating events, as read-only blocks. Each ticked calendar has a **Blocks:** single-select choice of **Whole Villa** (default) or one room, so a go-mmt calendar can block only its own room; changing the mapping re-mirrors that calendar. Mirrored blocks are keyed per calendar, so two calendars with the same display name do not overwrite each other. Updates arrive at Google's slower pace (often hours).
- **Backup and restore** – export an unencrypted JSON backup (rooms, bookings, source links, property name) to a file you choose and import it later. Import validates the whole file (dates, amounts, guest counts, text lengths, room colours) before replacing anything, runs in the background with a blocking progress state, and cleans up calendar events of bookings that are not in the backup.
- **Simple and easy to use** – body text 18–19sp, buttons 19sp semibold and at least 52–56dp tall, high-contrast light theme with a calm teal primary, dark theme following the system. No swipe gestures, no long-press-only actions and no icon-only controls without a spoken description. Calendar permission is explained in plain language; if Android stops asking, the app offers a direct button to its app settings.
- **Works without internet** – booking data lives on the phone and all core features work offline. Network is used only to fetch the iCal links you add yourself, and — only when you tap **Check for updates** or enable the opt-in weekly check — GitHub's public releases API (plus the update APK download if you choose **Download & install**).

---

## Screenshots

<p>
  <img src="docs/screenshots/today.png" width="160" alt="Today screen: an arrival with Room, Balance, Call, WhatsApp, Edit and Mark paid buttons"> <img src="docs/screenshots/calendar-grid.png" width="160" alt="Availability calendar: free cells, a confirmed booking and Whole Villa blocked dates"> <img src="docs/screenshots/add-booking.png" width="160" alt="New booking form with room chips, dates and guest fields"> <img src="docs/screenshots/bookings.png" width="160" alt="Bookings list with search, status filters and a monthly totals summary"> <img src="docs/screenshots/settings-calendar-sync.png" width="160" alt="Settings showing a connected calendar with Sync now and Disconnect calendar">
</p>

*Screenshots from a real phone (Pixel 6a, Android 17, dark theme) with demo data: Today, Calendar (a confirmed booking plus Whole Villa blocks from an iCal source), New booking, Bookings with the December summary, and Settings with the calendar connected.*

> **Note:** The screenshots above show the **v0.4.0 UI** (the Settings image is still the older v0.2.0 single-calendar card). Later versions add the mirror **Blocks:** mapping, the go-mmt bottom-sheet wizard, the app updater card and other Settings changes, so those screens may differ. The main booking screens are unchanged.

---

## Install the APK from GitHub Releases

1. Open the [v0.5.0 release page](https://github.com/madebymaybe/homestay-diary/releases/tag/v0.5.0) (or the [Releases page](https://github.com/madebymaybe/homestay-diary/releases) for newer releases).
2. Download `homestay-diary-0.5.0-release.apk` on your Android phone.
3. Open the downloaded file. If Android asks, allow "Install unknown apps" for your browser or file manager.
4. Open **Homestay Diary** from the app drawer.

Every push and pull request also builds a debug APK in GitHub Actions; you can download it from the workflow run's **Artifacts** section.

Requirements: Android 8.0 (API 26) or newer.

> A Google Play Store release is planned for later; it is not in scope for v0.5.0. Sideloading the signed GitHub release APK (or using the in-app updater) remains the way to install and update.

### Release signing and upgrades

- **v0.1.0** was a preview release signed with the **debug key**, for sideloading and personal use only.
- **From v0.2.0 on, GitHub releases are signed with the maintainer's release key.** The keystore is kept outside this repository (never committed); releases are built by the maintainer with `keystore.properties` or the `HOMESTAY_*` environment variables described under [Release signing](#release-signing).
- **Upgrading from v0.1.0:** the release key is different from the debug key, so Android will not install v0.2.0 over v0.1.0. First use **Settings → Backup → Export backup (JSON)** in v0.1.0, uninstall v0.1.0, install `homestay-diary-0.2.0-release.apk`, then use **Import backup (JSON)**. Bookings and sources come back from the backup; the calendar connection needs to be set again in Settings, and existing calendar events are adopted rather than duplicated.
- **Upgrading from v0.2.0 onward:** every release is signed with the same release key, so newer APKs (including v0.5.0) install over older ones and keep your data. v0.3.0 migrates an existing single connected calendar into the new shared-calendar slot automatically; room calendars can then be connected one by one. v0.4.0 keeps the database schema at v3 (no migration needed); per-slot privacy and wizard checkmarks live in app preferences. v0.5.0 also keeps database schema v3; mirror mappings, update settings and the update cache are preferences/files only, and the in-app updater verifies the release signing certificate before installing.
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

GitHub releases are produced by `.github/workflows/release.yml`, triggered by pushing a `v*` tag (for example `v0.5.0`):

1. The workflow runs the unit tests and lint, builds a signed `assembleRelease`, verifies the APK signature with `apksigner`, and publishes `homestay-diary-<version>-release.apk` on the release with generated notes.
2. Signing comes from repository secrets `HOMESTAY_KEYSTORE_BASE64` (base64 of the `.jks` file), `HOMESTAY_KEYSTORE_PASSWORD`, `HOMESTAY_KEY_ALIAS` and `HOMESTAY_KEY_PASSWORD`. They map to the same `HOMESTAY_KEYSTORE_FILE`/`HOMESTAY_KEYSTORE_PASSWORD`/`HOMESTAY_KEY_ALIAS`/`HOMESTAY_KEY_PASSWORD` environment variables used locally. Without all four the release build stays unsigned.
3. After the workflow finishes, the maintainer can refine the release notes with `gh release edit <tag> --notes-file <file>`.
4. For a local signed release use `keystore.properties` or the same `HOMESTAY_*` environment variables (see [Release signing](#release-signing)).
5. **Never commit** the keystore or `keystore.properties`. Keep the release keystore and its passwords in a secure **offline backup**: it is the only key that lets future releases upgrade v0.2.0+ installs in place.

### Database and migrations

Room schema JSON is exported to `app/schemas/` on every build (`AppDatabase`), so migrations can be reviewed like code. Database **version 2** adds the `deleted_bookings` tombstone table, `ical_feeds.emptyStreak`, and `external_blocks.sourceKey`. Database **version 3** adds the per-calendar tables `booking_events` (one row per booking per connected calendar slot, primary key `bookingId` + `slotKey`; rows of disconnected slots are kept as parked links) and `deleted_booking_events` (one deletion tombstone per booking per calendar, primary key `bookingId` + `calendarId`); `MIGRATION_1_2` and `MIGRATION_2_3` upgrade existing installs in place. **v0.4.0 keeps the database at version 3** (no new migration): the privacy mode is a `shareOnlyDates` flag on each calendar slot in SharedPreferences (`calendar_slots_v3`, default false for existing JSON), with `syncedShareOnlyDates` remembering the mode its links were last synced with (a mismatch, even after restart, marks that slot's links stale so the next push rewrites that calendar exactly once); toggling the switch also nulls `booking_events.syncedSignature` for that slot. The last privacy choice is remembered **per calendar id** in `calendar_privacy_v4` (kept after Disconnect) and re-applied when the same calendar is connected again. Per-room "Set up go-mmt" checkmarks live in the `go_mmt_wizard_v4` preference set. **v0.5.0 keeps the database at version 3 as well** (startup runs an idempotent `UPDATE units` that replaces the legacy v0.4.0 deep orange `0xFFD84315` with the accessible `0xFFBF360C`, and backups containing the old colour are normalized on import): mirrored-calendar room mappings live in `device_calendar_mappings_v5`, and update settings (`update_auto_check`, available version/URLs, last checked time) are SharedPreferences. The downloaded APK is cached under the app's cache directory and shared with the installer through a non-exported FileProvider (`${applicationId}.updates`); `REQUEST_INSTALL_PACKAGES` is declared only for opening that installer. Connected calendar slots live in SharedPreferences (`calendar_slots_v3`); on first launch after upgrading, the old single `calendar_id` preference becomes the shared-calendar slot, and any legacy `bookings.calendarEventId` / `deleted_bookings.calendarId` links are copied into the new per-slot tables once, idempotently, and never rewritten. The migration waits until a shared calendar is connected; v0.2 tombstones that had no event id (deleted while disconnected) are preserved immediately as an "unknown event" row (`calendarId = -1`, `eventId = -1`) so their booking ids stay suppressed until an event with that footer id is actually deleted or the row expires after 30 days.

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

**Clipboard helper:** when the sheet opens **with an empty name and link field**, it reads the clipboard once (safely; only while the app has focus) and silently ignores errors or Android 12+ clipboard restrictions. If the clipboard holds a link, a small **Pasted from clipboard** card appears above the fields:

- **Booking website iCal link** (path contains `.ics` or `.ical`, **or** a known booking-site host such as booking.com/airbnb/agoda/vrbo/makemytrip/goibibo/go-mmt with an `/ical` path like Booking.com's `/hotel/hoteladmin/ical.html`): *"Looks like a booking website's calendar link (<host>)."* with **Use this link**, which fills the URL and, if the name is empty, suggests a source name (Airbnb, Booking.com, Agoda, Vrbo, go-mmt or "Booking link"). The sheet does not need to be used for recognition — pasting the full exported link directly is the most reliable path.
- **Google Calendar iCal address** (`calendar.google.com/calendar/ical/…`, secret or public, `https://` or `webcal://`): a warning explains that it belongs in go-mmt's Import Calendar step, not here, because the app downloads booking-website links and pasting it here would show your own events as blocked guest bookings. **Paste anyway** fills it for advanced users; **Dismiss** ignores it.
- **Other link:** **Paste link** fills the URL.
- Blank text, plain words or non-web links are ignored.

A **Paste from clipboard** button under the URL field always re-reads the clipboard and stays available after the card is dismissed (and when the sheet opened with a prefilled wizard name). The `webcal://` form is converted to `https://` when saving.

**go-mmt gives one link per room.** Add each room's link as a separate source and map it to that room. If you have a single link that covers the whole property, add it once and map it to **Whole Villa**.

- **Airbnb** – in your hosting account, open a listing's calendar → Availability settings → **Sync calendars** → **Export calendar** and copy the iCal link.
- **Booking.com** – in the extranet, open **Calendar** → **Sync calendars** (or "Connect to other calendars") → export the iCal link.
- **MakeMyTrip / Goibibo / go-mmt** – there is no universally available self-serve iCal link. Many properties only get one from their account manager or extranet, and some do not offer one at all.
  - If your host or account manager has given you one or more calendar links, paste each one under **Booking website links (iCal)** and choose its room (or **Whole Villa** for a single property-wide link). For go-mmt, add the per-room links separately and map each to its room.
  - If the link is a subscription and you cannot paste it here, **subscribe to it in Google Calendar** (or another calendar app on the phone), then come back here → **Mirror another calendar (read-only)** → tick that calendar and choose which room it blocks under **Blocks:** (Whole Villa by default). Its events, including repeating events, are mirrored as grey read-only blocks so you cannot double-book. Updates arrive at Google's slower pace (often hours).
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

go-mmt's room screen has two calendar steps: **2. Export Calendar** (go-mmt's link for you to paste into Google Calendar) and **3. Import Calendar** (go-mmt wants your room calendar's address in the field "Paste Calendar Link (.ics/.ical)"). The app mirrors that real flow.

**Use "Set up go-mmt" on each room.** In **Settings → Your bookings ↔ your calendars**, every room row shows one compact summary: *"go-mmt sync: sending and receiving."*, *"go-mmt sync: sending only. Receiving is not set up yet."*, *"go-mmt sync: receiving only. Sending is not set up yet."* or *"go-mmt sync: not set up yet."*. Guidance appears only when something is missing. Sending means that room's own calendar slot is connected. Receiving counts **both inbound routes**: enabled booking-website links (iCal feeds) mapped to that room or Whole Villa, and ticked mirrored device calendars mapped to that room or Whole Villa.

Tap **Set up go-mmt** on a room to open a scrollable bottom sheet:

1. **Connect this room's Google calendar in the app:** on a computer or laptop open Google Calendar on the web, create the room's calendar (for example `HD - Room 1`), then Settings and sharing → Secret address in iCal format → copy it. The sheet has **Open Google Calendar** and a persisted checkbox **I created the calendar and copied its Secret address**. The Secret address ends in `/basic.ics` (passing go-mmt's `.ics`/`.ical` check); **you do not need to make the calendar public.** If you do make it public, turn on **Share only dates** for that room first (or use "See only free/busy"). Connect the calendar here; the sheet shows **✓ Connected: <calendar name>** or offers **Connect calendar for <room>**. The app cannot copy the Secret address itself (Android does not expose it).
2. **go-mmt → 2. Export Calendar: bring go-mmt's calendar into the app:** recommended is **Add go-mmt link for <room>**, which opens the Add booking website link sheet prefilled (`go-mmt - <room>`, room preselected). Or follow go-mmt's "paste into Google Calendar → From URL" steps, then tick that calendar under **Mirror another calendar** and set its **Blocks:** to this room. Live status shows the actual sources (for example *"✓ Receiving now: go-mmt, go-mmt calendar (mirrored calendar)"*, with Whole-Villa mappings marked). If both routes are active the sheet says so and suggests unticking one if you want to keep it simple.
3. **go-mmt → 3. Import Calendar: paste this room's calendar address:** in go-mmt open the room → **3. Import Calendar → Paste Calendar Link** → paste the room calendar's Secret iCal address (ends in `/basic.ics`) → **Save**. **I pasted it in go-mmt** is enabled only after the room calendar is connected (the sheet explains why if not).
4. **Optional test (shown when the room calendar is connected):** **Send a test hold for <room>** first checks the room calendar still validates, then creates a normal Hold (`TENTATIVE`) booking named **Test hold** (stable notes marker *"Test hold created by Homestay Diary"*) on the first free night in `[tomorrow, tomorrow + 13]` — skipping bookings, holds, external blocks and whole-villa entries — and pushes it to the room's calendar (and shared calendar if connected). The dialog says: *"Test hold created for \<room> on \<date>. Check go-mmt in a few hours. Those dates for this room should show blocked. Tap 'Remove test hold' when you're done."* **Remove test hold** finds the hold by its notes marker even if its guest name or note was edited and deletes it through the normal tombstone-cleaning delete. Past holds (checkout today or earlier) are ignored. Messages: not connected → *"Connect this room's calendar first."*; needs reconnect → *"This room's calendar needs reconnecting in Settings before a test hold can be sent."*; push failure → *"The test hold was saved in the app but could not be sent to this room's calendar…"*; no free night → *"No free night in the next two weeks to place a test hold."*

**Public calendars and privacy mode.** go-mmt's own instructions tell hosts to make the Google calendar public and paste its **Public address in iCal format** (the field validates `.ics`/`.ical`; the **Secret address** ends in `/basic.ics` and works too, without making anything public). If you do make a calendar public, first turn on **Share only dates (hide guest details)** for that room's slot in Settings: events in that calendar then show only `Booked · Room 1` (or `Booked · Whole Villa`) and the dates with a minimal footer — no guest name, phone, notes or amounts. Alternatively set the Google calendar's public access to **See only free/busy (hide details)**. `Booked` is a placeholder: the app keeps each booking's real guest name in its own database, and still reads date/status edits made in that calendar. Holds in a privacy calendar remain tentative and titled `Booked · Room 1`. The privacy choice is remembered per calendar id, so disconnecting and reconnecting a public calendar keeps its events private.

**Timing:** allow a few hours for go-mmt to re-fetch the calendar. For same-day direct bookings, still message go-mmt manually. **Holds block go-mmt too**: a direct booking for one room blocks that room's dates in go-mmt, and a whole-villa booking blocks every room.

The overview is also in the app under **Settings → Your bookings ↔ your calendars → How go-mmt sync works (overview)**.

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
- **Share only dates (privacy mode):** for a slot with the switch on, that calendar's events instead use the title `Booked · Room 1` (or `Booked · Whole Villa`) and a description containing only the footer marker and minimal footer:
  ```
  --- homestay diary ---
  hd:v1;id=12;in=2026-12-26;out=2026-12-28;status=CONFIRMED
  ```
  No guest name, phone, notes, amounts, pax or source lines are written to that calendar; other connected calendars for the same booking keep full details. Availability is unchanged (busy, or tentative for holds). The link still stores the booking's canonical signature so pending detection is the same in both modes; toggling the switch marks only that slot's links stale and rewrites that calendar once. The slot persists `syncedShareOnlyDates` (the mode its links were last synced with), so a privacy change made out-of-band or after a restart is detected on the next sync and rewrites that calendar once. When an event is pulled, a title whose guest part is `Booked` **and** whose event has no full-detail fields (minimal footer, no human Phone/Notes lines) is treated as the privacy placeholder **on any slot** — even on a non-privacy slot, for example a stale copy left after a failed privacy-off push or a copied event — so the booking keeps its real guest name. A real guest literally named "Booked" with full details is not a placeholder. Missing human/footer fields fall back to the existing booking values; dates and status still come from the event (so moving dates in Google Calendar works and is copied out to the other calendars). Typing a real name in privacy mode is accepted as a guest-name edit (and the next push hides it again while privacy mode is on). Events created without the footer still import as new bookings as usual.
- If you edit an event in any connected calendar (title, dates, availability busy/tentative, or the readable fields/footer), the app updates the matching booking on the next sync and copies the change to the other connected calendars for that booking. If the `Phone:` or `Notes:` lines are missing from an edited event, the app keeps the existing phone and notes instead of blanking them. Cancelling a booking in the app deletes its events from every connected calendar.
- **Deleting events in the calendar:** deletions are judged per calendar. If you delete an event in a room's calendar while the app has other linked bookings in that same calendar, the app protects you from mass cancellation: one missing event out of several is marked Cancelled (and its copies in the other calendars are deleted), but zero events in that calendar or a large share missing (more than 25% of its linked bookings, and more than one) shows a warning and cancels nothing for that calendar. Emptying one room's calendar has no effect on other calendars. If you really deleted those events, open **Settings → Your bookings ↔ your calendars** after the warning and press **Accept these deletions (cancel N)**; a confirmation dialog explains that the missing bookings will be marked Cancelled, and only then does the app cancel them.
- Events created directly in a connected calendar (without the footer) are imported as new bookings and copied to the booking's other connected calendars in the same sync. In a **room calendar**, a new event always belongs to that room, whatever its title says. In the **shared calendar**, if the title ends with ` · <room name>` it goes to that room; ` · Whole Villa` or an unknown suffix goes to Whole Villa (with a note for an unknown room name). Their source is set to "Other". A matching footer id is adopted and updated in place, so reconnecting a calendar or restoring a backup never duplicates events. Duplicate events carrying the same footer id within one calendar are cleaned up: the linked event (or the first) is kept and extras are deleted. A footer id in a calendar where that booking does not belong is left untouched.
- **Choosing a calendar:** every event already in a calendar is imported the first time you sync it, so the connect dialog shows how many events each writable calendar contains and asks for explicit confirmation before using a calendar that is not empty. Each calendar can be connected to only one slot: calendars already used by another room or the shared slot are not offered, and connecting a calendar that is already in use by another slot is rejected with a plain-language message instead of silently moving it. **Never pick the same calendar that holds a booking website's subscription** — its events would be imported as your bookings. Booking website links, including go-mmt's one-link-per-room feeds, belong under **Booking website links (iCal)**, not here: add each go-mmt room link separately and choose its room, and map a single property-wide link to Whole Villa. Third-party apps generally cannot create calendars inside Google accounts, so the app only offers **Create "Homestay Diary — <room>" calendar** (or **Create "Homestay Diary" calendar** for the shared slot) for phone-only (local) accounts; for Google accounts it asks you to create a separate "Homestay Diary — <room>" calendar in Google Calendar first and then pick it here. If no writable calendar exists at all, a phone-only calendar can still be created with **Create a phone-only calendar** as a fallback.
- **Deletion safety:** deleting a booking writes the row delete, its links and one tombstone row per affected calendar (`deleted_booking_events`) plus a marker in `deleted_bookings` in one database transaction, then removes the calendar events. If an event cannot be removed right away (calendar disconnected, permission off, provider error), its tombstone survives. Later syncs delete any event whose event id or footer booking id matches a pending tombstone and never import it as a new booking. **Disconnect → delete → reconnect cannot resurrect a booking:** disconnecting a slot leaves its links parked (they are not deleted), so deleting a booking while that calendar is disconnected still writes a tombstone row for it. If you reconnect that same calendar within 30 days, its orphan event is deleted; if you never reconnect, the row simply expires after 30 days. Reconnecting or removing a slot — even the same calendar — never resurrects a deleted booking. A pending tombstone row is only treated as confirmed deleted when the calendar read is trustworthy: a zero-event read while the calendar still has pending tombstone rows changes nothing, and a partial read does not confirm more than a small minority (25%, and more than one) of those rows. To stop tombstones piling up forever, each sync forgets per-calendar tombstones older than 30 days that do **not** belong to a currently connected calendar; tombstones for connected calendars are never aged out while their event is still unconfirmed. A marker is removed once no calendar tombstone remains for that booking.
- **Out-of-sync protection:** if a successful calendar read of a slot suddenly shows zero events while active bookings are linked in that slot, or more than 25% of that slot's linked events (and more than one) are missing, the app cancels nothing for that slot, shows "Calendar looks out of sync — no bookings were cancelled. Sync again to check, or accept these deletions only if you really deleted them in your calendar.", and does not record a successful sync time. When this warning was the last sync result, Settings shows the same message with an **Accept these deletions (cancel N)** button and a confirmation dialog; accepting re-runs the sync with the guard bypassed **only for the calendar slot(s) that produced that warning** — another calendar that happens to look empty meanwhile stays protected. A read error (null cursor) skips that whole slot as a no-op — no cancellations, no cleanup, no imports — while other calendars keep syncing.
- **Connection identity:** each slot's calendar account, account type, display name, owner and write access are saved when you connect and re-checked on every push and sync. If a calendar row no longer matches (for example after a phone migration or restore), that slot is skipped — the app refuses to read, push, import or cancel anything from it — while other slots continue. Settings shows a per-slot "needs reconnecting" message with **Change calendar** and **Disconnect** buttons for that slot.
- **Concurrent edits:** every booking mutation runs under the same lock as calendar sync, and sync-state writes are compare-and-set on the booking's update time. If a booking changes while a calendar write is in flight, the newer revision is pushed again to every target calendar — an edit is never silently marked as synced.
- **Renaming a room** refreshes the event title (`Guest · New Room Name`) in that room's calendar and in the shared calendar on the next sync, even though the booking's dates and amounts did not change.
- **Disconnecting and reconnecting a calendar:** **Disconnect** only removes the slot from Settings. Events already in that calendar are left there, and the slot's links are kept as parked links. Reconnecting the same calendar (**Connect calendar** / **Change calendar**) adopts those events instead of duplicating them. If the calendar previously used **Share only dates**, that privacy mode is remembered per calendar id and restored automatically on reconnect (the connect dialog notes *"Share only dates was on for this calendar before, so it stays on."*). If you pick a *different* calendar for the slot, the parked link is replaced by the new calendar's event and the old calendar is left untouched.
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

## Updating the app

The app can check GitHub Releases for a newer version and open Android's installer. Updates are downloaded only from the official `madebymaybe/homestay-diary` GitHub releases.

- **Manual check:** **Settings → About → Check for updates**. The app requests `https://api.github.com/repos/madebymaybe/homestay-diary/releases/latest` and shows either *"You're on the latest version (x.y.z)."* or *"Homestay Diary \<version\> is available"* with release notes and **Download & install** / **Open release page**. Errors show *"Couldn't check for updates. Check your internet connection and try again."*
- **Opt-in weekly check:** the **Check for updates automatically** switch is **off by default**. When on, WorkManager checks about once a week (only when online) and shows a notice on the About card if a newer release exists. Turn it off again any time to cancel the scheduled check.
- **Download & install:** the APK is downloaded over HTTPS only from an allowlisted GitHub release host (`github.com`, `objects.githubusercontent.com`, `release-assets.githubusercontent.com`) into the app's cache, with an 80 MB cap. Downloads go to a `.part` file and are renamed atomically on success, so a failed re-download never destroys a previously valid cached APK. Before opening the installer the app verifies the archive's package name (`io.github.madebymaybe.homestaydiary`) and that its signing certificate SHA-256 matches the installed app on **all supported versions (Android 8+ / API 26+)**; a mismatch deletes the file and shows *"The downloaded file is not a valid Homestay Diary update."* A validated download replaces other cached update APKs, and when a check finds you are up to date the updates cache is cleared; a downloaded update otherwise stays in the app's cache until installed, replaced or cleared. Android then asks you to allow **Install unknown apps** for Homestay Diary the first time (`REQUEST_INSTALL_PACKAGES` exists only for this installer hand-off); after granting it, tap **Download & install** again. The installer opens over a non-exported FileProvider (`${applicationId}.updates`). If the installer does not appear, open **Open release page** (only shown for `https://github.com/madebymaybe/homestay-diary/…` links) and install the `homestay-diary-<version>-release.apk` manually.
- A stored update that is no longer newer than the running app (for example after installing it) is discarded automatically and its banner is hidden.
- The release signing key is the same for every release from v0.2.0 on, so the updated APK installs over the existing app and keeps your data.

---

## Privacy

Homestay Diary has **no servers, no accounts, no login, no analytics and no ads**.

- All rooms, bookings and settings stay in the app's private database on your phone.
- **Android cloud backup and device-to-device transfer are disabled** (`allowBackup="false"` plus backup/data-extraction rules excluding everything), so guest details are not sent to Google Drive backup. Use the in-app backup export to move data deliberately; the exported JSON is unencrypted and contains guest details and source links.
- Calendar sync uses Android's calendar storage and your own calendar account; the app never calls Google APIs.
- Internet requests are: downloads of the iCal links you add yourself (or sync performed by your phone's calendar account), and — only when you tap **Check for updates** or enable the off-by-default weekly check — GitHub's public releases API (`api.github.com`) and, if you choose **Download & install**, the release APK from GitHub. The GitHub request sends no personal data or identifiers (just a standard HTTPS request with the app's version as User-Agent). Legacy `http://` links are allowed for older booking/OTA sources, but plain HTTP is not encrypted — prefer `https://` whenever the source offers it.
- Calendar permission is used only to read/write the calendar you connect and optionally read other calendars you tick for mirroring.
- `REQUEST_INSTALL_PACKAGES` is used only to open Android's installer for a verified update APK you explicitly download from the app; the app does not install anything silently or from other sources.

See [PRIVACY.md](PRIVACY.md) for the full statement.

---

## Limitations (0.5.0)

- **No cloud sync of the app's own database** — the calendars are the sync mirror. Two phones do not share bookings except through events in a shared calendar (for example the shared calendar shared with family in Google Calendar, or a room calendar shared with a co-host).
- **Share only dates privacy mode** hides guest names, phones, notes and amounts from that calendar's events, but each event still carries the booking id, dates and status in its footer so the app can match edits and deletions. The calendar must still be treated as carrying your availability dates (not as a secret calendar).
- **The app cannot read or copy a Google calendar's Secret iCal address** — Android does not expose it. Copy it in Google Calendar on the web (the wizard's step 1 explains where); the app's wizard then guides the connect and go-mmt paste steps.
- **Wizard checkmarks and privacy switches are device settings** — they are not included in the JSON backup. Go-mmt's Import Calendar list and Google's own refresh timing also cannot be controlled from the app; allow a few hours and use **Send a test hold** to check.
- **Clipboard suggestions** only work while the app is in the foreground (Android 10+ blocks background clipboard reads); if no suggestion appears, use **Paste from clipboard** or paste manually.
- **OTA feeds**: external sites may update their iCal links with a delay; go-mmt / Goibibo / MakeMyTrip feeds usually do not include guest names, phone numbers or amounts. Feeds that return HTML, error pages or incomplete files are rejected safely, and a first empty answer keeps the previous blocks.
- **Repeating events in iCal feeds** support `DAILY`, `WEEKLY` (with `BYDAY`), `MONTHLY` and `YEARLY` with `INTERVAL`, `COUNT` and `UNTIL`, bounded to the next 9 months and 2,000 events per source. Exceptions (`RECURRENCE-ID`) are skipped, and rules such as hourly repeats are not expanded (only the first date is blocked and a notice is shown).
- **Device calendar mirroring** uses `CalendarContract.Instances`, so repeating events and their exceptions are expanded for roughly the next 9 months. Each ticked mirrored calendar has a per-calendar **Blocks:** mapping (Whole Villa by default, or one room). Changes beyond 9 months are picked up as time moves forward.
- **In-app updates** only work for official GitHub releases with a `.apk` asset and verified signature; the first install may require allowing "Install unknown apps" in Android Settings. Google Play updates are planned for later.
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
- [ ] `BYSETPOS`/ordinal `BYDAY` and `RECURRENCE-ID` overrides for iCal feeds
- [ ] Google Drive / user-chosen folder automatic backup
- [ ] Google Play Store release (planned; sideloading the signed GitHub release APK or using the in-app updater is the method in v0.5.0)

---

## Tests

268 pure-JVM unit tests cover the logic that must never break, including in-memory fakes for the calendar sync, external source and backup restore logic, the per-room multi-slot sync and the update checker:

- calendar grid row builder (free days, multi-night and clipped ranges, Whole Villa bookings and blocks, unit blocks, booking-over-block precedence, earliest start then lowest-id tie-breaks, cancelled/unknown-unit/out-of-window items, zero day count, precomputed date labels)
- overlap and conflict rules (half-open intervals, whole villa, external blocks, cancelled bookings, editing self-exclusion)
- nights, balances, advance clamping and monthly collected/pending/total sums
- Indian rupee formatting and phone normalisation for `tel:` and `wa.me`
- iCal parsing (folding, all-day, timed, TZID, missing DTEND, METHOD:CANCEL, escaped text) and validation of HTML/truncated/header-only bodies
- RRULE expansion (daily interval, weekly COUNT/UNTIL/BYDAY, monthly, yearly leap day, horizon bounds, instance cap, unsupported rules, RECURRENCE-ID)
- calendar description encoding/parsing, tolerant parsing, guest names containing ` · `, sync signatures, privacy title/footer variants and their round trip
- "Share only dates" privacy mode: minimal `Booked · Room` title and footer in the private slot while the shared slot keeps full details; holds stay tentative and `Booked`; repeat syncs do not churn; pulling the private event keeps the real guest name and missing fields; an external date change updates the booking and propagates full details to the shared copy and minimal content back; toggling privacy on/off rewrites only that slot; a minimal `Booked` event on a **non-privacy** slot (with match link, cleared link, or after a failed privacy-off push) never overwrites the real guest and retries full content; placeholder detection also rejects a real guest named "Booked" with full details; privacy preference is remembered per calendar across Disconnect → reconnect; a persisted `syncedShareOnlyDates` mismatch triggers exactly one rewrite and updates the marker; events without a footer still import and block dates
- room protection status: enabled feed counting and mirrored-calendar counting for the room and Whole Villa, disabled/other-room/other-mapping exclusions, both-routes detection, outbound needs the room's own connected slot, compact summary lines and guidance messages for all four combinations; go-mmt wizard step states mixing persisted manual flags with live slot/feed/mirror status, actual inbound feed/mirror labels (with Whole Villa marked), both-routes flag and Add-feed prefill for a room/Whole Villa; test-hold planner (tomorrow-first free night, bookings/holds/blocks/whole-villa conflicts, window bound, null when full, active-hold detection ignoring past/cancelled holds and matching the stable notes marker after a guest rename); clipboard link classifier (Google iCal incl. webcal, Booking.com `/ical.html` and other known booking-site export paths, `/.ics`/`.ical` labels for Airbnb/Booking.com/Agoda/Vrbo/MakeMyTrip/go-mmt, other URLs, non-links)
- mirrored device calendar per-calendar room mapping (room blocks carry the mapped room, default Whole Villa, re-mirroring after a mapping change; unticked-calendar mappings ignored; mappings to deleted/inactive rooms fall back to Whole Villa; mapping codec round trip/malformed entries); update checker version comparison (numeric dotted, v-prefix, suffix, 0.10.0 > 0.9.0), GitHub release JSON parsing (draft/prerelease skipped, `-release.apk` preference, fallback APK, no APK asset, missing fields, malformed JSON), URL allowlists for APK downloads and release pages, stored-update predicate, fetch-result/check decision mapping (failed checks leave lastCheckedAt untouched)
- legacy backup palette migration (v0.4.0 deep orange `0xFFD84315` imports as `0xFFBF360C`; unsupported colours still rejected)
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
