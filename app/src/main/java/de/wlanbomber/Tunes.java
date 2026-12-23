package de.wlanbomber;

import java.util.Random;

/** Berechnet die lustigen Klaenge fuer Treffer; ohne Android, damit sie sich pruefen lassen. */
final class Tunes {
    static final int RATE = 22050;

    private Tunes() {}

    /** Wert zwischen Stuetzpunkten: Zeit (0 bis 1), Wert, Zeit, Wert ... */
    private static double at(double t, double... p) {
        for (int i = 2; i < p.length; i += 2)
            if (t <= p[i]) return p[i - 1] + (p[i + 1] - p[i - 1]) * (t - p[i - 2]) / (p[i] - p[i - 2]);
        return p[p.length - 1];
    }

    /** Bringt alles auf gleiche Lautstaerke und blendet die Enden aus, damit nichts knackt. */
    private static short[] finish(double[] in, double volume) {
        double peak = 1e-9;
        for (double d : in) peak = Math.max(peak, Math.abs(d));
        short[] out = new short[in.length];
        for (int i = 0; i < in.length; i++) {
            double edge = Math.min(1, Math.min(i / 60.0, (in.length - 1 - i) / 300.0));
            out[i] = (short) (32767 * volume * edge * in[i] / peak);
        }
        return out;
    }

