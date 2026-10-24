package com.roche.sleeptimer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ChimeTest {
    @Test
    public void staysSoftAndStartsAndEndsWithoutAClick() {
        short[] pcm = Chime.notes(659, 494);
        int peak = 0;
        for (short sample : pcm) peak = Math.max(peak, Math.abs(sample));
        assertEquals(Math.round(Chime.LEVEL * Short.MAX_VALUE), peak, 1); // never louder than the knob says
        int quiet = peak / 50;
        assertTrue("first sample " + pcm[0], Math.abs(pcm[0]) <= quiet);
        assertTrue("last sample " + pcm[pcm.length - 1], Math.abs(pcm[pcm.length - 1]) <= quiet);
    }
}
