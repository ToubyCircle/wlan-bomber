package de.wlanbomber;

import java.nio.ByteBuffer;

/** Flugzeug vom Flugzeugtraeger. Es haelt seine Hoehe selbst; gelenkt wird nur Richtung und Tempo. */
final class Flyer {
    static final int FIGHTER = 0, BOMBER = 1, TORPEDO = 2, SCOUT = 3, KINDS = 4;
    /** Was es gerade tut: geflogen werden, von selbst landen, das Seegebiet verlassen oder allein heimfliegen, waehrend sein Pilot den Traeger steuert. */
    static final int FREE = 0, LANDING = 1, GONE = 2, HOME = 3;
    static final int[] HULL = {24, 40, 30, 34}, LOAD = {0, 4, 1, 3};
    static final float[] SPEED = {0.6f, 0.42f, 0.42f, 0.54f}, SIGHT = {85, 75, 75, 125};
    private static final float[] TURN = {0.03f, 0.016f, 0.017f, 0.02f}, HIGH = {15, 17, 8, 12};

    float x, y, z, angle, v, bank, rudder, thrust;
    int kind, side, mode, hp, load, wait, burst, safe;
    /** Ohne Traeger: so viele Schritte noch, bis es abdreht; -1, solange er schwimmt. */
    int left = -1;
    boolean fire;
    /** Hat auf diesem Flug etwas getroffen. */
    boolean scored;

    /** Sitzt jemand am Steuer? */
    boolean piloted() { return mode == FREE || mode == LANDING; }

    float cos() { return (float) Math.cos(angle); }
    float sin() { return (float) Math.sin(angle); }
    double far(float ox, float oz) { return Math.hypot(ox - x, oz - z); }

    /** Fliegt einen Schritt weiter; to ist der Traeger beim Landen, sonst null. */
    void glide(float width, Sea.Ship to) {
        float want = Math.max(-1, Math.min(1, rudder)), pace = SPEED[kind] * (0.62f + 0.38f * Math.max(0, thrust)), high = -HIGH[kind], bite = 1;
        if ((mode == LANDING || mode == HOME) && to != null) {
            float far = (float) far(to.x, to.z);
            want = aim(Math.atan2(to.z - z, to.x - x));
            pace = Math.max(0.24f, Math.min(pace, far * 0.012f));
            if (far < 45) high = -4 - Math.max(0, far - 6) * 0.2f;
            bite = 2.4f;
        } else if (mode == GONE) { // auf dem kuerzesten Weg hinaus
            float side = Sea.SPAN - Math.abs(z), end = Math.min(x, width - x);
            want = aim(side < end ? z < 0 ? -Math.PI / 2 : Math.PI / 2 : x < width / 2 ? Math.PI : 0);
            pace = SPEED[kind] * 1.3f;
            high = -22;
        } else if (x < 10 && cos() < 0.2f || x > width - 10 && cos() > -0.2f || z < 8 - Sea.SPAN && sin() < 0.2f || z > Sea.SPAN - 8 && sin() > -0.2f) want = aim(Math.atan2(-z, width / 2 - x)); // am Rand kehrt es von selbst um
        bank += (want - bank) * 0.14f;
        angle = Sea.turn(angle + bank * TURN[kind] * bite);
        v += (pace - v) * 0.03f;
        x += v * cos();
        z += v * sin();
        y += Math.max(-0.12f, Math.min(0.14f, (high - y) * 0.05f));
        if (mode == GONE) return;
        x = Math.max(1, Math.min(width - 1, x));
        z = Math.max(-Sea.SPAN, Math.min(Sea.SPAN, z));
    }

    private float aim(double course) { return Math.max(-1, Math.min(1, Sea.turn(course - angle) * 3)); }

    /** Schritte, bis eine jetzt ausgeklinkte Bombe aufschlaegt, und wie weit vor dem Flugzeug. */
    float falling() { return (float) Math.sqrt(2 * Math.max(0, -y) / Sea.GRAVITY); }

    void write(ByteBuffer b) {
        b.putFloat(x).putFloat(y).putFloat(z).putFloat(angle).putFloat(v).put((byte) Math.round(bank * 100)).put((byte) Math.round(rudder * 100)).put((byte) Math.round(thrust * 100))
                .put((byte) (kind | mode << 2 | side << 4 | (fire ? 32 : 0) | (scored ? 64 : 0))).put((byte) hp).put((byte) (load | burst << 4)).put((byte) wait).put((byte) safe).putShort((short) left);
    }

    static Flyer read(ByteBuffer b) {
        Flyer f = new Flyer();
        f.x = b.getFloat();
        f.y = b.getFloat();
        f.z = b.getFloat();
        f.angle = b.getFloat();
        f.v = b.getFloat();
        f.bank = b.get() / 100f;
        f.rudder = b.get() / 100f;
        f.thrust = b.get() / 100f;
        int more = b.get();
        f.kind = more & 3;
        f.mode = more >> 2 & 3;
        f.side = more >> 4 & 1;
        f.fire = (more & 32) != 0;
        f.scored = (more & 64) != 0;
        f.hp = b.get();
        int store = b.get() & 0xFF;
        f.load = store & 15;
        f.burst = store >> 4;
        f.wait = b.get();
        f.safe = b.get();
        f.left = b.getShort();
        boolean sane = f.x > -100 && f.x < 800 && f.y > -60 && f.y < 5 && Math.abs(f.z) < Sea.SPAN + 100 && Math.abs(f.angle) < 4 && Math.abs(f.v) < 3;
        return sane && f.hp >= 0 ? f : null;
    }
}
