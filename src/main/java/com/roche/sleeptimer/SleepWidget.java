package com.roche.sleeptimer;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Date;

/** Home-screen widget: the last time and Start while idle, a live countdown with Restart and Stop while running. */
public class SleepWidget extends AppWidgetProvider {
    private static final int[] CHIP_IDS = {R.id.chip0, R.id.chip1, R.id.chip2, R.id.chip3}; // one per CHIP_MINUTES

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        update(context);
    }

    /** The service calls this whenever a timer starts, restarts or ends; the countdown ticks by itself. */
    static void update(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, SleepWidget.class));
        if (ids.length == 0) return;

        long end = SleepTimerService.endAt;
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);
        views.setViewVisibility(R.id.idle, end == 0 ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.active, end == 0 ? View.GONE : View.VISIBLE);
        views.setTextViewText(R.id.duration, DateUtils.formatElapsedTime(SleepTimerService.savedSeconds(context)));
        views.setChronometer(R.id.countdown, end, null, end != 0);
        views.setChronometerCountDown(R.id.countdown, true);
        long wallEnd = System.currentTimeMillis() + end - SystemClock.elapsedRealtime();
        views.setTextViewText(R.id.ends_at, "Pauses at " + DateFormat.getTimeFormat(context).format(new Date(wallEnd)));
        views.setOnClickPendingIntent(android.R.id.background, PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        views.setOnClickPendingIntent(R.id.start, SleepTimerService.pending(context, SleepTimerService.ACTION_START, "widget"));
        for (int i = 0; i < CHIP_IDS.length; i++) {
            int minutes = MainActivity.CHIP_MINUTES[i];
            views.setTextViewText(CHIP_IDS[i], MainActivity.chipLabel(minutes));
            views.setOnClickPendingIntent(CHIP_IDS[i], SleepTimerService.pending(context,
                    SleepTimerService.ACTION_START, "widget", MainActivity.digitsFor(minutes)));
        }
        views.setOnClickPendingIntent(R.id.restart, SleepTimerService.pending(context, SleepTimerService.ACTION_RESTART, "widget"));
        views.setOnClickPendingIntent(R.id.stop, SleepTimerService.pending(context, SleepTimerService.ACTION_STOP, "widget"));
        manager.updateAppWidget(ids, views);
    }
}
