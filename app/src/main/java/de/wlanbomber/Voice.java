package de.wlanbomber;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.NoiseSuppressor;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

/**
 * Sprechfunk: Das Mikrofon ist nur offen, solange die Sprechtaste gedrueckt ist. Wer spricht, hoert solange nichts; so
 * kann keine Schleife entstehen, wenn mehrere Handys im selben Raum liegen.
 */
final class Voice {
    private static final int RATE = 16_000;
    private static final long IDLE = 2000;

    final Speech speech;
    private final Object bell = new Object();
    private final Thread mic = new Thread(this::micLoop, "mikrofon"), speaker = new Thread(this::playLoop, "stimmen");
    private volatile boolean running = true, wanted, open, failed;

    Voice(Mesh mesh) {
        speech = new Speech(mesh, SystemClock::elapsedRealtime);
        speech.woken = this::wake;
        mic.start();
        speaker.start();
    }

    private void wake() { synchronized (bell) { bell.notifyAll(); } }

    /** Taste gedrueckt oder losgelassen. */
    void talk(boolean on) {
        if (on) failed = false;
        wanted = on;
        wake();
    }

    boolean wanted() { return wanted; }

    /** Ist das Mikrofon wirklich offen? */
    boolean open() { return open; }

    /** Liess es sich nicht oeffnen, etwa weil gerade telefoniert wird? */
    boolean failed() { return failed; }

    void close() {
        running = wanted = false;
        speech.woken = () -> {};
        wake();
    }

    private void sleep() {
        synchronized (bell) {
            try {
                bell.wait(500);
            } catch (InterruptedException ignored) {
                // die Schleifen pruefen running
            }
        }
    }

    // ---- Mikrofon ----

    private void micLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        while (running) {
            if (!wanted) {
                sleep();
                continue;
            }
            try {
                record();
            } catch (RuntimeException e) {
                Log.w("wlanbomber", "Mikrofon", e);
                failed = true;
                wanted = false;
            }
        }
    }

    @SuppressLint("MissingPermission") // geprueft, bevor die Taste etwas ausloest; sonst meldet Android hier einen Fehler
    private void record() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(Math.max(min, Adpcm.FRAME * 8)).build();
        NoiseSuppressor noise = null;
        try {
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("nicht bereit");
            if (NoiseSuppressor.isAvailable()) noise = NoiseSuppressor.create(rec.getAudioSessionId());
            if (noise != null) noise.setEnabled(true);
            rec.startRecording();
            short[] frame = new short[Adpcm.FRAME];
            while (running && wanted) {
                for (int got = 0; got < frame.length; ) {
                    int n = rec.read(frame, got, frame.length - got);
                    if (n <= 0) throw new IllegalStateException("Lesefehler " + n);
                    got += n;
                }
                open = true;
                speech.say(frame);
            }
        } finally {
            open = false;
            if (noise != null) noise.release();
            rec.release();
        }
    }

    // ---- Lautsprecher ----

    private void playLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        while (running) {
            if (!speech.busy(IDLE)) {
                sleep();
                continue;
            }
            try {
                play();
            } catch (RuntimeException e) {
                Log.w("wlanbomber", "Stimmen", e); // etwa nach einem Neustart des Tondienstes: gleich neu oeffnen
                SystemClock.sleep(500);
            }
        }
    }

    private void play() {
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(Math.max(min, Adpcm.FRAME * 4)).setTransferMode(AudioTrack.MODE_STREAM).build();
        try {
            track.play();
            Log.i("wlanbomber", "Stimme von " + speech.talking());
            short[] out = new short[Adpcm.FRAME], silence = new short[Adpcm.FRAME];
            while (running && speech.busy(IDLE)) {
                speech.mix(out); // auch beim Sprechen, sonst kaeme das Verpasste danach
                int n = track.write(wanted ? silence : out, 0, out.length); // wartet, bis Platz ist, und gibt so den Takt vor
                if (n < 0) throw new IllegalStateException("Schreibfehler " + n);
            }
        } finally {
            track.release();
        }
    }
}
