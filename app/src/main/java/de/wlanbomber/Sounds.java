package de.wlanbomber;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.util.Log;

import java.util.Random;

/** Kurze, selbst berechnete Klaenge. */
final class Sounds {
    static final int LAY = 0, BOOM = 1, PICKUP = 2, HIT = 3, WIN = 4, BEEP = 5, CONFUSED = 6, BOOST = 7, SHOOT = 8;
    private static final int RATE = 22050;
    private final AudioTrack[] tracks = new AudioTrack[9];

    Sounds() {
        tracks[LAY] = track(tones(0.07, 0.5, 190, 140));
        tracks[BOOM] = track(boom());
        tracks[PICKUP] = track(tones(0.06, 0.4, 660, 880, 1320));
        tracks[HIT] = track(tones(0.12, 0.6, 440, 330, 220, 147));
        tracks[WIN] = track(tones(0.13, 0.5, 523, 659, 784, 1047, 784, 1047));
        tracks[CONFUSED] = track(tones(0.08, 0.4, 520, 390, 560, 350));
        tracks[BOOST] = track(tones(0.045, 0.4, 220, 277, 330, 415, 494, 622));
        tracks[SHOOT] = track(tones(0.035, 0.45, 740, 440, 260));
        tracks[BEEP] = track(tones(0.09, 0.35, 880));
    }

    private static short[] tones(double each, double volume, int... pitches) {
        int n = (int) (each * RATE);
        short[] out = new short[n * pitches.length];
        double phase = 0;
        for (int i = 0; i < out.length; i++) {
            double fade = Math.min(1, Math.min(i % n, n - i % n) / 60.0) * (1 - 0.5 * (i % n) / n);
            phase += 2 * Math.PI * pitches[i / n] / RATE;
            out[i] = (short) (32767 * volume * fade * (0.75 * Math.sin(phase) + 0.25 * Math.sin(3 * phase)));
        }
        return out;
    }

    private static short[] boom() {
        short[] out = new short[RATE * 6 / 10];
        Random random = new Random(1);
        double low = 0, phase = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE, left = 1 - i / (double) out.length;
            low += (random.nextDouble() * 2 - 1 - low) * (0.05 + 0.4 * Math.exp(-t * 12)); // dumpfer werdendes Rauschen
            phase += 2 * Math.PI * (45 + 70 * Math.exp(-t * 9)) / RATE;
            out[i] = (short) (32767 * Math.max(-1, Math.min(1, (low * 1.6 + 0.6 * Math.sin(phase)) * left * left)));
        }
        return out;
    }

    private static AudioTrack track(short[] pcm) {
        try {
            AudioTrack t = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(pcm.length * 2).setTransferMode(AudioTrack.MODE_STATIC).build();
            t.write(pcm, 0, pcm.length);
            return t;
        } catch (RuntimeException e) {
            Log.w("wlanbomber", "Ton", e); // dann eben ohne
            return null;
        }
    }

    void play(int which) {
        AudioTrack t = tracks[which];
        if (t == null) return;
        try {
            t.stop();
            t.reloadStaticData();
            t.play();
        } catch (IllegalStateException e) {
            Log.w("wlanbomber", "Ton", e);
        }
    }

    void release() {
        for (AudioTrack t : tracks) if (t != null) t.release();
    }
}
