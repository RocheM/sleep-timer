package com.roche.sleeptimer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ShakeDetectorTest {
    private static final float G = 9.81f;
    private static final long STEP = 20; // SENSOR_DELAY_GAME is ~50 Hz

    private ShakeDetector detector = level(ShakeDetector.DEFAULT_LEVEL);
    private long firstShakeAt = -1;

    private static ShakeDetector level(int level) {
        return new ShakeDetector(ShakeDetector.THRESHOLDS[level]);
    }

    /** Phone held upright, shaken side to side at 3 Hz with the given peak acceleration. Returns shakes seen. */
    private int shake(long from, long to, float peak) {
        int shakes = 0;
        for (long t = from; t < to; t += STEP) {
            float x = (float) (peak * Math.sin(2 * Math.PI * 3 * (t - from) / 1000.0));
            if (detector.onSample(t, x, G, 0)) {
                if (firstShakeAt < 0) firstShakeAt = t;
                shakes++;
            }
        }
        return shakes;
    }

    private int still(long from, long to) {
        return shake(from, to, 0);
    }

    @Test
    public void stillPhoneNeverShakes() {
        assertEquals(0, still(0, 5000));
    }

    @Test
    public void knockOnTheLockerIsNotAShake() {
        still(0, 1000);
        int shakes = 0;
        for (long t = 1000; t < 1060; t += STEP) if (detector.onSample(t, 30, G, -30)) shakes++;
        assertEquals(0, shakes + still(1060, 3000));
    }

    @Test
    public void pickingThePhoneUpIsNotAShake() {
        int shakes = 0;
        for (long t = 0; t < 1000; t += STEP) if (detector.onSample(t, 0, 0, G)) shakes++; // flat on the locker
        for (long t = 1000; t <= 1500; t += STEP) { // tilted upright over half a second
            double a = (t - 1000) / 500.0 * Math.PI / 2;
            if (detector.onSample(t, 0, (float) (G * Math.sin(a)), (float) (G * Math.cos(a)))) shakes++;
        }
        assertEquals(0, shakes + still(1520, 4000));
    }

    @Test
    public void lightShakeFiresQuicklyThenOncePerCooldown() {
        still(0, 1000);
        assertEquals(2, shake(1000, 4000, 7)); // fires, waits out the 1.5 s cooldown, fires again
        assertTrue("fired " + (firstShakeAt - 1000) + " ms into the shake", firstShakeAt - 1000 <= 600);
    }

    @Test
    public void sensitivitySettingChangesWhatCounts() {
        detector = level(2); // Low
        still(0, 1000);
        assertEquals(0, shake(1000, 3000, 7)); // a light shake isn't enough
        detector = level(2);
        still(0, 1000);
        assertTrue(shake(1000, 3000, 15) > 0); // a firm one is
    }
}
