package de.wlanbomber;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Zeichnet die Seeschlacht raeumlich: einfache Koerper aus ebenen Flaechen, von hinten nach vorn gemalt.
 * Wie in den Regeln zeigt y nach unten, x laeuft von der blauen zur roten Basis und z von dort aus gesehen nach rechts.
 */
final class SeaScene {
    private static final int BITS = 260, MOST = 1400;
    private static final float NEAR = 0.6f;

    /** Koerper: je Flaeche Ecken und Farbe; 1 und 2 stehen fuer die Farben des Teams, hell und dunkel. */
    private static final class Mesh {
        final List<float[]> faces = new ArrayList<>();
        final List<Integer> colors = new ArrayList<>();

        Mesh face(int color, float... p) {
            faces.add(p);
            colors.add(color);
            return this;
        }

        /** Quader, oben um in eingezogen. */
        Mesh box(int color, float x1, float y1, float z1, float x2, float y2, float z2, float in) {
            float a = x1 + in, b = x2 - in, c = z1 + in, d = z2 - in; // y1 ist oben
            face(color, a, y1, c, b, y1, c, b, y1, d, a, y1, d);
            face(color, a, y1, c, x1, y2, z1, x2, y2, z1, b, y1, c);
            face(color, a, y1, d, b, y1, d, x2, y2, z2, x1, y2, z2);
            face(color, a, y1, c, a, y1, d, x1, y2, z2, x1, y2, z1);
            face(color, b, y1, c, x2, y2, z1, x2, y2, z2, b, y1, d);
            return this;
        }

        /** Saeule mit n Seiten von y2 unten bis y1 oben. */
        Mesh post(int color, float x, float z, float y1, float y2, float top, float low, int n) {
            float[] cap = new float[3 * n];
            for (int i = 0; i < n; i++) {
                double a = i * 2 * Math.PI / n, b = (i + 1) * 2 * Math.PI / n;
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a), cb = (float) Math.cos(b), sb = (float) Math.sin(b);
                cap[3 * i] = x + ca * top;
                cap[3 * i + 1] = y1;
                cap[3 * i + 2] = z + sa * top;
                face(color, x + ca * top, y1, z + sa * top, x + cb * top, y1, z + sb * top, x + cb * low, y2, z + sb * low, x + ca * low, y2, z + sa * low);
            }
            return face(color, cap);
        }

        /** Liegender Zylinder laengs x, vorn und hinten verjuengt. */
        Mesh tube(int color, float x1, float x2, float y, float z, float r, float nose, int n) {
            float[] at = {x1, x1 + nose, x2 - nose, x2}, wide = {r * 0.35f, r, r, r * 0.35f};
            for (int k = 0; k < 3; k++) for (int i = 0; i < n; i++) {
                double a = i * 2 * Math.PI / n, b = (i + 1) * 2 * Math.PI / n;
                float ca = (float) Math.cos(a), sa = (float) Math.sin(a), cb = (float) Math.cos(b), sb = (float) Math.sin(b);
                face(color, at[k], y + ca * wide[k], z + sa * wide[k], at[k + 1], y + ca * wide[k + 1], z + sa * wide[k + 1],
                        at[k + 1], y + cb * wide[k + 1], z + sb * wide[k + 1], at[k], y + cb * wide[k], z + sb * wide[k]);
            }
            return this;
        }

        /** Rumpf: je Spant x, halbe Breite und Hoehe der Bordwand; unter Wasser rot, darueber Grau mit Teamstreifen. */
        Mesh hull(float[] x, float[] half, float[] high, float deep) {
            int n = x.length;
            for (int i = 0; i + 1 < n; i++) for (int s = -1; s <= 1; s += 2) {
                float a = half[i] * s, b = half[i + 1] * s;
                face(0xFF7A3A34, x[i], deep, a * 0.55f, x[i + 1], deep, b * 0.55f, x[i + 1], 0.1f, b * 0.9f, x[i], 0.1f, a * 0.9f);
                face(1, x[i], 0.1f, a * 0.9f, x[i + 1], 0.1f, b * 0.9f, x[i + 1], -0.35f, b * 0.94f, x[i], -0.35f, a * 0.94f);
                face(0xFF8794A0, x[i], -0.35f, a * 0.94f, x[i + 1], -0.35f, b * 0.94f, x[i + 1], high[i + 1], b, x[i], high[i], a);
            }
            for (int i = 0; i + 1 < n; i++) face(0xFFA08B6A, x[i], high[i], -half[i], x[i + 1], high[i + 1], -half[i + 1], x[i + 1], high[i + 1], half[i + 1], x[i], high[i], half[i]);
            face(0xFF7A3A34, x[0], deep, -half[0] * 0.55f, x[0], deep, half[0] * 0.55f, x[0], 0.1f, half[0] * 0.9f, x[0], 0.1f, -half[0] * 0.9f);
            face(1, x[0], 0.1f, -half[0] * 0.9f, x[0], 0.1f, half[0] * 0.9f, x[0], -0.4f, half[0] * 0.94f, x[0], -0.4f, -half[0] * 0.94f);
            face(0xFF8794A0, x[0], -0.4f, -half[0] * 0.94f, x[0], -0.4f, half[0] * 0.94f, x[0], high[0], half[0], x[0], high[0], -half[0]);
            return this;
        }

        Mesh turret(float x, float y, int way, float r, float reach) {
            box(0xFF9AA6B1, x - r * 1.2f, y - r * 0.9f, -r, x + r * 1.2f, y, r, r * 0.2f);
            for (int s = -1; s <= 1; s += 2) beam(0xFF333B44, x + way * r, y - r * 0.5f, s * r * 0.4f, x + way * reach, y - r * 0.5f - reach * 0.25f, s * r * 0.4f, 0.13f);
            return this;
        }

