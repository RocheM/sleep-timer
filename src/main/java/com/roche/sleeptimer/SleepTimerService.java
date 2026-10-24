package com.roche.sleeptimer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.KeyEvent;

import java.util.Date;

/** Counts down, then pauses whatever is playing. A shake or a Restart tap starts the countdown over. */
public class SleepTimerService extends Service implements SensorEventListener {
    static final String PREFS = "settings";
    static final String PREF_SHAKE = "shake";
    static final String PREF_DIGITS = "digits";
    static final String PREF_FADE = "fade";
    static final long FADE_MS = 30_000; // ponytail: fixed fade length; make it a setting if 30 s ever feels wrong
    private static final long RESTORE_DELAY_MS = 1500; // let the player actually pause before the volume comes back
    static final String DEFAULT_DIGITS = "3000"; // 30 min
    static final String ACTION_START = "com.roche.sleeptimer.START";
    static final String ACTION_RESTART = "com.roche.sleeptimer.RESTART";
    static final String ACTION_STOP = "com.roche.sleeptimer.STOP";
    private static final String EXTRA_FROM = "from";
    private static final String EXTRA_DIGITS = "digits";
    private static final String CHANNEL = "timer";
    private static final int NOTIFICATION_ID = 1;
    private static final long BUZZ_MS = 80;

    /** elapsedRealtime at which media gets paused; 0 while no timer runs. The activity and widget read it. */
    static volatile long endAt;
    /** The full countdown length, for the activity's progress ring. */
    static volatile long totalMs;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::pauseMediaAndStop;
    private final Runnable fadeStep = this::fadeStep;
    private int volumeBeforeFade = -1; // -1 while not fading
    private ShakeDetector shakeDetector; // null while shake-to-restart is off
    private PowerManager.WakeLock wakeLock;
    private long durationMs;

    /** The time last started from the app, which the widget's Start reuses. */
    static long savedSeconds(Context context) {
        return MainActivity.toSeconds(context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(PREF_DIGITS, DEFAULT_DIGITS));
    }

    static void start(Context context) {
        totalMs = savedSeconds(context) * 1000;
        endAt = SystemClock.elapsedRealtime() + totalMs; // UI can render before the service runs
        context.startForegroundService(command(context, ACTION_START, "app"));
    }

    static void restart(Context context) {
        context.startService(command(context, ACTION_RESTART, "app"));
    }

    static void stop(Context context) {
        endAt = 0;
        context.startService(command(context, ACTION_STOP, "app"));
    }

    static PendingIntent pending(Context context, String action, String from) {
        return pending(context, action, from, null);
    }

