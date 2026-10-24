package com.roche.sleeptimer;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.AlphaAnimation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LayoutAnimationController;
import android.view.animation.TranslateAnimation;
import android.widget.LinearLayout;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;

/** Tab-separated file of timer events (millis, event, detail), shown from the ⋮ menu as one table per timer. */
final class ActivityLog {
    static final String STARTED = "Started";
    static final String RESTARTED = "Restarted";
    static final String PAUSED = "Paused media";
    static final String CANCELLED = "Cancelled";
    private static final String FILE = "activity.tsv"; // 1.1's free-text activity.log is left unread
    private static final int TIMERS_SHOWN = 30;

    static void add(Context context, String event, String detail) {
        String line = System.currentTimeMillis() + "\t" + event + "\t" + detail + "\n";
        try (FileOutputStream out = context.openFileOutput(FILE, Context.MODE_APPEND)) {
            out.write(line.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // a missing log line isn't worth breaking the timer over
        }
    }

    /** Newest timer first, each timer's events in order, as {millis, event, detail}. */
    static List<List<String[]>> group(List<String> lines) {
        LinkedList<List<String[]>> timers = new LinkedList<>();
        for (String line : lines) {
            String[] entry = line.split("\t", 3);
            if (entry.length < 3) continue;
            if (timers.isEmpty() || entry[1].equals(STARTED)) timers.addFirst(new ArrayList<>());
            timers.getFirst().add(entry);
        }
        return timers;
    }

    /** "Ran 52:10" once a timer has ended, "Running" for the live one, blank if the app was killed mid-timer. */
    static String summary(List<String[]> timer, boolean running) {
        String[] last = timer.get(timer.size() - 1);
        if (!last[1].equals(PAUSED) && !last[1].equals(CANCELLED)) return running ? "Running" : "";
        long seconds = (Long.parseLong(last[0]) - Long.parseLong(timer.get(0)[0])) / 1000;
        long h = seconds / 3600, m = seconds / 60 % 60, s = seconds % 60;
        return "Ran " + (h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.ROOT, "%02d:%02d", m, s)); // DateUtils' format, minus the Android dependency
    }

    // ponytail: the file is never trimmed (a couple of KB a week); only the last TIMERS_SHOWN timers are drawn.
    static void show(Context context) {
        List<String> lines = Collections.emptyList();
        try {
            lines = Files.readAllLines(new File(context.getFilesDir(), FILE).toPath(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // nothing logged yet
        }
        List<List<String[]>> timers = group(lines);

        Dialog dialog = new Dialog(context, android.R.style.Theme_DeviceDefault_DayNight); // full screen
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.log);
        MainActivity.matchSystemBars(dialog.getWindow());
        dialog.findViewById(R.id.back).setOnClickListener(v -> dialog.dismiss());
        LinearLayout cards = dialog.findViewById(R.id.cards);
        if (timers.isEmpty()) {
            TextView empty = cell(context, "Nothing logged yet. Start a timer and it shows up here.", 16);
            empty.setAlpha(0.7f);
            cards.addView(empty);
        }
        for (int i = 0; i < Math.min(TIMERS_SHOWN, timers.size()); i++) {
            cards.addView(card(context, timers.get(i), i == 0 && SleepTimerService.endAt != 0));
        }
        // Cards rise in one after another.
        AnimationSet rise = new AnimationSet(true);
        rise.addAnimation(new AlphaAnimation(0, 1));
        rise.addAnimation(new TranslateAnimation(0, 0, dp(context, 24), 0));
        rise.setDuration(280);
        rise.setInterpolator(new DecelerateInterpolator());
        cards.setLayoutAnimation(new LayoutAnimationController(rise, 0.15f));
        dialog.show();
    }

    /** One timer: date and summary as the heading, then a row per event with dividers between, like HealthDash's cards. */
    private static View card(Context context, List<String[]> timer, boolean running) {
        SimpleDateFormat day = new SimpleDateFormat("EEE d MMM", Locale.getDefault());
        SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        int pad = dp(context, 20);

        TableLayout table = new TableLayout(context);
        table.setBackgroundResource(R.drawable.card);
        table.setPadding(pad, pad, pad, dp(context, 8));
        table.setColumnStretchable(1, true);
        table.setColumnShrinkable(2, true);

        LinearLayout heading = new LinearLayout(context);
        heading.setPadding(0, 0, 0, dp(context, 4));
        TextView date = cell(context, day.format(new Date(Long.parseLong(timer.get(0)[0]))), 18);
        date.setTypeface(Typeface.DEFAULT_BOLD);
        TextView summary = cell(context, summary(timer, running), 15);
        summary.setAlpha(0.7f);
        heading.addView(date, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        heading.addView(summary);
        table.addView(heading);

        for (int i = 0; i < timer.size(); i++) {
            String[] entry = timer.get(i);
            if (i > 0) {
                View divider = new View(context);
                divider.setBackgroundColor(0x33808080);
                table.addView(divider, new TableLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));
            }
            TableRow row = new TableRow(context);
            row.setPadding(0, dp(context, 12), 0, dp(context, 12));
            TextView at = cell(context, time.format(new Date(Long.parseLong(entry[0]))), 16);
            at.setPadding(0, 0, dp(context, 16), 0);
            TextView event = cell(context, entry[1], 16);
            event.setCompoundDrawablesRelativeWithIntrinsicBounds(dot(context, entry[1]), null, null, null);
            event.setCompoundDrawablePadding(dp(context, 10));
            TextView detail = cell(context, entry[2], 15);
            detail.setGravity(Gravity.END);
            detail.setAlpha(0.7f);
            row.addView(at);
            row.addView(event);
            row.addView(detail);
            table.addView(row);
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(context, 12);
        table.setLayoutParams(lp);
        return table;
    }

    /** Colour-codes events so a night reads at a glance: start blue, restart amber, paused green, cancel grey. */
    private static GradientDrawable dot(Context context, String event) {
        int color;
        switch (event) {
            case STARTED: color = 0xFF4C8DF6; break; // not the accent: that's near-white in dark mode, like grey
            case RESTARTED: color = 0xFFFBBC04; break;
            case PAUSED: color = 0xFF34A853; break;
            default: color = 0xFF9AA0A6;
        }
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        dot.setSize(dp(context, 8), dp(context, 8));
        return dot;
    }

    private static TextView cell(Context context, String text, int sp) {
        TextView view = new TextView(context);
        view.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        view.setTextSize(sp);
        view.setText(text);
        return view;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
