package com.roche.sleeptimer;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class TimeEntryTest {
    private static String typeAll(String... keys) {
        String digits = "";
        for (String key : keys) digits = MainActivity.type(digits, key);
        return digits;
    }

    @Test
    public void digitsShiftInFromTheRight() {
        assertEquals(90, MainActivity.toSeconds(typeAll("1", "3", "0")));          // 00:01:30
        assertEquals(5400, MainActivity.toSeconds(typeAll("9", "0", "00")));       // 90 min typed as minutes
        assertEquals(3600 + 1800, MainActivity.toSeconds(typeAll("1", "3", "0", "00"))); // 01:30:00
    }

    @Test
    public void leadingZerosDeleteAndTheSixDigitCap() {
        assertEquals("", typeAll("0", "00"));
        assertEquals("1234", typeAll("1", "2", "3", "4", "5", MainActivity.DEL));
        assertEquals("123456", typeAll("1", "2", "3", "4", "5", "6", "7"));
        assertEquals("123450", typeAll("1", "2", "3", "4", "5", "00"));
        assertEquals(0, MainActivity.toSeconds(""));
    }
}
