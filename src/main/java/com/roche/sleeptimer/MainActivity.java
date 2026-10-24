package com.roche.sleeptimer;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.ForegroundColorSpan;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Date;

public class MainActivity extends Activity {
    static final String DEL = "del";
    private static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "00", "0", DEL};
    static final int[] CHIP_MINUTES = {15, 30, 45, 60}; // presets in the app and on the widget

    private SharedPreferences prefs;
    private String digits; // typed so far, read right to left as ss, mm, hh
    private boolean fresh; // showing the remembered time: the next digit starts over
    private long shownEnd = -1; // endAt as last drawn; -1 before the first render
    private final TextView[] pairs = new TextView[3]; // hh, mm, ss
    private final Button[] chips = new Button[CHIP_MINUTES.length];
    private ViewGroup content;
    private View setup, running;
    private TextView endsAt, hint;
    private RingView ring;
    private Chronometer countdown;
    private Button start;

    /** Pixel clock entry: digits shift in from the right, six at most, leading zeros ignored. */
    static String type(String digits, String key) {
        if (key.equals(DEL)) return digits.isEmpty() ? "" : digits.substring(0, digits.length() - 1);
        String typed = (digits + key).replaceFirst("^0+", "");
        return typed.length() > 6 ? typed.substring(0, 6) : typed;
    }

    /** Minutes and seconds may be typed up to 99, like the Pixel clock: "9000" is 90 minutes. */
    static long toSeconds(String digits) {
        String d = pad(digits);
        return Long.parseLong(d.substring(0, 2)) * 3600 + Long.parseLong(d.substring(2, 4)) * 60
                + Long.parseLong(d.substring(4));
    }

    static String chipLabel(int minutes) {
        return minutes % 60 == 0 ? minutes / 60 + "h" : minutes + "m";
    }

    static String digitsFor(int minutes) {
        return String.valueOf(minutes / 60 * 10000 + minutes % 60 * 100);
    }

    private static String pad(String digits) {
        return "000000".substring(digits.length()) + digits;
    }

    /** Dark status and navigation bar icons on the light theme; the dark theme already has light ones. */
    static void matchSystemBars(Window window) {
        int night = window.getContext().getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (Build.VERSION.SDK_INT < 30 || night == Configuration.UI_MODE_NIGHT_YES) return;
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        window.getInsetsController().setSystemBarsAppearance(light, light);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(R.layout.activity_main);
        matchSystemBars(getWindow());
        prefs = getSharedPreferences(SleepTimerService.PREFS, MODE_PRIVATE);
        content = findViewById(R.id.content);
        setup = findViewById(R.id.setup);
        running = findViewById(R.id.running);
        endsAt = findViewById(R.id.ends_at);
        hint = findViewById(R.id.hint);
        ring = findViewById(R.id.ring);
        countdown = findViewById(R.id.countdown);
        start = findViewById(R.id.start);

        Typeface font = Typeface.create("google-sans", Typeface.NORMAL); // Pixel's clock font; plain sans elsewhere
        buildDisplay(font);
        buildChips();
        buildKeypad(font);
        digits = prefs.getString(SleepTimerService.PREF_DIGITS, SleepTimerService.DEFAULT_DIGITS);
        fresh = true;
        showDigits(false);

        start.setOnClickListener(v -> {
            v.performHapticFeedback(Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
            prefs.edit().putString(SleepTimerService.PREF_DIGITS, digits).apply();
            fresh = true;
            SleepTimerService.start(this);
            render();
        });
        findViewById(R.id.restart).setOnClickListener(v -> SleepTimerService.restart(this)); // the service buzzes
        findViewById(R.id.stop).setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            SleepTimerService.stop(this);
            render();
        });
        findViewById(R.id.menu).setOnClickListener(this::showMenu);
        // The service moves endAt on a restart and zeroes it when done; follow it while the screen is up.
        countdown.setOnChronometerTickListener(c -> {
            if (c.getBase() != SleepTimerService.endAt) render();
            else ring.setFraction(fractionLeft(), false);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
        SleepWidget.update(this); // an app update can leave the widget showing its blank initial layout
    }

    @Override
    protected void onPause() {
        super.onPause();
        countdown.stop();
    }

    private void buildDisplay(Typeface font) {
        LinearLayout display = findViewById(R.id.display);
        String[] labels = {"Hours", "Minutes", "Seconds"};
        for (int i = 0; i < 3; i++) {
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER);
            pairs[i] = new TextView(this);
            pairs[i].setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Large);
            pairs[i].setTextSize(76);
            pairs[i].setTypeface(font);
            TextView label = new TextView(this);
            label.setText(labels[i]);
            label.setTextSize(18);
            column.addView(pairs[i]);
            column.addView(label);
            display.addView(column, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
    }

    private void buildChips() {
        LinearLayout row = findViewById(R.id.chips);
        for (int i = 0; i < CHIP_MINUTES.length; i++) {
            int minutes = CHIP_MINUTES[i];
            Button chip = new Button(this);
            chip.setText(chipLabel(minutes));
            chip.setAllCaps(false);
            chip.setTextSize(20);
            chip.setBackgroundResource(R.drawable.pill);
            chip.setStateListAnimator(null);
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                digits = digitsFor(minutes);
                fresh = true;
                showDigits(true);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            row.addView(chip, lp);
            chips[i] = chip;
        }
    }

    private void buildKeypad(Typeface font) {
        GridLayout keypad = findViewById(R.id.keypad);
        TypedArray theme = obtainStyledAttributes(new int[]{android.R.attr.colorControlHighlight});
        ColorStateList highlight = ColorStateList.valueOf(theme.getColor(0, 0x33808080));
        theme.recycle();
        for (String key : KEYS) {
            View view;
            if (key.equals(DEL)) {
                ImageButton del = new ImageButton(this);
                del.setImageResource(R.drawable.ic_backspace);
                del.setScaleType(ImageView.ScaleType.CENTER); // natural size, not stretched to the cell
                del.setContentDescription("Delete");
                del.setOnLongClickListener(v -> {
                    digits = "";
                    fresh = false;
                    showDigits(true);
                    return true; // the long press already gave its own haptic
                });
                view = del;
            } else {
                Button digit = new Button(this, null, android.R.attr.borderlessButtonStyle);
                digit.setText(key);
                digit.setTextSize(32);
                digit.setTypeface(font);
                view = digit;
            }
            RippleDrawable ripple = new RippleDrawable(highlight, null, null); // a circle, like the Pixel dialer
            ripple.setRadius(dp(40));
            view.setBackground(ripple);
            view.setOnClickListener(v -> press(v, key));
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = 0;
            keypad.addView(view, lp);
        }
    }

    private void press(View key, String value) {
        key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (fresh && !value.equals(DEL)) digits = "";
        fresh = false;
        digits = type(digits, value);
        showDigits(true);
    }

    private void showDigits(boolean animate) {
        String d = pad(digits);
        int untyped = 6 - digits.length();
        for (int i = 0; i < 3; i++) {
            // Dim the leading digits nobody typed, like the Pixel clock.
            SpannableString pair = new SpannableString(d.substring(i * 2, i * 2 + 2));
            int dim = Math.max(0, Math.min(2, untyped - i * 2));
            int color = pairs[i].getTextColors().getDefaultColor() & 0x00FFFFFF | 0x55000000;
            if (dim > 0) pair.setSpan(new ForegroundColorSpan(color), 0, dim, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            boolean changed = !pairs[i].getText().toString().equals(pair.toString());
            pairs[i].setText(pair);
            if (animate && changed) { // the new digits rise into place
                pairs[i].setTranslationY(dp(12));
                pairs[i].setAlpha(0.3f);
                pairs[i].animate().translationY(0).alpha(1).setDuration(180)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
        }
        for (int i = 0; i < chips.length; i++) chips[i].setSelected(digits.equals(digitsFor(CHIP_MINUTES[i])));
        start.setEnabled(toSeconds(digits) > 0);
    }

    private void render() {
        long end = SleepTimerService.endAt;
        boolean on = end != 0;
        boolean wasOn = shownEnd > 0;
        if (shownEnd >= 0 && on != wasOn) {
            TransitionManager.beginDelayedTransition(content,
                    new TransitionSet().addTransition(new Fade()).addTransition(new ChangeBounds()).setDuration(250));
        }
        setup.setVisibility(on ? View.GONE : View.VISIBLE);
        running.setVisibility(on ? View.VISIBLE : View.GONE);
        countdown.setBase(end);
        if (on) {
            countdown.start();
            long wallEnd = System.currentTimeMillis() + end - SystemClock.elapsedRealtime();
            endsAt.setText("Pauses at " + DateFormat.getTimeFormat(this).format(new Date(wallEnd)));
            hint.setText(hintText());
            if (!wasOn) ring.setFraction(0, false); // a newly shown timer sweeps the ring in...
            ring.setFraction(fractionLeft(), end != shownEnd); // ...and a restart sweeps it back to full
        } else {
            countdown.stop();
        }
        shownEnd = end;
    }

    private float fractionLeft() {
        long total = SleepTimerService.totalMs;
        if (total <= 0) return 1f;
        return Math.max(0f, Math.min(1f, (SleepTimerService.endAt - SystemClock.elapsedRealtime()) / (float) total));
    }

    private String hintText() {
        String shake = shakeLevel() > 0 ? "Give the phone a light shake to restart" : "Shake to restart is off";
        if (!fadeOn()) return shake;
        return shake + "\nA soft chime, then the volume fades over the last " + SleepTimerService.FADE_MS / 1000 + " seconds";
    }

    private int shakeLevel() {
        return prefs.getInt(SleepTimerService.PREF_SHAKE, ShakeDetector.DEFAULT_LEVEL);
    }

    private boolean fadeOn() {
        return prefs.getBoolean(SleepTimerService.PREF_FADE, true);
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Activity log");
        menu.getMenu().add(0, 2, 0, "Shake sensitivity");
        MenuItem fade = menu.getMenu().add(0, 3, 0, "Fade out volume");
        fade.setCheckable(true);
        fade.setChecked(fadeOn());
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) ActivityLog.show(this);
            else if (item.getItemId() == 2) showShakeSettings();
            else prefs.edit().putBoolean(SleepTimerService.PREF_FADE, !fadeOn()).apply();
            render();
            return true;
        });
        menu.show();
    }

    /** Slider plus a live test: while the dialog is open, a shake that counts buzzes the phone. */
    private void showShakeSettings() {
        String helpText = "Shake the phone to try it: it buzzes and chimes when a shake counts. Applies from the next timer.";
        SeekBar bar = new SeekBar(this);
        bar.setMax(ShakeDetector.THRESHOLDS.length - 1);
        bar.setProgress(shakeLevel());
        bar.setContentDescription("Shake sensitivity");
        TextView help = new TextView(this);
        help.setText(helpText);
        help.setPadding(0, dp(16), 0, 0);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(24), dp(16), dp(24), 0);
        box.addView(bar);
        box.addView(help);

        ShakeDetector[] tester = {null};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Shake sensitivity")
                .setView(box)
                .setPositiveButton("Done", null)
                .create();
        SeekBar.OnSeekBarChangeListener onChange = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int level, boolean fromUser) {
                prefs.edit().putInt(SleepTimerService.PREF_SHAKE, level).apply();
                tester[0] = level == 0 ? null : new ShakeDetector(ShakeDetector.THRESHOLDS[level]);
                dialog.setTitle("Shake sensitivity: " + ShakeDetector.NAMES[level]);
                if (Build.VERSION.SDK_INT >= 30) s.setStateDescription(ShakeDetector.NAMES[level]);
                render();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        };
        bar.setOnSeekBarChangeListener(onChange);
        onChange.onProgressChanged(bar, bar.getProgress(), false);

        Runnable resetHelp = () -> help.setText(helpText);
        SensorManager sensors = getSystemService(SensorManager.class);
        SensorEventListener listener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent e) {
                if (tester[0] != null && tester[0].onSample(e.timestamp / 1_000_000, e.values[0], e.values[1], e.values[2])) {
                    SleepTimerService.buzz(MainActivity.this);
                    Chime.play(true);
                    help.setText("That shake counted.");
                    help.removeCallbacks(resetHelp);
                    help.postDelayed(resetHelp, 1500);
                }
            }
            @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
        };
        sensors.registerListener(listener, sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_GAME);
        dialog.setOnDismissListener(d -> sensors.unregisterListener(listener));
        dialog.show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
