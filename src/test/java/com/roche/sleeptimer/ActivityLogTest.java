package com.roche.sleeptimer;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class ActivityLogTest {
    private final List<List<String[]>> timers = ActivityLog.group(Arrays.asList(
            "1000\tStarted\t30:00 · app",
            "2000\tRestarted\tshake",
            "3125000\tPaused media\ttimer ran out",
            "garbage line",
            "4000000\tStarted\t45:00 · widget",
            "4005000\tRestarted\twidget"));

    @Test
    public void newestTimerFirstWithItsEventsInOrder() {
        assertEquals(2, timers.size());
        assertEquals("4000000", timers.get(0).get(0)[0]);
        assertEquals("Restarted", timers.get(0).get(1)[1]);
        assertEquals(3, timers.get(1).size());
        assertEquals("shake", timers.get(1).get(1)[2]);
    }

    @Test
    public void summaryShowsHowLongAnEndedTimerRan() {
        assertEquals("Ran 52:04", ActivityLog.summary(timers.get(1), false));
        assertEquals("Running", ActivityLog.summary(timers.get(0), true));
        assertEquals("", ActivityLog.summary(timers.get(0), false)); // app killed mid-timer
    }
}
