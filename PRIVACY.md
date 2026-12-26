# Privacy statement — Homestay Diary

**Summary: Homestay Diary has no servers. Your data stays on your phone and in your own calendar and booking sources.**

## What the app stores

On your phone, in the app's private storage:

- your property name and room names/colours
- bookings (guest name, phone number, dates, guest counts, amounts, source, status, notes)
- booking source labels, links (URLs) and the blocked dates downloaded from them
- which calendar on your phone you connected (its account, type and display name), the time of the last sync, and which other calendars you chose to mirror
- calendar event ids needed to update or delete events the app created
- small "deletion tombstones" (a local booking id and, when known, a calendar event id) so a calendar event that could not be removed immediately is never re-imported as a new booking; tombstones older than 30 days that do not belong to the currently connected calendar are forgotten automatically

This data is not sent to the developer or to any third party. The app has no user accounts, no login, no analytics, no crash-reporting SDK, no advertising and no tracking.

## Android backup is turned off

Homestay Diary sets `android:allowBackup="false"` and provides backup / device-transfer rules that exclude all app data. Your rooms, bookings, guest phone numbers and booking source links are **not** copied to Google Drive backup or sent to another phone by Android's automatic device transfer.

To move or safeguard your data, use **Settings → Backup**:

- **Export backup (JSON)** writes an unencrypted file to a location you choose. It contains guest names, phone numbers, amounts, notes, booking source links (which may include private tokens) and the property name. Anyone who can open the file can read it, so keep it somewhere safe.
- **Import backup (JSON)** validates the file before replacing anything. The app does not upload backups anywhere.

## Network use

The app makes network requests **only** to:

1. download the iCal/ICS links that you add under **Settings → External booking sources** (and any redirect or host those links point to), and
2. let your phone's own calendar account sync the calendar you connected (this is done by Android and your calendar provider, not by the app calling Google).

Some older booking or OTA links use plain `http://`. Homestay Diary allows cleartext HTTP for those legacy links, which means that request is not encrypted in transit. Use an `https://` link whenever the source offers one.

## Calendar permission

The app asks for **Read calendar** and **Write calendar** only when you choose **Connect calendar** or want to mirror other calendars.

- **Read** is used to list calendars you can write to (with an event count so the app can warn you before importing a calendar that already has events), to re-check that the connected calendar is still the same account/calendar, to read its events so edits/deletions made in Google Calendar come back into the app, and to read events (including repeating events) from other calendars you explicitly tick for read-only mirroring.
- **Write** is used to create a phone-only "Homestay Diary" calendar if you ask for it and to create, update and delete the events that correspond to your bookings.

The app never reads or writes calendars you did not select, except that connecting a calendar lists their names/accounts so you can pick one. If the connected calendar can no longer be verified (for example IDs changed after a phone migration or restore), the app refuses to read, push or delete anything there and asks you to reconnect in Settings.

## External booking sources

When you add an external booking source, the app requests its URL. That website can see your phone's IP address and the request headers, just as a browser would. The source website's own privacy policy applies to it. Calendar links are hidden in Settings (only scheme and host are shown) until you tap **Show link**.

## Data deletion

- Deleting a booking removes it from the app and attempts to delete its event from the connected calendar. If the event cannot be removed right away (disconnected, no permission, provider error), a local tombstone makes sure the next sync deletes it and never imports it as a new booking.
- Disconnecting a calendar stops syncing and queues active bookings for the next calendar; events already written to the calendar stay there.
- Deleting a booking source removes its URL and all blocked dates downloaded from it.
- Replacing all data with an import removes bookings that are absent from the backup; their old calendar events are deleted on the next sync.
- Uninstalling the app removes the app's database and settings from the phone (events already copied to your calendar remain in your calendar).

## Children's privacy

The app is a business tool for homestay owners and is not directed at children. Guest details (including phone numbers) are entered by the owner for their own booking records.

## Changes

If this statement changes, the updated version will be published in this repository with the app's source code.

## Contact

Please open an issue in this repository.