    /** digits: a preset time for ACTION_START, or null to reuse the last time. */
    static PendingIntent pending(Context context, String action, String from, String digits) {
        Intent intent = command(context, action, from).putExtra(EXTRA_DIGITS, digits);
        int code = (from + digits).hashCode(); // PendingIntents ignore extras: one request code per source and preset
        return ACTION_START.equals(action)
                ? PendingIntent.getForegroundService(context, code, intent, PendingIntent.FLAG_IMMUTABLE)
                : PendingIntent.getService(context, code, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private static Intent command(Context context, String action, String from) {
        return new Intent(context, SleepTimerService.class).setAction(action).putExtra(EXTRA_FROM, from);
    }

    static void buzz(Context context) {
        context.getSystemService(Vibrator.class)
                .vibrate(VibrationEffect.createOneShot(BUZZ_MS, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Sleep timer", NotificationManager.IMPORTANCE_LOW));
        // ponytail: one wake lock for the whole countdown keeps the shake sensor and the Handler running with the
        // screen off. Costs some battery while a timer runs; an exact alarm could replace the Handler, not the sensor.
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SleepTimer:countdown");
        wakeLock.setReferenceCounted(false);
        int level = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_SHAKE, ShakeDetector.DEFAULT_LEVEL);
        if (level > 0) {
            shakeDetector = new ShakeDetector(ShakeDetector.THRESHOLDS[level]);
            SensorManager sensors = getSystemService(SensorManager.class);
            sensors.registerListener(this, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String from = intent.getStringExtra(EXTRA_FROM);
        switch (String.valueOf(intent.getAction())) {
            case ACTION_START:
                String digits = intent.getStringExtra(EXTRA_DIGITS); // a widget preset; null means the last time used
                if (digits != null) getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_DIGITS, digits).apply();
                durationMs = savedSeconds(this) * 1000;
                ActivityLog.add(this, ActivityLog.STARTED, DateUtils.formatElapsedTime(durationMs / 1000) + " · " + from);
                countdownFromTop();
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } else {
                    startForeground(NOTIFICATION_ID, notification());
                }
                SleepWidget.update(this);
                break;
            case ACTION_RESTART:
                if (durationMs == 0) stopSelf(); // the timer ran out just as Restart was tapped
                else restart(from);
                break;
            default:
                ActivityLog.add(this, ActivityLog.CANCELLED, from);
                stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void countdownFromTop() {
        restoreVolume(); // a restart mid-fade brings the sound straight back
        totalMs = durationMs;
        endAt = SystemClock.elapsedRealtime() + durationMs;
        handler.removeCallbacks(expire);
        handler.postDelayed(expire, durationMs);
        if (getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_FADE, true)) {
            handler.postDelayed(fadeStep, Math.max(0, durationMs - FADE_MS));
        }
        wakeLock.acquire(durationMs + 60_000);
    }

    /** Steps the media volume down so it reaches its lowest step as the timer runs out. */
    private void fadeStep() {
        AudioManager audio = getSystemService(AudioManager.class);
        if (volumeBeforeFade < 0) { // first step: a soft heads-up that there's 30 s left to shake
            volumeBeforeFade = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            Chime.play(false);
        }
        long fadeMs = Math.min(FADE_MS, durationMs);
        long left = Math.max(0, endAt - SystemClock.elapsedRealtime());
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, (int) Math.ceil(volumeBeforeFade * left / (double) fadeMs), 0);
        if (left > 0) handler.postDelayed(fadeStep, fadeMs / Math.max(2, volumeBeforeFade * 2)); // twice per step
    }

    private void restoreVolume() {
        handler.removeCallbacks(fadeStep);
        if (volumeBeforeFade < 0) return;
        getSystemService(AudioManager.class).setStreamVolume(AudioManager.STREAM_MUSIC, volumeBeforeFade, 0);
        volumeBeforeFade = -1;
    }

    private void restart(String from) {
        countdownFromTop();
        getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
        SleepWidget.update(this);
        buzz(this);
        ActivityLog.add(this, ActivityLog.RESTARTED, from);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (durationMs == 0) return; // samples can land between onCreate and onStartCommand
        if (shakeDetector.onSample(event.timestamp / 1_000_000, event.values[0], event.values[1], event.values[2])) {
            restart("shake");
            Chime.play(true); // after restart() has brought any faded volume back
        }
    }

    private void pauseMediaAndStop() {
        AudioManager audio = getSystemService(AudioManager.class);
        // The pause key goes to whichever app owns the active media session (Spotify, Pocket Casts, YouTube...).
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
        // Players that ignore media keys still pause when they lose audio focus for good,
        // and they don't resume when it's handed straight back.
        AudioFocusRequest focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .build();
        audio.requestAudioFocus(focus);
        audio.abandonAudioFocusRequest(focus);
        handler.removeCallbacks(fadeStep);
        int volume = volumeBeforeFade;
        volumeBeforeFade = -1; // so onDestroy leaves it; it comes back once the player has had time to pause
        if (volume >= 0) {
            handler.postDelayed(() -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0), RESTORE_DELAY_MS);
        }
        ActivityLog.add(this, ActivityLog.PAUSED, "timer ran out");
        stopSelf();
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        // Notifications count down to wall-clock time; endAt is elapsedRealtime so clock changes can't move it.
        long wallEnd = System.currentTimeMillis() + endAt - SystemClock.elapsedRealtime();
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_moon)
                .setContentTitle("Media pauses at " + DateFormat.getTimeFormat(this).format(new Date(wallEnd)))
                .setContentText(shakeDetector != null ? "Shake the phone to restart" : "Tap Restart to start over")
                .setWhen(wallEnd)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder((Icon) null, "Restart",
                        pending(this, ACTION_RESTART, "notification")).build())
                .addAction(new Notification.Action.Builder((Icon) null, "Cancel",
                        pending(this, ACTION_STOP, "notification")).build())
                .setOngoing(true)
                .build();
    }

    @Override
    public void onDestroy() {
        endAt = 0;
        handler.removeCallbacks(expire);
        restoreVolume(); // cancelled mid-fade
        getSystemService(SensorManager.class).unregisterListener(this);
        wakeLock.release();
        SleepWidget.update(this);
        super.onDestroy();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
