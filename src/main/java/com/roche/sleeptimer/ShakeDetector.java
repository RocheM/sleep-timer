package com.roche.sleeptimer;

import java.util.ArrayDeque;

/**
 * A shake is a few quick flicks of the hand: the phone's own movement, with gravity filtered out, crossing the
 * threshold three times within a moment. Putting the phone down or a knock on the locker is one stroke, and so
 * is the slow tilt of picking it up, so none of them restarts the timer on its own.
 */
final class ShakeDetector {
    // ponytail: calibration knobs. THRESHOLDS index = the sensitivity setting, 0 = off. Values are m/s² of
    // movement with gravity removed (a still phone reads about 0), so a lower number is easier to set off.
    // A light wrist shake is roughly 5–8 m/s²; 1.3's gravity-inclusive levels couldn't see one at all.
    static final float[] THRESHOLDS = {0, 12, 8, 5, 3.5f, 2.5f};
    static final String[] NAMES = {"Off", "Very low", "Low", "Medium", "High", "Very high"};
    static final int DEFAULT_LEVEL = 3; // a light shake of the phone picked up off the bedside locker
    static final int STROKES = 3;
    static final long WINDOW_MS = 800;
    static final long MIN_STROKE_GAP_MS = 70; // a hard knock rings for a few samples; that's still one stroke
    static final long COOLDOWN_MS = 1500;     // one restart, one buzz, one chime per shake
    private static final float GRAVITY_SMOOTHING = 0.05f; // low-pass that follows tilting, not shaking

    private final float threshold;
    private float[] gravity;
    private boolean inStroke;
    private final ArrayDeque<Long> strokes = new ArrayDeque<>();
    private long lastShake = -COOLDOWN_MS;

    ShakeDetector(float threshold) {
        this.threshold = threshold;
    }

    /** Feed one accelerometer sample; true when it completes a shake. */
    boolean onSample(long timeMs, float x, float y, float z) {
        if (gravity == null) gravity = new float[]{x, y, z};
        gravity[0] += GRAVITY_SMOOTHING * (x - gravity[0]);
        gravity[1] += GRAVITY_SMOOTHING * (y - gravity[1]);
        gravity[2] += GRAVITY_SMOOTHING * (z - gravity[2]);
        float mx = x - gravity[0], my = y - gravity[1], mz = z - gravity[2];
        float movement = (float) Math.sqrt(mx * mx + my * my + mz * mz);

        if (movement < threshold * 0.6f) inStroke = false; // settled between flicks: ready for the next one
        if (inStroke || movement < threshold) return false;
        inStroke = true;
        if (!strokes.isEmpty() && timeMs - strokes.peekLast() < MIN_STROKE_GAP_MS) return false;
        strokes.addLast(timeMs);
        while (timeMs - strokes.peekFirst() > WINDOW_MS) strokes.removeFirst();
        if (strokes.size() < STROKES || timeMs - lastShake < COOLDOWN_MS) return false;
        lastShake = timeMs;
        strokes.clear();
        return true;
    }
}