        /** Duenner Stab, als zwei gekreuzte Flaechen. */
        Mesh beam(int color, float x1, float y1, float z1, float x2, float y2, float z2, float r) {
            face(color, x1, y1 - r, z1, x2, y2 - r, z2, x2, y2 + r, z2, x1, y1 + r, z1);
            boolean up = Math.abs(y2 - y1) > Math.abs(x2 - x1) + Math.abs(z2 - z1);
            return up ? face(color, x1 - r, y1, z1, x2 - r, y2, z2, x2 + r, y2, z2, x1 + r, y1, z1).face(color, x1, y1, z1 - r, x2, y2, z2 - r, x2, y2, z2 + r, x1, y1, z1 + r)
                    : face(color, x1, y1, z1 - r, x2, y2, z2 - r, x2, y2, z2 + r, x1, y1, z1 + r);
        }
    }

    private static final Mesh[] SHIPS = {
            new Mesh().hull(new float[] {-6.4f, -5, -1, 3, 5.4f, 6.9f}, new float[] {1.1f, 1.6f, 1.75f, 1.55f, 0.85f, 0.05f}, new float[] {-1.1f, -1.1f, -1.1f, -1.2f, -1.4f, -1.6f}, 1.4f)
                    .box(0xFF6B7782, -2.8f, -2.1f, -1.05f, 2.4f, -1.1f, 1.05f, 0.1f).box(0xFF8794A0, -1.7f, -3.1f, -0.8f, 1.7f, -2.1f, 0.8f, 0.1f).box(0xFF5B6772, 0.2f, -4.6f, -0.55f, 1.5f, -3.1f, 0.55f, 0.08f)
                    .box(0xFFBFE6F7, 0.3f, -4.35f, -0.62f, 1.62f, -3.95f, 0.62f, 0).post(0xFF333B44, -1, 0, -4.4f, -3, 0.45f, 0.6f, 6).post(2, -1, 0, -4, -3.6f, 0.56f, 0.6f, 6)
                    .beam(0xFF333B44, 0.6f, -4.6f, 0, 0.6f, -6.4f, 0, 0.07f).beam(0xFF333B44, 0.6f, -5.7f, -0.8f, 0.6f, -5.7f, 0.8f, 0.06f),

            new Mesh().hull(new float[] {-4.1f, -3, 0, 2.2f, 3.6f, 4.5f}, new float[] {0.8f, 1.1f, 1.2f, 0.95f, 0.5f, 0.04f}, new float[] {-0.75f, -0.75f, -0.75f, -0.9f, -1.1f, -1.3f}, 1)
                    .box(0xFF6B7782, -1.6f, -1.6f, -0.75f, 1.6f, -0.75f, 0.75f, 0.1f).box(0xFF8794A0, 0.3f, -2.7f, -0.5f, 1.5f, -1.6f, 0.5f, 0.06f).box(0xFFBFE6F7, 0.4f, -2.5f, -0.56f, 1.6f, -2.15f, 0.56f, 0)
                    .post(0xFF333B44, -0.7f, 0, -2.7f, -1.5f, 0.35f, 0.45f, 6).post(2, -0.7f, 0, -2.4f, -2.1f, 0.42f, 0.44f, 6).beam(0xFF333B44, 0.5f, -2.7f, 0, 0.4f, -4.3f, 0, 0.06f)
                    .tube(0xFF4B5A3C, -2.6f, -2.1f, -1, -0.45f, 0.3f, 0.05f, 6).tube(0xFF4B5A3C, -2.6f, -2.1f, -1, 0.45f, 0.3f, 0.05f, 6)
                    .tube(0xFF4B5A3C, -3.5f, -3, -1, -0.4f, 0.3f, 0.05f, 6).tube(0xFF4B5A3C, -3.5f, -3, -1, 0.4f, 0.3f, 0.05f, 6),
            new Mesh().tube(0xFF66727D, -3.4f, 3.5f, 0.65f, 0, 0.95f, 1.1f, 8).box(1, -2.4f, -0.32f, -0.3f, 2.4f, -0.1f, 0.3f, 0.05f).box(0xFF8794A0, -0.8f, -1.35f, -0.4f, 0.9f, -0.1f, 0.4f, 0.1f)
                    .box(1, -0.72f, -1.1f, -0.42f, 0.82f, -0.75f, 0.42f, 0).beam(0xFF333B44, 0.3f, -1.3f, 0, 0.3f, -2.3f, 0, 0.07f)
                    .face(2, -3.7f, -0.2f, 0, -2.7f, 0, 0, -2.7f, 1.3f, 0, -3.7f, 1.5f, 0).face(2, -3.7f, 0.65f, -1, -2.8f, 0.65f, -0.5f, -2.8f, 0.65f, 0.5f, -3.7f, 0.65f, 1),
            new Mesh().hull(new float[] {-7, -5.5f, 0, 4, 6.4f, 7.4f}, new float[] {1.2f, 1.6f, 1.7f, 1.5f, 0.8f, 0.05f}, new float[] {-1.5f, -1.5f, -1.5f, -1.5f, -1.5f, -1.5f}, 1.4f)
                    .box(0xFF4D565F, -7.3f, -1.9f, -1.95f, 7.4f, -1.5f, 1.95f, 0).face(0xFFE8EDF1, -6.6f, -1.92f, -0.09f, 6.9f, -1.92f, -0.09f, 6.9f, -1.92f, 0.09f, -6.6f, -1.92f, 0.09f)
                    .face(1, 5.8f, -1.92f, -1.8f, 6.3f, -1.92f, -1.8f, 6.3f, -1.92f, 1.8f, 5.8f, -1.92f, 1.8f).face(1, -6.6f, -1.92f, -1.8f, -6.2f, -1.92f, -1.8f, -6.2f, -1.92f, 1.8f, -6.6f, -1.92f, 1.8f)
                    .box(0xFF6B7782, -0.6f, -3.3f, 1.25f, 1.9f, -1.9f, 1.95f, 0.05f).box(0xFF8794A0, 0.3f, -4.2f, 1.3f, 1.4f, -3.3f, 1.9f, 0.05f).box(0xFFBFE6F7, 0.35f, -4, 1.24f, 1.46f, -3.65f, 1.94f, 0)
                    .post(0xFF333B44, -0.2f, 1.6f, -4.3f, -3.2f, 0.25f, 0.32f, 6).beam(0xFF333B44, 0.9f, -4.2f, 1.6f, 0.9f, -5.8f, 1.6f, 0.06f)};

    /** Flugzeuge vom Traeger, Nase nach +x: Jaeger, Bomber, Torpedobomber, Aufklaerer. */
    private static final Mesh[] WINGS = {
            new Mesh().tube(0xFF7C8A97, -2, 2, 0, 0, 0.42f, 0.8f, 6).box(0xFF97A4B0, -0.5f, -0.04f, -2.5f, 0.7f, 0.08f, 2.5f, 0.1f).box(1, -0.4f, -0.06f, -2.5f, 0.6f, 0.1f, -1.7f, 0).box(1, -0.4f, -0.06f, 1.7f, 0.6f, 0.1f, 2.5f, 0)
                    .box(0xFF97A4B0, -1.9f, -0.05f, -0.9f, -1.4f, 0.05f, 0.9f, 0).face(1, -2, -1, 0, -1.5f, -1, 0, -1.1f, -0.2f, 0, -2, -0.2f, 0).box(0xFFBFE6F7, -0.3f, -0.75f, -0.22f, 0.6f, -0.35f, 0.22f, 0.12f),
            new Mesh().tube(0xFF6B7782, -2.9f, 2.7f, 0, 0, 0.6f, 1, 6).box(0xFF8794A0, -0.6f, -0.06f, -4, 1, 0.12f, 4, 0.1f).box(1, -0.5f, -0.08f, -4, 0.9f, 0.14f, -3, 0).box(1, -0.5f, -0.08f, 3, 0.9f, 0.14f, 4, 0)
                    .tube(0xFF4D565F, 0.2f, 1.8f, 0.05f, -1.7f, 0.32f, 0.3f, 6).tube(0xFF4D565F, 0.2f, 1.8f, 0.05f, 1.7f, 0.32f, 0.3f, 6)
                    .box(0xFF8794A0, -2.8f, -0.1f, -1.4f, -2.1f, 0.05f, 1.4f, 0).face(1, -2.9f, -1.6f, 0, -2.2f, -1.6f, 0, -1.7f, -0.3f, 0, -2.9f, -0.3f, 0).box(0xFFBFE6F7, 1.2f, -0.75f, -0.3f, 2.1f, -0.3f, 0.3f, 0.1f),
            new Mesh().tube(0xFF5E7086, -2.4f, 2.3f, 0, 0, 0.52f, 0.9f, 6).box(0xFF8794A0, -0.5f, -0.05f, -3.2f, 0.9f, 0.1f, 3.2f, 0.1f).box(1, -0.4f, -0.07f, -3.2f, 0.8f, 0.12f, -2.3f, 0).box(1, -0.4f, -0.07f, 2.3f, 0.8f, 0.12f, 3.2f, 0)
                    .box(0xFF8794A0, -2.3f, -0.08f, -1.1f, -1.7f, 0.05f, 1.1f, 0).face(1, -2.4f, -1.3f, 0, -1.8f, -1.3f, 0, -1.4f, -0.25f, 0, -2.4f, -0.25f, 0).box(0xFFBFE6F7, -0.6f, -0.85f, -0.26f, 0.9f, -0.4f, 0.26f, 0.14f),
            new Mesh().tube(0xFF7E8C74, -2.6f, 2.2f, 0, 0, 0.5f, 0.9f, 6).box(0xFF97A4B0, -0.3f, -0.75f, -3.8f, 0.8f, -0.62f, 3.8f, 0.1f).box(1, -0.2f, -0.77f, -3.8f, 0.7f, -0.6f, -2.9f, 0).box(1, -0.2f, -0.77f, 2.9f, 0.7f, -0.6f, 3.8f, 0)
                    .beam(0xFF333B44, 0.2f, 0, -0.3f, 0.2f, -0.65f, -2, 0.05f).beam(0xFF333B44, 0.2f, 0, 0.3f, 0.2f, -0.65f, 2, 0.05f)
                    .box(0xFF97A4B0, -2.5f, -0.1f, -1.2f, -1.9f, 0.03f, 1.2f, 0).face(1, -2.6f, -1.3f, 0, -2, -1.3f, 0, -1.6f, -0.25f, 0, -2.6f, -0.25f, 0).post(0xFFBFE6F7, 1, 0, -0.62f, -0.3f, 0.2f, 0.35f, 6)};

    /** Drehbare Tuerme: gross, etwas kleiner und der vom Zerstoerer. */
    private static final Mesh BIG = new Mesh().turret(0, 0, 1, 0.75f, 2.6f), MIDDLE = new Mesh().turret(0, 0, 1, 0.6f, 2.1f), LITTLE = new Mesh().turret(0, 0, 1, 0.5f, 1.7f);

    private static final Mesh HARBOR = new Mesh().box(1, -5.4f, -3.6f, -7, 0.2f, -1, -1, 0.15f).face(2, -5.4f, -3.6f, -7, -2.6f, -5, -7, -2.6f, -5, -1, -5.4f, -3.6f, -1).face(2, 0.2f, -3.6f, -7, -2.6f, -5, -7, -2.6f, -5, -1, 0.2f, -3.6f, -1)
            .face(1, -5.4f, -3.6f, -7, -2.6f, -5, -7, 0.2f, -3.6f, -7).face(1, -5.4f, -3.6f, -1, -2.6f, -5, -1, 0.2f, -3.6f, -1).face(0xFF2B333B, 0.22f, -1, -5.6f, 0.22f, -1, -2.4f, 0.22f, -2.9f, -2.4f, 0.22f, -2.9f, -5.6f)
            .post(0xFFB9C4CE, 0.5f, 2.6f, -5.6f, -1, 0.7f, 0.9f, 8).post(0xFFBFE6F7, 0.5f, 2.6f, -6.6f, -5.6f, 1.25f, 1.1f, 8).post(2, 0.5f, 2.6f, -7.2f, -6.6f, 0.4f, 1.4f, 8)
            .box(0xFF7C8A97, -5, -2.6f, 4, -1, -1, 8, 0.1f).post(0xFF59636E, 4.6f, 0, -1.9f, -1, 0.7f, 1.1f, 8).beam(0xFF333B44, 4.8f, -1.7f, 0, 7.2f, -2.6f, 0, 0.2f)
            .beam(0xFFE0A63A, 3, -1, 6.5f, 3, -7, 6.5f, 0.18f).beam(0xFFE0A63A, 1.4f, -6.6f, 6.5f, 7.4f, -7.4f, 6.5f, 0.16f);
    private static final Mesh RIG = rig();
    private static final Mesh TORPEDO = new Mesh().tube(0xFF39424B, -1.2f, 1.2f, 0, 0, 0.26f, 0.4f, 6), BARREL = new Mesh().tube(0xFF4B5A3C, -0.55f, 0.55f, 0, 0, 0.42f, 0.06f, 6),
            MINE = new Mesh().box(0xFF23292F, -0.5f, -0.5f, -0.5f, 0.5f, 0.5f, 0.5f, 0.15f).beam(0xFF23292F, 0, -0.95f, 0, 0, 0.95f, 0, 0.1f).beam(0xFF23292F, -0.95f, 0, 0, 0.95f, 0, 0, 0.1f),
            BUOY = new Mesh().post(0xFFE8574A, 0, 0, -1.6f, 0.3f, 0.1f, 0.6f, 6).post(0xFFF4F1E6, 0, 0, -1, -0.6f, 0.26f, 0.36f, 6),
            PLANE = new Mesh().tube(0xFF7C8A97, -3, 2.9f, 0, 0, 0.6f, 1.1f, 6).box(0xFF97A4B0, -0.6f, -0.05f, -4.2f, 1, 0.12f, 4.2f, 0.1f).box(0xFF97A4B0, -2.9f, -0.1f, -1.5f, -2.1f, 0.05f, 1.5f, 0).face(1, -3, -1.6f, 0, -2.2f, -1.6f, 0, -1.7f, -0.3f, 0, -2.9f, -0.3f, 0);

    private static Mesh rig() {
        Mesh m = new Mesh();
        for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) m.beam(0xFF6D7780, a * 3.8f, Sea.DEPTH / BUILT, b * 3.8f, a * 2.8f, -2.6f, b * 2.8f, 0.25f);
        for (int k = 0; k < 4; k++) for (int s = -1; s <= 1; s += 2) {
            float y = 1 + k * 4, z = y + 4;
            m.beam(0xFF5D6670, -3, y, s * 3, 3.3f, z, s * 3.3f, 0.1f).beam(0xFF5D6670, s * 3, y, 3, s * 3.3f, z, -3.3f, 0.1f);
        }
        m.box(0xFFE0A63A, -4.3f, -3, -4.3f, 4.3f, -2.4f, 4.3f, 0).box(0xFF8794A0, -3.7f, -4.8f, -3.4f, -0.8f, -3, 0.4f, 0.1f);
        for (int a = -1; a <= 1; a += 2) for (int b = -1; b <= 1; b += 2) m.beam(0xFF4A545D, 1.8f + a * 1.4f, -3, 1.5f + b * 1.4f, 1.8f, -8.4f, 1.5f, 0.1f);
        for (int k = 0; k < 3; k++) {
            float r = 1.15f - k * 0.35f, y = -4.2f - k * 1.4f;
            m.beam(0xFF4A545D, 1.8f - r, y, 1.5f - r, 1.8f + r, y, 1.5f + r, 0.07f).beam(0xFF4A545D, 1.8f - r, y, 1.5f + r, 1.8f + r, y, 1.5f - r, 0.07f);
        }
        return m;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Figures figures;
    private final float dp;

    // Kamera
    private int width, height, skyLow, seaFar, seaNear, deepColor;
    float cx, cy = -8, cz, yaw, pitch = 0.2f, focal;
    private float cosYaw = 1, sinYaw, cosPitch = 1, sinPitch;
    private boolean fresh = true;
    private Sea w;
    private static final float HUGE = SeaView.HUGE, BUILT = SeaView.BUILT;

    // Zwischenspeicher eines Koerpers
    private final float[][] outX = new float[MOST][10], outY = new float[MOST][10];
    private final int[] outN = new int[MOST], outColor = new int[MOST];
    private final long[] order = new long[MOST];
    private int faces, clear = 255; // clear: Deckkraft, damit Nahes die Sicht aufs eigene Schiff nicht versperrt
    private final float[] vx = new float[12], vy = new float[12], vd = new float[12];
    /** Ergebnis von at: Bildpunkt und Entfernung. */
    float sx, sy, depth;

    private final Mesh[][] land = new Mesh[4][];
    private int[] landTheme;

    // Teilchen: Ort, Bewegung, Restzeit, Schwere (negativ: Rauch, 0: Luftblase)
    private final float[][] bits = new float[BITS][8];
    private final int[] bitColor = new int[BITS];
    private int nextBit;

    SeaScene(Figures figures, float dp) {
        this.figures = figures;
        this.dp = dp;
    }

    void reset() {
        fresh = true;
        for (float[] b : bits) b[6] = 0;
    }

    // ---- Abbildung ----

    boolean under() { return cy > 0; }

    /** Rechnet einen Ort in einen Bildpunkt um; false, wenn er hinter der Kamera liegt. */
    boolean at(float wx, float wy, float wz) {
        float dx = wx - cx, dy = wy - cy, dz = wz - cz, ahead = dx * cosYaw + dz * sinYaw, side = dz * cosYaw - dx * sinYaw;
        depth = ahead * cosPitch + dy * sinPitch;
        if (depth < NEAR) return false;
        sx = width / 2f + side / depth * focal;
        sy = height / 2f + (dy * cosPitch - ahead * sinPitch) / depth * focal;
        return true;
    }

    /** Welche Stelle auf der Wasseroberflaeche liegt unter diesem Bildpunkt? null: Himmel. */
    float[] sea(float px, float py) {
        float side = (px - width / 2f) / focal, down = (py - height / 2f) / focal, fall = down * cosPitch + sinPitch, ahead = cosPitch - down * sinPitch;
        if (fall < 0.004f || cy >= 0) return null;
        float k = -cy / fall;
        return new float[] {cx + (ahead * cosYaw - side * sinYaw) * k, cz + (ahead * sinYaw + side * cosYaw) * k};
    }

    private static int mix(int a, int b, float t) {
        t = Math.max(0, Math.min(1, t));
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 0xFF) * (1 - t) + (b >> shift & 0xFF) * t);
        return out;
    }

    /** Dunst: in der Ferne verschwimmt alles, unter Wasser schon bald. */
    private int haze(int color, float far, float wy) {
        if (under()) return mix(color, mix(seaNear, deepColor, 0.35f), 1 - (float) Math.exp(-far / 80));
        if (wy > 0.4f) color = mix(color, seaNear, Math.min(0.88f, 0.4f + wy * 0.07f)); // durchs Wasser hindurch
        return mix(color, skyLow, Math.min(0.55f, far / 900));
    }

    /** Merkt die Flaechen eines Koerpers vor, gedreht um angle; side bestimmt die Teamfarben. */
    private void add(Mesh m, float ox, float oy, float oz, float angle, float roll, float scale, int side) {
        float cos = (float) Math.cos(angle) * scale, sin = (float) Math.sin(angle) * scale;
        for (int f = 0; f < m.faces.size() && faces < MOST; f++) {
            float[] p = m.faces.get(f);
            int n = p.length / 3;
            float ax = 0, ay = 0, az = 0, mean = 0, low = -1e9f, wx0 = 0, wy0 = 0, wz0 = 0, wx1 = 0, wy1 = 0, wz1 = 0, nx = 0, ny = 0, nz = 0;
            boolean front = false;
            for (int i = 0; i < n; i++) {
                float px = p[3 * i], py = p[3 * i + 1] * scale + p[3 * i + 2] * roll, pz = p[3 * i + 2];
                float wx = ox + px * cos - pz * sin, wy = oy + py, wz = oz + px * sin + pz * cos;
                if (i == 0) {
                    wx0 = wx;
                    wy0 = wy;
                    wz0 = wz;
                } else {
                    ax = wx - wx0;
                    ay = wy - wy0;
                    az = wz - wz0;
                    if (i > 1 && nx * nx + ny * ny + nz * nz < 1e-5f) {
                        nx = wy1 * az - wz1 * ay;
                        ny = wz1 * ax - wx1 * az;
                        nz = wx1 * ay - wy1 * ax;
                    }
                    wx1 = ax;
                    wy1 = ay;
                    wz1 = az;
                }
                float dx = wx - cx, dy = wy - cy, dz = wz - cz, ahead = dx * cosYaw + dz * sinYaw;
                vd[i] = ahead * cosPitch + dy * sinPitch;
                vx[i] = dz * cosYaw - dx * sinYaw;
                vy[i] = dy * cosPitch - ahead * sinPitch;
                mean += vd[i];
                low = Math.max(low, wy);
                front |= vd[i] > NEAR;
            }
            if (!front) continue;
            int out = 0;
            float[] tx = outX[faces], ty = outY[faces];
            for (int i = 0; i < n; i++) { // an der nahen Ebene abschneiden
                int k = (i + 1) % n;
                if (vd[i] > NEAR && out < 10) {
                    tx[out] = width / 2f + vx[i] / vd[i] * focal;
                    ty[out++] = height / 2f + vy[i] / vd[i] * focal;
                }
                if (vd[i] > NEAR != vd[k] > NEAR && out < 10) {
                    float t = (NEAR - vd[i]) / (vd[k] - vd[i]);
                    tx[out] = width / 2f + (vx[i] + (vx[k] - vx[i]) * t) / NEAR * focal;
                    ty[out++] = height / 2f + (vy[i] + (vy[k] - vy[i]) * t) / NEAR * focal;
                }
            }
            if (out < 3) continue;
            float left = 1e9f, right = -1e9f;
            for (int i = 0; i < out; i++) {
                left = Math.min(left, tx[i]);
                right = Math.max(right, tx[i]);
            }
            if (right < 0 || left > width) continue;
            mean /= n;
            int color = m.colors.get(f);
            if (color == 1 || color == 2) color = side < 0 ? 0xFFB9C4CE : color == 1 ? SeaView.PAINT[side] : SeaView.DARK[side];
            float size = (float) Math.sqrt(nx * nx + ny * ny + nz * nz) + 1e-6f, up = Math.abs(ny) / size, sun = Math.abs(nx * 0.55f + nz * 0.83f) / size; // Licht von oben und schraeg vorn
            color = mix(0xFF0E141A, color, 0.62f + 0.38f * Math.max(up, sun * 0.8f));
            outColor[faces] = haze(color, mean, wy0) & 0xFFFFFF | clear << 24;
            outN[faces] = out;
            order[faces] = (long) (Math.max(0, 5000 - mean) * 256) << 20 | faces;
            faces++;
        }
    }

    /** Malt alles Vorgemerkte von hinten nach vorn. */
    private void flush(Canvas c) {
        Arrays.sort(order, 0, faces);
        paint.setStyle(Paint.Style.FILL);
        for (int k = 0; k < faces; k++) {
            int f = (int) (order[k] & 0xFFFFF);
            path.rewind();
            path.moveTo(outX[f][0], outY[f][0]);
            for (int i = 1; i < outN[f]; i++) path.lineTo(outX[f][i], outY[f][i]);
            path.close();
            paint.setColor(outColor[f]);
            c.drawPath(path, paint);
        }
        faces = 0;
    }

    private void stroke(int color, float width) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(width);
        paint.setColor(color);
    }

    // ---- Bild ----

    /** Kamera hinter diese Stelle setzen: Blickrichtung heading, back Abstand, up Hoehe ueber dem Ziel. */
    void follow(float x, float y, float z, float heading, float back, float up, float passed, int width, int height) {
        this.width = width;
        this.height = height;
        focal = height * 0.95f;
        float ease = fresh ? 1 : 1 - (float) Math.exp(-passed * 5);
        yaw = fresh ? heading : Sea.turn(yaw + Sea.turn(heading - yaw) * ease);
        float want = y > 3 ? Math.max(1.2f, y - 6) : -up; // getaucht folgt sie unter Wasser
        cy += (want - cy) * (fresh ? 1 : 1 - (float) Math.exp(-passed * 2.2f));
        cosYaw = (float) Math.cos(yaw);
        sinYaw = (float) Math.sin(yaw);
        cx = x - cosYaw * back;
        cz = z - sinYaw * back;
        float target = (y - cy + (y > 3 ? 0 : -1)) / (back + 26);
        pitch = (float) Math.atan(target);
        cosPitch = (float) Math.cos(pitch);
        sinPitch = (float) Math.sin(pitch);
        fresh = false;
    }

    /** Alles ausser den Anzeigen. x, y, z, a: geglaettete Lage der Schiffe. */
    void draw(Canvas c, Sea w, int team, float[] x, float[] y, float[] z, float[] a, Flyer[] air, int[] theme, float since, float passed, long now) {
        if (this.w == null || this.w.width() != w.width()) landTheme = null;
        this.w = w;
        skyLow = theme[1];
        seaFar = mix(theme[2], theme[1], 0.35f);
        seaNear = mix(theme[2], theme[3], 0.3f);
        deepColor = theme[3];
        float horizon = height / 2f - (float) Math.tan(pitch) * focal;
        if (under()) drawDeep(c, theme, horizon, now);
        else drawSurface(c, w, theme, horizon, now);
        for (int side = 0; side < 2; side++) drawLand(c, side, theme);
        for (Sea.Torpedo t : w.torpedoes) if (w.spies(team, t)) trail(c, t); // Blasenspur zuerst, sie liegt auf dem Wasser
        for (int s = 0; s < Game.SLOTS; s++) if (shown(w, team, s) && y[s] < 0.6f && !under()) wake(c, w.ships[s], x[s], z[s], a[s]);

        // Koerper nach Entfernung; nur die Flaechen je Koerper werden untereinander sortiert
        int n = 0;
        int[] what = new int[90];
        float[] far = new float[90];
        for (int s = 0; s < Game.SLOTS; s++) if (shown(w, team, s)) n = put(what, far, n, s, x[s], z[s]);
        if (!w.hunt()) for (int i = 0; i < 2; i++) n = put(what, far, n, 10 + i, w.home(i), 0);
        for (int i = 0; i < Sea.RIGS; i++) n = put(what, far, n, 20 + i, w.rig(i), w.rigZ(i));
        for (int i = 0; i < w.torpedoes.size(); i++) if (w.spies(team, w.torpedoes.get(i))) n = put(what, far, n, 100 + i, w.torpedoes.get(i).x, w.torpedoes.get(i).z);
        for (int i = 0; i < w.charges.size() && n < 80; i++) n = put(what, far, n, 200 + i, w.charges.get(i).x, w.charges.get(i).z);
        for (int i = 0; i < w.mines.size() && n < 80; i++) n = put(what, far, n, 400 + i, w.mines.get(i).x, w.mines.get(i).z);
        for (int i = 0; i < w.planes.size() && n < 80; i++) n = put(what, far, n, 500 + i, w.planes.get(i).x, w.planes.get(i).z);
        for (int i = 0; i < w.missiles.size() && n < 80; i++) n = put(what, far, n, 700 + i, w.missiles.get(i).x, w.missiles.get(i).z);
        for (int s = 0; s < Game.SLOTS; s++) if (air[s] != null) n = put(what, far, n, 800 + s, air[s].x, air[s].z);
        for (int i = 0; i < 2 * (int) (w.width() / 40) && n < 88; i++) { // Bojen an den Seiten des Seegebiets
            float bx = (i / 2 + 0.5f) * 40, bz = (Sea.SPAN + 3) * (i % 2 == 0 ? 1 : -1);
            if (Math.hypot(bx - cx, bz - cz) < 170) n = put(what, far, n, 600 + i, bx, bz);
        }
        for (int i = 0; i < n; i++) {
            int k = what[i];
            if (k < 10) ship(c, w, k, x[k], y[k], z[k], a[k], now);
            else if (k < 20) {
                int side = k - 10;
                clear = far[i] < 56 && !under() ? 70 : 255;
                if (w.base[side] > 0) add(HARBOR, w.home(side), 0, 0, side == 0 ? 0 : (float) Math.PI, 0, BUILT, side);
                else ruin(side);
                flush(c);
                clear = 255;
                harbor(c, w, side, now);
            } else if (k < 30) {
                int r = k - 20;
                clear = far[i] < 66 && !under() ? 70 : 255;
                add(RIG, w.rig(r), 0, w.rigZ(r), 0.5f, 0, BUILT, w.holder[r]);
                flush(c);
                clear = 255;
                flag(c, w, r, now);
            } else if (k < 200) {
                Sea.Torpedo t = w.torpedoes.get(k - 100);
                add(TORPEDO, t.x + (float) Math.cos(t.angle) * w.pace() * since, t.y, t.z + (float) Math.sin(t.angle) * w.pace() * since, t.angle, 0, t.light ? 1.1f : t.sub || t.heavy ? 1.9f : 1.4f, t.side);
                flush(c);
            } else if (k < 300) {
                Sea.Charge b = w.charges.get(k - 200);
                add(BARREL, b.x, b.y, b.z, b.y + b.x, 0, 1.8f, b.side);
                flush(c);
            } else if (k < 500) {
                Sea.Mine b = w.mines.get(k - 400);
                add(MINE, b.x, 0.3f + 0.1f * (float) Math.sin(now / 500.0 + b.x), b.z, b.x, 0, 2, b.side);
                flush(c);
            } else if (k >= 800) wing(c, w, air[k - 800]);
            else if (k >= 700) {
                Sea.Missile b = w.missiles.get(k - 700);
                add(TORPEDO, b.x + (float) Math.cos(b.angle) * Sea.SOAR * since, b.y, b.z + (float) Math.sin(b.angle) * Sea.SOAR * since, b.angle, 0, 2, b.side);
                flush(c);
                smoke(b.x - (float) Math.cos(b.angle) * 3, b.y, b.z - (float) Math.sin(b.angle) * 3, Math.random() < 0.3 ? 0xD0FFB04A : 0xA0F2EFE8, 0.9f);
            } else if (k < 600) {
                Sea.Plane b = w.planes.get(k - 500);
                add(PLANE, b.x + Sea.ahead(b.side) * 0.7f * since, -15, b.z, b.side == 0 ? 0 : (float) Math.PI, 0, 2, b.side);
                flush(c);
            } else {
                int b = k - 600;
                add(BUOY, (b / 2 + 0.5f) * 40, 0.12f * (float) Math.sin(now / 600.0 + b), (Sea.SPAN + 3) * (b % 2 == 0 ? 1 : -1), 0, 0, 2, -1);
                flush(c);
            }
        }
        flak(c, w, air, now);
        for (Sea.Shell b : w.shells) {
            float bx = b.x + b.vx * since, by = b.y + b.vy * since, bz = b.z + b.vz * since;
            if (!at(b.x - b.vx * 3, b.y - b.vy * 3, b.z - b.vz * 3)) continue;
            float tx = sx, ty = sy;
            if (!at(bx, by, bz)) continue;
            float r = Math.max(1.5f * dp, focal / depth * (b.kind == Sea.Shell.BOMB ? 0.65f : b.kind == Sea.Shell.BIG ? 0.5f : 0.35f));
            stroke(0x70FFF1C0, r);
            c.drawLine(sx, sy, tx, ty, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF23292F);
            c.drawCircle(sx, sy, r, paint);
            paint.setColor(SeaView.LIGHT[b.side]);
            c.drawCircle(sx, sy, r * 0.5f, paint);
        }
        effects(c, w, since, passed);
        for (Sea.Fog f : w.fogs) fog(c, f, now);
    }

    private static boolean shown(Sea w, int team, int s) { return w.ships[s] != null && w.ships[s].afloat() && w.sees(team, s); }

    private int put(int[] what, float[] far, int n, int k, float x, float z) {
        float d = (float) Math.hypot(x - cx, z - cz);
        if ((x - cx) * cosYaw + (z - cz) * sinYaw < -30) return n; // hinter der Kamera
        int i = n;
        for (; i > 0 && far[i - 1] < d; i--) {
            far[i] = far[i - 1];
            what[i] = what[i - 1];
        }
        far[i] = d;
        what[i] = k;
        return n + 1;
    }

    private void drawSurface(Canvas c, Sea w, int[] theme, float horizon, long now) {
        int bands = 22, kind = w.number % 3;
        paint.setStyle(Paint.Style.FILL);
        float high = Math.max(1, horizon);
        for (int i = 0; i < bands; i++) {
            paint.setColor(mix(theme[0], theme[1], i / (bands - 1f)));
            c.drawRect(0, high * i / bands, width, high * (i + 1) / bands + 1, paint);
        }
        for (int i = 0; i < 16; i++) { // Sonne, Wolken und ferne Inseln haengen an der Himmelsrichtung
            float away = Sea.turn(i * 0.41 + (i % 3) * 0.13 - yaw + now / 400000.0 * (i > 0 ? 1 : 0));
            if (Math.abs(away) > 1.3f) continue;
            float px = width / 2f + (float) Math.tan(away) * focal;
            if (i == 0) {
                paint.setColor(kind == 2 ? 0xFFF4F1D8 : kind == 1 ? 0xFFFFE2A0 : 0xFFFFF6C8);
                c.drawCircle(px, horizon - focal * 0.2f, focal * 0.06f, paint);
            } else cloud(c, px, horizon - focal * (0.13f + i * 7 % 5 * 0.05f), focal * (0.05f + i % 3 * 0.02f), kind == 2 ? 0x30B9C4EA : 0xA0FFFFFF);
        }
        for (int i = 0; i < 9; i++) {
            float away = Sea.turn(i * 0.7 + (i * i % 4) * 0.15 - yaw);
            if (Math.abs(away) > 1.3f) continue;
            float px = width / 2f + (float) Math.tan(away) * focal, r = focal * (0.13f + i % 3 * 0.05f);
            paint.setColor(theme[6]);
            path.rewind();
            path.moveTo(px - r * 1.5f, horizon + 1);
            path.cubicTo(px - r * 0.6f, horizon - r * 0.1f, px - r * 0.5f, horizon - r * 0.3f, px, horizon - r * 0.26f);
            path.cubicTo(px + r * 0.4f, horizon - r * 0.22f, px + r * 0.6f, horizon - r * 0.05f, px + r * 1.4f, horizon + 1);
            path.close();
            c.drawPath(path, paint);
        }
        for (int i = 0; i < bands; i++) {
            float t = i / (bands - 1f), from = horizon + (height - horizon) * (float) Math.pow(i / (float) bands, 1.6), to = horizon + (height - horizon) * (float) Math.pow((i + 1) / (float) bands, 1.6);
            paint.setColor(mix(seaFar, seaNear, (float) Math.sqrt(t)));
            c.drawRect(0, from, width, to + 1, paint);
        }
        ripples(c, 0, 0xFFFFFF, 80, 10, now);
    }

    /** Kurze Wellenkaemme auf einem Raster rund um die Kamera; sie zeigen auch, wie schnell man faehrt. */
    private void ripples(Canvas c, float level, int color, int strength, float cell, long now) {
        int gx = Math.round(cx / cell), gz = Math.round(cz / cell), reach = 14;
        for (int i = -reach; i <= reach; i++) for (int k = -reach; k <= reach; k++) {
            int ix = gx + i, iz = gz + k, hash = ix * 73856093 ^ iz * 19349663;
            float wx = (ix + (hash >>> 8 & 255) / 255f) * cell, wz = (iz + (hash >>> 16 & 255) / 255f) * cell;
            if (level == 0 && (wx < Sea.HOME + 8 || wx > w.width() - Sea.HOME - 8)) continue;
            double beat = now / 900.0 + (hash & 63);
            float wave = (float) Math.sin(beat);
            if (wave < -0.2f || !at(wx, level, wz) || depth > cell * reach || sx < -60 || sx > width + 60) continue;
            float x1 = sx, y1 = sy, d = depth, half = focal / d * (1.2f + (hash & 3) * 0.4f);
            stroke(Math.round(strength * (wave + 0.2f) / 1.2f * (1 - d / (cell * reach))) << 24 | color, Math.max(1, focal / d * 0.09f));
            path.rewind();
            path.moveTo(x1 - half, y1);
            path.cubicTo(x1 - half * 0.4f, y1 - half * 0.22f, x1 + half * 0.4f, y1 - half * 0.22f, x1 + half, y1);
            c.drawPath(path, paint);
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Unter Wasser: helle Decke, dunkler Grund. */
    private void drawDeep(Canvas c, int[] theme, float horizon, long now) {
        int bands = 26, fog = mix(seaNear, deepColor, 0.35f);
        paint.setStyle(Paint.Style.FILL);
        horizon = Math.max(1, Math.min(height - 1, horizon));
        for (int i = 0; i < bands; i++) {
            float t = i / (float) bands;
            paint.setColor(mix(mix(theme[2], 0xFFFFFFFF, 0.25f), fog, (float) Math.sqrt(t)));
            c.drawRect(0, horizon * t, width, horizon * (t + 1f / bands) + 1, paint);
            paint.setColor(mix(fog, mix(theme[5], deepColor, 0.45f), t));
            c.drawRect(0, horizon + (height - horizon) * t, width, horizon + (height - horizon) * (t + 1f / bands) + 1, paint);
        }
        ripples(c, 0, 0xFFFFFF, 120, 8, now);
        float cell = 15;
        int gx = Math.round(cx / cell), gz = Math.round(cz / cell);
        for (int i = -7; i <= 7; i++) for (int k = -7; k <= 7; k++) { // Steine und Tang am Grund
            int ix = gx + i, iz = gz + k, hash = ix * 73856093 ^ iz * 19349663;
            float wx = (ix + (hash >>> 8 & 255) / 255f) * cell, wz = (iz + (hash >>> 16 & 255) / 255f) * cell;
            if (!at(wx, Sea.DEPTH, wz) || depth > 105) continue;
            float u = focal / depth * 1.5f, px = sx, py = sy, d = depth;
            if ((hash & 3) == 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(haze(mix(theme[5], 0xFF20262C, 0.3f), d, 1));
                c.drawOval(px - u * 1.2f, py - u * 0.8f, px + u * 1.2f, py + u * 0.4f, paint);
            } else {
                stroke(haze(0xFF3E8E5A, d, 1), Math.max(1, u * 0.2f));
                float sway = (float) Math.sin(now / 700.0 + hash % 9) * 0.5f * u;
                for (int b = -1; b <= 1; b++) c.drawLine(px + b * u * 0.4f, py, px + b * u * 0.6f + sway, py - u * (1.6f + (hash >> 5 & 3) * 0.4f), paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
    }

    /** Kuestenstreifen mit Boeschung und Huegeln. */
    private void drawLand(Canvas c, int side, int[] theme) {
        int way = Sea.ahead(side);
        float edge = w.home(side) + way * 11;
        if (Math.abs(edge - cx) > 420) return;
        int at = side + (under() ? 2 : 0);
        if (landTheme != theme) {
            landTheme = theme;
            Arrays.fill(land, null);
        }
        if (land[at] == null) land[at] = coast(side, way, edge, theme);
        for (Mesh m : land[at]) {
            add(m, 0, 0, 0, 0, 0, 1, side);
            flush(c);
        }
    }

    /** Strand, Huegel und Kai, in dieser Reihenfolge gemalt. */
    private Mesh[] coast(int side, int way, float edge, int[] theme) {
        Mesh m = new Mesh();
        for (int i = -8; i < 8; i++) {
            float z1 = i * 32, z2 = z1 + 32;
            m.face(theme[4], edge, -0.9f, z1, edge, -0.9f, z2, edge - way * 90, -1.2f, z2, edge - way * 90, -1.2f, z1);
            m.face(mix(theme[4], 0xFF3B3226, 0.3f), edge, -0.9f, z1, edge, -0.9f, z2, edge + way * 1.5f, 0.2f, z2, edge + way * 1.5f, 0.2f, z1);
            if (under()) m.face(mix(theme[4], 0xFF3B3226, 0.45f), edge + way * 1.5f, 0.2f, z1, edge + way * 1.5f, 0.2f, z2, edge + way * 13, Sea.DEPTH, z2, edge + way * 13, Sea.DEPTH, z1);
        }
        if (under()) return new Mesh[] {m};
        Mesh hills = new Mesh();
        for (int i = -5; i <= 5; i++) if (i != 0) hills.post(mix(0xFF5E8F4A, theme[4], i % 2 == 0 ? 0.15f : 0.35f), w.home(side) - way * (26 + i * i % 3 * 9), i * 42, -9 - (i * i % 4) * 4, -1, 3, 22, 7);
        if (w.hunt()) return new Mesh[] {m, hills};
        return new Mesh[] {m, hills, new Mesh().box(0xFF6B747D, w.home(side) - 11, -1.05f, -14.5f, w.home(side) + 11, 0.3f, 14.5f, 0)};
    }

    private void ruin(int side) {
        Mesh m = new Mesh();
        for (int i = 0; i < 9; i++) m.post(i % 2 == 0 ? 0xFF4A4F57 : 0xFF5D4A45, (i * 7 % 11) - 5, (i * 5 % 13) - 6, -1.6f - i * 29 % 13 / 8f, -1, 0.2f, 1.6f, 4);
        add(m, w.home(side), 0, 0, 0, 0, BUILT, side);
        if (Math.random() < 0.4) smoke(w.home(side) + (float) Math.random() * 8 - 4, -3, (float) Math.random() * 10 - 5, 0x90404349, 2);
    }

    private void harbor(Canvas c, Sea w, int side, long now) {
        if (w.base[side] == 0) return;
        float hurt = 1 - w.base[side] / (float) w.full, way = Sea.ahead(side);
        if (hurt > 0.45f && Math.random() < 0.3 * hurt) smoke(w.home(side) - way * 2.5f, -5, -way * 4, 0x80404349, 1.8f);
        pennant(c, w.home(side) + way * 0.75f, -10.8f, way * 3.9f, 4, SeaView.PAINT[side], now);
        if (!at(w.home(side), -17, 0) || under()) return;
        float half = Math.max(24 * dp, Math.min(70 * dp, focal / depth * 7)), bar = Math.max(3 * dp, Math.min(6 * dp, focal / depth * 0.4f)); // dicht davor deckte er sonst das halbe Bild zu
        rect(c, 0xA014181C, sx - half - 1.5f * dp, sy - bar - 1.5f * dp, sx + half + 1.5f * dp, sy + bar + 1.5f * dp);
        rect(c, SeaView.PAINT[side], sx - half, sy - bar, sx - half + 2 * half * w.base[side] / w.full, sy + bar);
    }

    private void rect(Canvas c, int color, float x1, float y1, float x2, float y2) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        c.drawRect(x1, y1, x2, y2, paint);
    }

    /** Fahne an einem Mast von high Laenge. */
    private void pennant(Canvas c, float wx, float wy, float wz, float high, int color, long now) {
        if (!at(wx, wy, wz)) return;
        float bx = sx, by = sy, d = depth;
        if (!at(wx, wy - high, wz)) return;
        float u = focal / depth;
        stroke(0xFFDCE4EA, Math.max(1, u * 0.1f));
        c.drawLine(bx, by, sx, sy, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(haze(color, d, -1));
        path.rewind();
        path.moveTo(sx, sy);
        path.lineTo(sx + u * 1.9f, sy + u * (0.45f + 0.18f * (float) Math.sin(now / 200.0 + wx)));
        path.lineTo(sx, sy + u * 1.1f);
        path.close();
        c.drawPath(path, paint);
    }

    private void flag(Canvas c, Sea w, int r, long now) {
        if (under()) return;
        float rx = w.rig(r), rz = w.rigZ(r);
        pennant(c, rx - 3.6f, -7.2f, rz - 2.7f, 4, w.holder[r] < 0 ? 0xFFB9C4CE : SeaView.PAINT[w.holder[r]], now);
        int part = w.seized[r];
        if (part == 0 || Math.abs(part) == Sea.SEIZE || !at(rx, -15, rz)) return;
        float half = Math.max(16 * dp, focal / depth * 4.5f), bar = Math.max(2.5f * dp, focal / depth * 0.3f);
        rect(c, 0xA014181C, sx - half, sy - bar, sx + half, sy + bar);
        rect(c, SeaView.PAINT[part < 0 ? 0 : 1], sx - half, sy - bar, sx - half + 2 * half * Math.abs(part) / Sea.SEIZE, sy + bar);
    }

    private void ship(Canvas c, Sea w, int s, float x, float y, float z, float a, long now) {
        Sea.Ship p = w.ships[s];
        float bob = y < 0.6f ? (float) Math.sin(now / 620.0 + s * 2) * 0.13f : 0, roll = y < 0.6f ? (float) Math.sin(now / 900.0 + s) * (p.type == Sea.BATTLESHIP ? 0.02f : 0.045f) : 0;
        if (p.safe > 0 && now / 80 % 2 == 0) return;
        float big = p.big() ? HUGE : 1;
        add(SHIPS[p.type], x, y + bob, z, a, roll, big, p.side);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        if (p.type == Sea.BATTLESHIP) {
            add(BIG, x + cos * 4.4f * big, y + bob - 1.25f * big, z + sin * 4.4f * big, a + p.fore, 0, big, p.side);
            add(BIG, x + cos * 2.6f * big, y + bob - 2.1f * big, z + sin * 2.6f * big, a + p.fore, 0, 0.9f * big, p.side);
            add(MIDDLE, x - cos * 4.3f * big, y + bob - 1.1f * big, z - sin * 4.3f * big, a + (float) Math.PI + p.rear, 0, big, p.side);
        } else if (p.type == Sea.DESTROYER) add(LITTLE, x + cos * 2.5f, y + bob - 0.95f, z + sin * 2.5f, a + p.fore, 0, 1, p.side);
        else if (p.type == Sea.SUB) add(LITTLE, x + cos * 1.8f, y + bob - 0.2f, z + sin * 1.8f, a + p.fore, 0, 0.55f, p.side); // Deckgeschuetz
        flush(c);
        // Kapitaen auf der Bruecke; getaucht hinter dem Bullauge am Bug
        boolean dived = p.type == Sea.SUB && y > 0.6f;
        float fx = p.big() ? 1.45f : p.type == Sea.DESTROYER ? 0.9f : 0, fy = p.type == Sea.BATTLESHIP ? -8.7f : p.type == Sea.CARRIER ? -7.9f : p.type == Sea.DESTROYER ? -3.15f : dived ? -0.75f : -1.7f;
        float aside = p.type == Sea.CARRIER ? 2.7f : 0; // die Insel steht rechts auf dem Deck
        if (!w.piloting(s) && at(x + cos * fx - sin * aside, y + bob + fy, z + sin * fx + cos * aside) && depth < 170) {
            float r = focal / depth * (p.type == Sea.SUB ? 0.7f : p.type == Sea.DESTROYER ? 0.9f : 1.15f), px = sx, py = sy;
            int dir = Math.sin(Sea.turn(a - yaw)) >= 0 ? World.RIGHT : World.LEFT;
            if (dived) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(haze(0xFFBFE6F7, depth, y));
                c.drawCircle(px, py, r * 1.3f, paint);
            }
            figures.figure(c, s, px, py, r, dir, 0, p.gloomy());
            if (p.talent != 0) figures.outfit(c, p.talent, px, py, r, dir, now);
            if (p.crown) figures.crown(c, px, py, r);
        }
        if (p.armor > 0 && at(x, y - 0.8f, z)) {
            float u = focal / depth;
            stroke(0xB0DCE4EA, Math.max(2, 0.2f * u));
            c.drawOval(sx - (p.half() + 1) * u, sy - 0.6f * p.half() * u, sx + (p.half() + 1) * u, sy + 0.5f * p.half() * u, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        // Rauch, Bugwelle, Blasen
        if (Math.random() < 0.35 && y < 1 && p.type != Sea.SUB && Math.abs(p.v) > 0.03f) smoke(x - cos * (p.big() ? 1.7f : 0.7f), p.big() ? -8 : -3, z - sin * (p.big() ? 1.7f : 0.7f), 0x38606870, 0.8f);
        if (p.hp * 2 <= Sea.HULL[p.type] && y < 1 && Math.random() < 0.3) smoke(x + (float) Math.random() * 2 - 1, -2, z, p.hp * 4 <= Sea.HULL[p.type] ? 0xA0303238 : 0x70808790, 1.3f);
        if (y < 0.6f && Math.abs(p.v) > 0.05f && Math.random() < 0.5) for (int k = -1; k <= 1; k += 2)
            bit(x + cos * p.half() * 0.9f, -0.1f, z + sin * p.half() * 0.9f, -sin * k * 3, -2.4f, cos * k * 3, 0.45f, 12, 0xD0FFFFFF);
        if (p.under() && Math.random() < 0.15) bit(x - cos * 3.4f, y, z - sin * 3.4f, 0, -1.6f, 0, 1.4f, 0, 0xA0DDF3FF);
    }

    /** Schaumspur hinter einem Schiff. */
    /** Flugzeug mit Schatten auf dem Wasser, Leuchtspur und dem, was noch darunter haengt. */
    private void wing(Canvas c, Sea w, Flyer f) {
        float cos = f.cos(), sin = f.sin();
        if (!under() && at(f.x, 0, f.z)) {
            float u = focal / depth * 2.4f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x30000000);
            c.drawOval(sx - u, sy - u * 0.25f, sx + u, sy + u * 0.25f, paint);
        }
        if (f.safe > 0 && f.mode == Flyer.FREE && f.safe / 3 % 2 == 0) return;
        add(WINGS[f.kind], f.x, f.y, f.z, f.angle, f.bank * 0.55f, 1.25f, f.side);
        if (f.kind == Flyer.TORPEDO && f.load > 0) add(TORPEDO, f.x, f.y + 0.9f, f.z, f.angle, 0, 1.1f, f.side);
        flush(c);
        if (f.burst > 0) for (int k = -1; k <= 1; k += 2) line(c, f.x - sin * k * 1.2f + cos * 2, f.y, f.z + cos * k * 1.2f + sin * 2, f.x + cos * 26, f.y + 0.5f, f.z + sin * 26, 0xD0FFE27A, 0.12f);
        if (f.hp * 2 <= Flyer.HULL[f.kind] && Math.random() < 0.5) smoke(f.x - cos * 2, f.y, f.z - sin * 2, 0x90303238, 0.9f);
    }

    /** Leuchtspur der leichten Geschuetze: nur zum Ansehen, ob sie treffen, entscheiden die Regeln. */
    private void flak(Canvas c, Sea w, Flyer[] air, long now) {
        if (!w.air() || under()) return;
        for (int from = 0; from < Game.SLOTS + 2; from++) for (int s = 0; s < Game.SLOTS; s++) {
            if (air[s] == null || w.flyers[s] == null || w.flyers[s].safe > 0 || !w.flak(from, w.flyers[s])) continue;
            Sea.Ship p = from < Game.SLOTS ? w.ships[from] : null;
            float ox = p == null ? w.home(from - Game.SLOTS) : p.x, oz = p == null ? 0 : p.z, oy = p == null ? -4 : p.big() ? -5 : p.type == Sea.SUB ? -1.5f : -2.5f;
            for (int i = 0; i < 2; i++) {
                float t = (now / 420f + from * 0.37f + i * 0.5f) % 1, e = Math.min(1, t + 0.09f), off = (float) Math.sin(now / 420 + from * 5 + i * 3) * 1.6f;
                line(c, ox + (air[s].x + off - ox) * t, oy + (air[s].y + off - oy) * t, oz + (air[s].z - off - oz) * t, ox + (air[s].x + off - ox) * e, oy + (air[s].y + off - oy) * e, oz + (air[s].z - off - oz) * e, 0xE0FFD45A, 0.16f);
            }
            break;
        }
    }

    private void line(Canvas c, float x1, float y1, float z1, float x2, float y2, float z2, int color, float thick) {
        if (!at(x1, y1, z1)) return;
        float ax = sx, ay = sy;
        if (!at(x2, y2, z2)) return;
        stroke(color, Math.max(1.2f * dp, focal / depth * thick));
        c.drawLine(ax, ay, sx, sy, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void wake(Canvas c, Sea.Ship p, float x, float z, float a) {
        float speed = Math.abs(p.v) / 0.17f, long_ = speed * 18, cos = (float) Math.cos(a) * Math.signum(p.v), sin = (float) Math.sin(a) * Math.signum(p.v), half = p.half();
        if (speed < 0.15f) return;
        strip(c, x + cos * half * 0.7f, z + sin * half * 0.7f, -cos, -sin, half * 1.6f + long_, Sea.BEAM[p.type] * 0.35f, Sea.BEAM[p.type] * 0.9f + speed * 1.2f, 0, Math.min(75, Math.round(60 * speed)));
    }

    /** Heller Streifen auf dem Wasser, der nach hinten breiter wird und verblasst. */
    private void strip(Canvas c, float x, float z, float dx, float dz, float length, float from, float to, float level, int strength) {
        int parts = 5;
        for (int i = 0; i < parts; i++) {
            float t1 = i / (float) parts, t2 = (i + 1) / (float) parts, w1 = from + (to - from) * t1, w2 = from + (to - from) * t2;
            path.rewind();
            boolean fine = true;
            for (int k = 0; k < 4 && fine; k++) {
                float t = k == 0 || k == 3 ? t1 : t2, wide = (k == 0 || k == 3 ? w1 : w2) * (k < 2 ? 1 : -1);
                fine = at(x + dx * length * t - dz * wide, level, z + dz * length * t + dx * wide);
                if (k == 0) path.moveTo(sx, sy);
                else path.lineTo(sx, sy);
            }
            if (!fine) continue;
            path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Math.round(strength * (1 - t1)) << 24 | 0xEAF7FF);
            c.drawPath(path, paint);
        }
    }

    /** An der Blasenspur erkennt man einen Torpedo frueh genug, um abzudrehen. */
    private void trail(Canvas c, Sea.Torpedo t) {
        strip(c, t.x, t.z, -(float) Math.cos(t.angle), -(float) Math.sin(t.angle), Math.min(28, 1 + (360 - t.life) * w.pace()), 0.4f, 1.5f, under() ? t.y : 0, t.y > 3 && !under() ? 60 : 190);
        if (Math.random() < 0.25) bit(t.x, t.y, t.z, 0, -1.2f, 0, 0.9f, 0, 0xA0E6F6FF);
    }

    /** Punktreihe auf dem Wasser, etwa der Lauf des naechsten Torpedos. */
    void dots(Canvas c, float x, float level, float z, float angle, float from, float to, int color) {
        paint.setStyle(Paint.Style.FILL);
        for (float d = from; d < to; d += 5) if (at(x + (float) Math.cos(angle) * d, level, z + (float) Math.sin(angle) * d)) {
            paint.setColor(Math.round(200 * (1 - (d - from) / (to - from)) + 40) << 24 | color & 0xFFFFFF);
            c.drawCircle(sx, sy, Math.max(1.3f * dp, focal / depth * 0.3f), paint);
        }
    }

    /** Bogen auf dem Wasser, etwa der Schwenkbereich eines Turms. */
    void arc(Canvas c, float x, float z, float r, float from, float to, int color, float thick) {
        stroke(color, thick);
        path.rewind();
        boolean pen = false;
        for (int i = 0; i <= 48; i++) {
            double at = from + (to - from) * i / 48;
            if (!at(x + (float) Math.cos(at) * r, 0, z + (float) Math.sin(at) * r)) {
                pen = false;
                continue;
            }
            if (pen) path.lineTo(sx, sy);
            else path.moveTo(sx, sy);
            pen = true;
        }
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Kreis auf dem Wasser. */
    void ring(Canvas c, float x, float level, float z, float r, int color, float thick) {
        stroke(color, thick);
        path.rewind();
        boolean pen = false;
        int n = r > 20 ? 72 : 20;
        for (int i = 0; i <= n; i++) {
            double at = i * 2 * Math.PI / n;
            if (!at(x + (float) Math.cos(at) * r, level, z + (float) Math.sin(at) * r)) {
                pen = false;
                continue;
            }
            if (pen) path.lineTo(sx, sy);
            else path.moveTo(sx, sy);
            pen = true;
        }
        c.drawPath(path, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    // ---- Teilchen und Treffer ----

    private void bit(float x, float y, float z, float mx, float my, float mz, float life, float weight, int color) {
        float[] b = bits[nextBit];
        bitColor[nextBit] = color;
        nextBit = (nextBit + 1) % BITS;
        b[0] = x;
        b[1] = y;
        b[2] = z;
        b[3] = mx;
        b[4] = my;
        b[5] = mz;
        b[6] = life;
        b[7] = weight;
    }

    void smoke(float x, float y, float z, int color, float life) { bit(x, y, z, (float) Math.random() - 0.5f, -1.5f, (float) Math.random() - 0.5f, life, -1, color); }

    private void burst(float x, float y, float z, int n, int color, float force) {
        for (int i = 0; i < n; i++) {
            double at = Math.random() * Math.PI * 2, v = force * (0.2 + Math.random() * 0.6);
            bit(x, y, z, (float) (Math.cos(at) * v), -force * (float) (0.4 + Math.random() * 0.7), (float) (Math.sin(at) * v), 0.6f + (float) Math.random() * 0.6f, 20, color);
        }
    }

    /** Ein neuer Treffer im Spielstand. */
    void hit(Sea.Blast b) {
        if (b.kind == Sea.Blast.FLAK) return;
        if (b.kind == Sea.Blast.SPLASH) burst(b.x, 0, b.z, 6, 0xE0EAF7FF, 9);
        else if (b.kind == Sea.Blast.DEEP) {
            for (int i = 0; i < 10; i++) bit(b.x + (float) Math.random() * 3 - 1.5f, b.y, b.z + (float) Math.random() * 3 - 1.5f, (float) Math.random() * 3 - 1.5f, -1 - (float) Math.random() * 3, (float) Math.random() * 3 - 1.5f, 1.4f, 0, 0xC0E6F6FF);
            if (b.y < 3) burst(b.x, 0, b.z, 12, 0xE0EAF7FF, 14);
        } else {
            int many = b.kind == Sea.Blast.HIT ? 6 : b.kind == Sea.Blast.SUNK ? 22 : 45;
            burst(b.x, b.y, b.z, many, 0xFF4A4F57, 12);
            burst(b.x, b.y, b.z, many / 2, 0xFFFFA23A, 11);
            for (int i = 0; i < many / 5; i++) smoke(b.x + (float) Math.random() * 3 - 1.5f, b.y - 1, b.z + (float) Math.random() * 3 - 1.5f, 0x90404349, 1.8f);
        }
    }

    private void effects(Canvas c, Sea w, float since, float passed) {
        for (int i = 0; i < BITS; i++) {
            float[] b = bits[i];
            if (b[6] <= 0) continue;
            b[6] -= passed;
            if (b[7] > 0) b[4] += b[7] * passed;
            for (int k = 0; k < 3; k++) b[k] += b[3 + k] * passed;
            if (b[7] == 0 && b[1] < 0.1f || b[7] > 0 && b[1] > 0.5f && b[4] > 0) b[6] = 0; // Blasen platzen oben, Tropfen fallen ins Meer
            if (b[6] <= 0 || !at(b[0], b[1], b[2]) || depth > 220 || under() != b[1] > 0.1f && b[7] != 0) continue;
            float u = focal / depth, left = b[6];
            int fade = Math.round((bitColor[i] >>> 24) * Math.min(1, left * 2)) << 24 | bitColor[i] & 0xFFFFFF;
            if (b[7] == 0) {
                stroke(fade, Math.max(1, u * 0.06f));
                c.drawCircle(sx, sy, u * (0.12f + i % 4 * 0.05f), paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(fade);
                c.drawCircle(sx, sy, u * (b[7] < 0 ? 1.1f - Math.min(0.75f, left * 0.5f) : 0.17f * Math.min(1, left * 2 + 0.3f)), paint);
            }
        }
        paint.setStyle(Paint.Style.FILL);
        for (Sea.Blast b : w.blasts) {
            float t = Math.min(1, (b.age + since) / 15);
            if (!at(b.x, b.y, b.z)) continue;
            float u = focal / depth, px = sx, py = sy;
            int fade = Math.round((1 - t) * 225) << 24;
            if (b.kind == Sea.Blast.FLAK) {
                paint.setColor(fade | 0x4A4F57);
                c.drawCircle(px, py, u * (0.4f + t * 0.8f), paint);
                paint.setColor(fade | 0xFFD45A);
                c.drawCircle(px, py, u * 0.5f * (1 - t), paint);
                continue;
            }
            if (b.kind == Sea.Blast.SPLASH) {
                if (under()) continue;
                float high = (float) Math.sin(Math.min(1, t * 1.15) * Math.PI) * 4 * u, wide = (0.5f + t * 0.5f) * u;
                paint.setColor(fade | 0xEAF7FF);
                path.rewind();
                path.moveTo(px - wide, py);
                path.lineTo(px - wide * 0.35f, py - high);
                path.lineTo(px + wide * 0.35f, py - high);
                path.lineTo(px + wide, py);
                path.close();
                c.drawPath(path, paint);
                continue;
            }
            boolean deep = b.kind == Sea.Blast.DEEP;
            float big = u * (b.kind == Sea.Blast.HIT ? 1.2f : deep ? 2.6f : b.kind == Sea.Blast.SUNK ? 4 : 7);
            paint.setColor(fade | (deep ? 0xBFE9FF : 0xFF7A1F));
            c.drawCircle(px, py, big * (0.35f + t * 0.65f), paint);
            paint.setColor(fade | (deep ? 0xFFFFFF : 0xFFF1B0));
            c.drawCircle(px, py, big * (0.28f + t * 0.35f), paint);
        }
    }

    private void fog(Canvas c, Sea.Fog f, long now) {
        if (under()) return;
        float full = Math.min(1, Math.min(f.life / 30f, (Sea.FOG - f.life) / 20f));
        for (int i = 0; i < 9; i++) {
            double at = i * 2.4 + now / 9000.0;
            float r = i == 0 ? 0 : 5 + i % 3 * 4;
            if (at(f.x + (float) Math.cos(at) * r, -2 - i % 3 * 2, f.z + (float) Math.sin(at) * r)) cloud(c, sx, sy, focal / depth * 6 * (0.5f + 0.5f * full), Math.round(130 * full) << 24 | (i % 2 == 0 ? 0xDDE3E8 : 0xC3CCD4));
        }
    }

    private void cloud(Canvas c, float px, float py, float r, int color) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        path.rewind();
        path.addCircle(px - r * 0.55f, py + r * 0.12f, r * 0.42f, Path.Direction.CW);
        path.addCircle(px - r * 0.1f, py - r * 0.16f, r * 0.52f, Path.Direction.CW);
        path.addCircle(px + r * 0.42f, py - r * 0.02f, r * 0.45f, Path.Direction.CW);
        path.addCircle(px + r * 0.1f, py + r * 0.22f, r * 0.38f, Path.Direction.CW);
        c.drawPath(path, paint);
    }
}
