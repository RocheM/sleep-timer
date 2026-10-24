package com.roche.sleeptimer;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;

/**
 * Soft two-note chimes, synthesised so there's no sound file: falling as the volume starts to fade,
 * rising when a shake restarts the timer. They play on the media stream, so they come out of the same
 * headphones at a level relative to whatever is playing, and mix in without taking audio focus.
 */
final class Chime {
    // ponytail: calibration knob. Peak as a share of full scale at the current media volume; lower is softer.
    static final float LEVEL = 0.12f;
    private static final int RATE = 44_100;

    static void play(boolean rising) {
        short[] pcm = rising ? notes(494, 659) : notes(659, 494); // B4 → E5, or E5 → B4
        try {
            AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(pcm.length * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            track.write(pcm, 0, pcm.length);
            track.play();
            new Handler(Looper.getMainLooper()).postDelayed(track::release, pcm.length * 1000L / RATE + 250);
        } catch (RuntimeException ignored) {
            // a missing chime isn't worth breaking the timer over
        }
    }

    /** One second of two bell-like notes, the second 180 ms after the first, peaking at exactly LEVEL. */
    static short[] notes(float first, float second) {
        float[] mix = new float[RATE];
        addNote(mix, 0, first);
        addNote(mix, RATE * 180 / 1000, second);
        float peak = 0;
        for (float sample : mix) peak = Math.max(peak, Math.abs(sample));
        short[] pcm = new short[mix.length];
        for (int i = 0; i < mix.length; i++) pcm[i] = (short) Math.round(mix[i] / peak * LEVEL * Short.MAX_VALUE);
        return pcm;
    }

    private static void addNote(float[] mix, int start, float hz) {
        for (int i = start; i < mix.length; i++) {
            double t = (i - start) / (double) RATE;
            double envelope = Math.min(1, t / 0.01) * Math.exp(-t * 6); // 10 ms attack so it doesn't click, then rings out
            mix[i] += (float) (envelope * (Math.sin(2 * Math.PI * hz * t) + 0.25 * Math.sin(4 * Math.PI * hz * t)));
        }
    }
}
