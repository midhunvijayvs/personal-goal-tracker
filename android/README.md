# Personal Assistant: Android app

The Android app is a thin shell around the live website
(https://midhunvijayvs.github.io/personal-goal-tracker/). It adds what a website can't do:

- the phone's own Google sign-in (Google blocks web sign-in inside apps)
- full-screen event alarms over the lock screen, with looping alarm sound and vibration
- checking Google Calendar every 15 minutes with the app closed, and after a reboot
- Print / Save as PDF for the Financials export

Package name: `com.soulcast.personalassistant`

## Updating

- **Website change** (pages, calendar screen, anything in `index.html`): commit and push.
  The app shows it the next time it's opened. No new APK needed.
- **Change in this `android/` folder**: commit and push. GitHub Actions builds a signed APK and
  publishes it under **Releases**. On the phone, open
  https://github.com/midhunvijayvs/personal-goal-tracker/releases/latest/download/PersonalAssistant.apk
  and install it. It installs over the old one and keeps your data.

You can also start a build by hand: GitHub > Actions > "Build Android app" > Run workflow.

## One-time setup (already done if the app installs)

1. **Signing key as GitHub secrets.** Repo > Settings > Secrets and variables > Actions >
   New repository secret. Add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
   Keep the `.jks` key file and its password somewhere safe (not in this repo). Without that
   exact key, a new APK won't install over the old app.
2. **Google Cloud Console** (the project that owns the web OAuth client):
   - APIs & Services > Library > enable **Google Calendar API**.
   - OAuth consent screen > Data access > add scope `.../auth/calendar.readonly`.
   - Credentials > Create credentials > OAuth client ID > **Android**, package
     `com.soulcast.personalassistant`, SHA-1 of the signing key.
   - OAuth consent screen > Audience > **Publish app** (to "In production"). It can stay
     unverified; Google just shows a warning once per account. In "Testing" Google signs you
     out every 7 days.
3. **On the phone:** every Google account whose calendar you connect must also be added in
   Android Settings > Accounts. Then open the app > Settings > Calendar > Phone alarm permissions,
   and make every line green.

## Files

| File | What it does |
|---|---|
| `MainActivity.kt` | WebView with the live site; Google sign-in for the page; file picker; printing |
| `Bridge.kt` | `window.AndroidBridge` used by `index.html` (sign-in, alarm settings, permission screen, test alarm) |
| `GoogleAuth.kt` | Tokens from the phone's Google accounts |
| `CalendarSync.kt` | Reads the next 8 days of events (owned calendars, normal events only) |
| `SyncWorker.kt` | Runs the sync every 15 minutes and on demand |
| `AlarmScheduler.kt` | Turns events into exact alarms (`setAlarmClock`); snoozes and test alarms |
| `AlarmReceiver.kt`, `AlarmService.kt` | Rings: looping alarm sound, vibration, notification with Snooze / Dismiss |
| `AlarmActivity.kt` | The full-screen alarm over the lock screen |
| `BootReceiver.kt` | Sets the alarms again after reboot, app update or clock change |
