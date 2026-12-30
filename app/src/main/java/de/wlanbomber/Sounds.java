package de.wlanbomber;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.SystemClock;
import android.util.Log;

import java.util.Random;

/** Kurze, selbst berechnete Klaenge. */
final class Sounds {
    static final int LAY = 0, BOOM = 1, PICKUP = 2, WIN = 4, BEEP = 5, CONFUSED = 6, BOOST = 7, SHOOT = 8, HISS = 19;
    /** Lustiges fuer Treffer; die ersten drei sind Stimmen. */
    private static final int OUCH = 9, WHEE = 10, OOH = 11, BOING = 12, QUACK = 13, SQUEAK = 14, SLIDE = 15, TROMBONE = 16, FREEZE = 17, CLANG = 18, GUN = 20;
    /** Stimmlage je Figur. */
    private static final float[] PITCH = {1, 1.32f, 0.8f, 1.15f, 0.68f, 1.5f};
    private static final int RATE = 22050;
    private final AudioTrack[] tracks = new AudioTrack[21];
    private long shot;
    private final Random random = new Random();
    private boolean released;
    /** Leiser, solange jemand spricht. */
    volatile float loudness = 1;

    Sounds() {
        tracks[LAY] = track(tones(0.07, 0.5, 190, 140));
        tracks[BOOM] = track(boom());
        tracks[PICKUP] = track(tones(0.06, 0.4, 660, 880, 1320));
        tracks[WIN] = track(tones(0.13, 0.5, 523, 659, 784, 1047, 784, 1047));
        tracks[CONFUSED] = track(tones(0.08, 0.4, 520, 390, 560, 350));
        tracks[BOOST] = track(tones(0.045, 0.4, 220, 277, 330, 415, 494, 622));
        tracks[SHOOT] = track(tones(0.035, 0.45, 740, 440, 260));
        tracks[BEEP] = track(tones(0.09, 0.35, 880));
        new Thread(() -> { // das Berechnen dauert einen Moment und soll den Start nicht aufhalten
            add(OUCH, Tunes.ouch());
            add(WHEE, Tunes.whee());
            add(OOH, Tunes.ooh());
            add(BOING, Tunes.boing());
            add(QUACK, Tunes.quack());
            add(SQUEAK, Tunes.squeak());
            add(SLIDE, Tunes.slide());
            add(TROMBONE, Tunes.trombone());
            add(FREEZE, Tunes.freeze());
            add(CLANG, Tunes.clang());
            add(HISS, Tunes.hiss());
            add(GUN, Tunes.gun());
        }, "klaenge").start();
    }

    private synchronized void add(int which, short[] pcm) { if (!released) tracks[which] = track(pcm); }

    /** Spielt, was seit dem vorigen Stand irgendwem zugestossen ist. */
    void hits(Game old, Game now, int me) {
        for (int s = 0; s < Game.SLOTS; s++) {
            int what = Hits.what(old, now, s);
            float loud = what == Hits.NONE ? 0 : Hits.volume(now, s, me);
            if (loud < 0.05f) continue;
            switch (what) {
                case Hits.OUT:
                    if (s == me) play(TROMBONE, loud, 1);
                    else {
                        cry(s, loud);
                        play(SLIDE, loud * 0.6f, 1);
                    }
                    break;
                case Hits.HURT: cry(s, loud); break;
                case Hits.STUNNED: play(BOING, loud, 1); break;
                case Hits.FROZEN: play(FREEZE, loud, 1); break;
                case Hits.SHRUNK: play(SQUEAK, loud, 1.35f); break;
                case Hits.SPUN:
                    int[] funny = {BOING, QUACK, SQUEAK};
                    play(funny[random.nextInt(3)], loud * 0.8f, 0.9f + random.nextFloat() * 0.25f);
                    cry(s, loud);
                    break;
                case Hits.FALLEN: play(SLIDE, loud, 1); break;
                default: play(CLANG, loud, 1);
            }
        }
    }

    /** Dauerfeuer: hoechstens ein Schlag alle 80 ms, sonst schneidet einer den anderen ab. */
    void gun(float volume) {
        long now = SystemClock.uptimeMillis();
        if (now - shot < 80) return;
        shot = now;
        play(GUN, volume, 0.94f + random.nextFloat() * 0.12f);
    }

    /** Aufschrei in der Stimmlage der Figur, immer wieder anders. */
    private void cry(int slot, float loud) {
        long now = SystemClock.uptimeMillis();
        if (now - cried[slot] < 250) return; // im Dauerfeuer nicht bei jedem Treffer
        cried[slot] = now;
        play(OUCH + random.nextInt(3), loud, PITCH[slot] * (0.94f + random.nextFloat() * 0.12f));
    }

    private final long[] cried = new long[Game.SLOTS];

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

    void play(int which) { play(which, 1, 1); }

    void play(int which, float volume) { play(which, volume, 1); }

    private synchronized void play(int which, float volume, float speed) {
        AudioTrack t = tracks[which];
        if (t == null) return;
        try {
            t.stop();
            t.reloadStaticData();
            t.setVolume(volume * loudness);
            t.setPlaybackRate(Math.round(RATE * speed));
            t.play();
        } catch (IllegalStateException e) {
            Log.w("wlanbomber", "Ton", e);
        }
    }

    synchronized void release() {
        released = true;
        for (AudioTrack t : tracks) if (t != null) t.release();
    }
}
