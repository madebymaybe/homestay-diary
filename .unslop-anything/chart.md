# Homestay Diary — design chart

Standing context for `unslop-anything` reviews. Read before the next visit; do not re-litigate what is recorded here.

## Project

- **What:** offline-first booking diary for small homestays and villas (1–12 rooms), Android-only, free and open source (GPL-3.0), distributed through GitHub Releases; Play Store listing planned.
- **Who:** homestay/villa owners, often older hosts; rented per room or whole villa; bookings arrive by call/WhatsApp or booking websites (go-mmt/MakeMyTrip/Goibibo, Airbnb, Booking.com).
- **Top tasks:** (1) see who arrives/stays/leaves today and mark paid; (2) check which room is free on a date and add a booking or hold without double-booking; (3) connect the app to Google Calendar and each room's go-mmt listing; (4) keep backups.
- **Stack:** Kotlin, Jetpack Compose, Material 3 (Compose BOM 2024.12.01), Room v3, WorkManager, AGP 8.7.3 / Gradle 8.9, minSdk 26, targetSdk 36. State-based navigation with a 4-item bottom bar (Today, Calendar, Bookings, Settings). Manual DI.

## Platforms

- Phones, portrait-first. Tablets/foldables are not a target (unchecked). Dark and light themes follow the system; 200% system font scale is a requirement.

## Brand decisions

- **Identity:** dark teal header (`#00695C`) with white text; calm teal primary; per-room accent colours from `RoomPalette` (the deep orange is `#BF360C` since 0.5.0 for AA contrast; legacy `#D84315` maps to it).
- **Voice:** plain, literal, calm English ("Arriving today", "Hold these dates", "Mark paid"). No exclamation marks, no emoji, no marketing tone, no em dashes in short interface copy. Rupee amounts with Indian grouping.
- **Type:** custom large type scale — body 18–19sp, labels 18–19sp semibold, buttons 19sp; primary buttons ≥56dp tall, card row actions ≥52dp.
- **Calendar grid legend colours are deliberately fixed across themes** (confirmed teal `#00796B`, hold amber `#F6C453`, blocked grey `#CFD8DC`) so a host learns one legend regardless of light/dark. Not a generated-status-dot tell.
- **Every grid cell carries text** ("Free", guest name, "Hold", "Whole Villa · go-mmt"), never colour alone.

## Accepted exceptions

- **No Material `TopAppBar`:** screens use the custom `ScreenHeader` (teal, title + one-line subtitle) so the title scales at 200% without clipping. Kept.
- **No dynamic colour:** brand teal and per-room colours are fixed for recognition by returning users. Kept.
- **Cards with 1dp outlineVariant borders on a near-white surface** across screens; `AppCard` is the shared container. Accepted for legibility of grouped settings sections; avoid nesting cards inside cards.
- **Middle-dot separators in booking meta** ("1 adult · 1 night · WhatsApp") are data meta on cards, not decorative headings. Accepted.
- **Today has no "New booking" action** — an open "ask first" item (adding an extended FAB to Today changes that screen's layout); not a defect until the owner decides.

## Open items / do not regress

- Wizard-style onboarding uses a `ModalBottomSheet` (not a dialog); long forms stay sheets or pushed screens.
- Do not re-add "Sending/Receiving" duplicate status lines or echo "Connected" facts.
- Emojis, "senior-friendly" wording and "Oops" errors are banned by owner decision.
- Accessibility floor: 18sp+, 56dp targets, switches as whole-row `toggleable(Role.Switch)`, labelled icon buttons, text backups for every status colour, 200% font scale without clipping.

## Config

- Visits: on.
- Scope convention: `app` = Today, Calendar grid, Bookings, Add/edit booking, Settings (calendar card, wizard sheet, add-link sheet, About).
