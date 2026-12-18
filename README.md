# Sleep Timer

A small Android sleep timer for falling asleep to podcasts, audiobooks or music. Set a time, and when
it runs out the app pauses whatever is playing. Shake the phone to start the countdown again.

<p>
  <img src="docs/1-idle.png" width="220" alt="Setting a time with the keypad and presets">
  <img src="docs/2-running.png" width="220" alt="A running timer with its progress ring">
  <img src="docs/3-dark.png" width="220" alt="Dark theme">
</p>

## Features

- **Works with any player.** When time is up the app sends a media pause key to whichever app has the
  active media session (Spotify, Pocket Casts, YouTube…). It also takes audio focus, which pauses players
  that ignore media keys.
- **Shake to restart.** You can extend the timer without opening your eyes. The accelerometer filters
  out gravity, and the sensitivity is adjustable, with a live test buzz while you tune it.
- **Gentle ending.** A soft two-note chime is synthesised in code (there's no sound file), and then the
  media volume steps down over the last 30 seconds. The volume is restored afterwards. You can turn the
  fade off.
- **Pixel-clock entry.** Digits shift in from the right, and there are 15 m, 30 m, 45 m and 1 h presets.
- **Home-screen widget.** While idle it shows the last time used and a Start button. While running it
  shows a live countdown with Restart and Stop.
- **Activity log.** The ⋮ menu has a table of each night's starts, restarts and pauses.
- The countdown uses `elapsedRealtime`, so a clock change can't move it, and the notification counts
  down to the wall-clock time it will pause at.

## Build

Plain Java on the Android SDK, with no third-party libraries (JUnit is only used for tests).
`minSdk` is 29 (Android 10) and `targetSdk` is 36.

```bash
./gradlew assembleDebug        # app at build/outputs/apk/debug/
./gradlew testDebugUnitTest    # time entry, shake detection, chime and log tests
```

You'll need the Android SDK. Point to it with `local.properties` (`sdk.dir=...`) or `ANDROID_HOME`.

## How it works

| File | Role |
|---|---|
| `SleepTimerService` | Foreground service: countdown, volume fade, media pause, and the shake listener. It holds a wake lock while running. |
| `MainActivity` | Keypad entry, presets, progress ring, and settings (shake sensitivity, fade). |
| `ShakeDetector` | Counts quick flicks in gravity-free acceleration. Its thresholds are calibration knobs. |
| `Chime` | Generates the bell tones as PCM samples. |
| `SleepWidget` | Home-screen widget kept in sync by the service. |
| `ActivityLog` | Tab-separated event log, shown as one card per timer. |