    /** Stimme: Obertoene, deren Staerke zwei wandernde Resonanzen formen; so entstehen Vokale. */
    private static short[] voice(double seconds, double[] pitch, double[] first, double[] second, double wobble) {
        double[] out = new double[(int) (seconds * RATE)];
        double phase = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) out.length, f = at(t, pitch) * (1 + wobble * Math.sin(2 * Math.PI * 9 * i / RATE)), a = at(t, first), b = at(t, second);
            phase += 2 * Math.PI * f / RATE;
            double sum = 0;
            for (int h = 1; h * f < 4500; h++) {
                double x = (h * f - a) / 130, y = (h * f - b) / 180;
                sum += Math.sin(h * phase) * (1 / (1 + x * x) + 0.6 / (1 + y * y) + 0.02);
            }
            out[i] = sum * Math.min(1, 5 * (1 - t));
        }
        return finish(out, 0.75);
    }

    static short[] ouch() {
        return voice(0.5, new double[] {0, 300, 0.25, 470, 0.55, 330, 0.75, 400, 1, 240}, new double[] {0, 850, 0.3, 800, 0.5, 350, 0.68, 850, 1, 800},
                new double[] {0, 1300, 0.3, 1200, 0.5, 750, 0.68, 1300, 1, 1200}, 0.01);
    }

    static short[] whee() {
        return voice(0.55, new double[] {0, 280, 0.45, 820, 0.7, 760, 1, 380}, new double[] {0, 350, 0.3, 320, 1, 300}, new double[] {0, 750, 0.35, 2300, 1, 2300}, 0.03);
    }

    static short[] ooh() {
        return voice(0.6, new double[] {0, 420, 0.2, 440, 1, 190}, new double[] {0, 520, 1, 430}, new double[] {0, 950, 1, 800}, 0.045);
    }

    /** Sprungfeder, danach zwitschern zwei Voegel um den Kopf. */
    static short[] boing() {
        double[] out = new double[RATE * 9 / 10];
        double phase = 0, chirp = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE, swing = Math.exp(-t * 5);
            phase += 2 * Math.PI * (150 + 90 * t + 70 * swing * Math.sin(2 * Math.PI * 17 * t)) / RATE;
            out[i] = swing * (Math.sin(phase) + 0.5 * Math.sin(2.02 * phase) + 0.35 * Math.sin(3.05 * phase));
            double c = t - 0.42;
            if (c > 0) {
                double in = c % 0.12 / 0.12;
                chirp += 2 * Math.PI * (2100 + 900 * Math.sin(Math.PI * in)) / RATE;
                out[i] += 0.3 * Math.sin(chirp) * Math.max(0, Math.sin(Math.PI * Math.min(1, in * 1.5)));
            }
        }
        return finish(out, 0.7);
    }

    /** Quak, quak: naeselnde Hupe. */
    static short[] quack() {
        int part = RATE * 17 / 100;
        double[] out = new double[part * 2 + RATE / 20];
        for (int n = 0; n < 2; n++) {
            double phase = 0;
            for (int i = 0; i < part; i++) {
                double t = i / (double) part, f = (n == 0 ? 330 : 290) * (1 - 0.3 * t), sum = 0;
                phase += 2 * Math.PI * f / RATE;
                for (int h = 1; h * f < 5000; h++) {
                    double x = (h * f - 1150) / 260, y = (h * f - 2700) / 400;
                    sum += Math.sin(h * phase) * (0.12 + 1 / (1 + x * x) + 0.5 / (1 + y * y));
                }
                out[n * (part + RATE / 20) + i] = sum * Math.min(1, t * 12) * Math.pow(1 - t, 0.7);
            }
        }
        return finish(out, 0.65);
    }

    /** Gummiente, auf die jemand tritt: rasch hinauf und wieder herunter. */
    static short[] squeak() {
        double[] out = new double[RATE * 32 / 100];
        double phase = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) out.length;
            phase += 2 * Math.PI * at(t, 0, 700, 0.3, 1900, 0.5, 1500, 0.55, 900, 0.8, 1600, 1, 1000) * (1 + 0.02 * Math.sin(i * 0.05)) / RATE;
            out[i] = (Math.sin(phase) + 0.35 * Math.sin(2 * phase) + 0.15 * Math.sin(3 * phase)) * (t > 0.47 && t < 0.55 ? 0.15 : 1) * Math.min(1, 6 * (1 - t));
        }
        return finish(out, 0.55);
    }

    /** Kolbenpfeife abwaerts, am Ende ein Plumps. */
    static short[] slide() {
        double[] out = new double[RATE * 95 / 100];
        double phase = 0, low = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE;
            if (t < 0.72) {
                phase += 2 * Math.PI * 1500 * Math.pow(0.17, t / 0.72) * (1 + 0.02 * Math.sin(2 * Math.PI * 7 * t)) / RATE;
                out[i] = 0.7 * (Math.sin(phase) + 0.2 * Math.sin(2 * phase)) * Math.min(1, (0.72 - t) * 30);
            } else {
                double p = t - 0.72;
                low += 2 * Math.PI * (90 + 260 * Math.exp(-p * 28)) / RATE;
                out[i] = 1.2 * Math.sin(low) * Math.exp(-p * 16);
            }
        }
        return finish(out, 0.65);
    }

    /** Traurige Posaune: waeh, waeh, waeh, waaaeh. */
    static short[] trombone() {
        double[] pitches = {233, 220, 208, 196}, starts = {0, 0.27, 0.54, 0.81, 1.55};
        double[] out = new double[(int) (starts[4] * RATE)];
        double phase = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE;
            int n = t < starts[1] ? 0 : t < starts[2] ? 1 : t < starts[3] ? 2 : 3;
            double in = (t - starts[n]) / (starts[n + 1] - starts[n]), f = pitches[n] * (n == 3 ? 1 - 0.1 * in + 0.03 * Math.sin(2 * Math.PI * 5.5 * t) : 1), sum = 0;
            phase += 2 * Math.PI * f / RATE;
            double open = 500 + 900 * Math.sin(Math.PI * Math.min(1, in * 1.1)); // Daempfer auf und zu
            for (int h = 1; h < 16; h++) {
                double x = (h * f - open) / 420;
                sum += Math.sin(h * phase) * (0.1 + 1 / (1 + x * x)) / Math.sqrt(h);
            }
            out[i] = sum * Math.min(1, in * 14) * Math.min(1, (1 - in) * 7);
        }
        return finish(out, 0.6);
    }

    /** Einfrieren: helles Klirren, das nach oben laeuft. */
    static short[] freeze() {
        double[] out = new double[RATE * 7 / 10];
        Random random = new Random(5);
        for (int n = 0; n < 16; n++) {
            int from = n * RATE / 40;
            double f = 1500 + n * 130 + random.nextInt(300);
            for (int i = from; i < out.length; i++) {
                double t = (i - from) / (double) RATE;
                out[i] += Math.exp(-t * 17) * (Math.sin(2 * Math.PI * f * t) + 0.5 * Math.sin(2 * Math.PI * f * 2.76 * t));
            }
        }
        return finish(out, 0.55);
    }

    /** Ein Schuss aus dem Maschinengewehr: kurzer, trockener Schlag. */
    static short[] gun() {
        double[] out = new double[RATE * 9 / 100];
        Random random = new Random(3);
        double low = 0, phase = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE;
            low += (random.nextDouble() * 2 - 1 - low) * 0.5;
            phase += 2 * Math.PI * (120 + 260 * Math.exp(-t * 90)) / RATE;
            out[i] = (low * Math.exp(-t * 60) + 0.8 * Math.sin(phase) * Math.exp(-t * 45));
        }
        return finish(out, 0.6);
    }

    /** Heisses Metall zischt aus. */
    static short[] hiss() {
        double[] out = new double[RATE * 8 / 10];
        Random random = new Random(4);
        double low = 0;
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) out.length, noise = random.nextDouble() * 2 - 1;
            low += (noise - low) * 0.25;
            out[i] = (noise - low) * Math.min(1, t * 25) * Math.pow(1 - t, 1.6);
        }
        return finish(out, 0.6);
    }

    /** Kochtopf: Ein Schild faengt den Treffer ab. */
    static short[] clang() {
        double[] out = new double[RATE * 6 / 10], parts = {1, 1.51, 2.13, 2.87, 3.96};
        for (int i = 0; i < out.length; i++) {
            double t = i / (double) RATE;
            for (int n = 0; n < parts.length; n++) out[i] += Math.sin(2 * Math.PI * 520 * parts[n] * t) * Math.exp(-t * (6 + 4 * n)) / (1 + 0.5 * n);
        }
        return finish(out, 0.6);
    }
}
