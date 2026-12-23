package de.wlanbomber;

/** Vergleicht zwei Spielstaende und sagt, wem gerade etwas zugestossen ist; danach richten sich die Klaenge. */
final class Hits {
    static final int NONE = 0, OUT = 1, HURT = 2, STUNNED = 3, FROZEN = 4, SHRUNK = 5, SPUN = 6, FALLEN = 7, BLOCKED = 8;

    private Hits() {}

    static int what(Game old, Game now, int slot) {
        if (old == null || old.getClass() != now.getClass() || old.game != now.game || old.round != now.round) return NONE;
        if (now instanceof World) {
            World.Player q = ((World) old).players[slot], p = ((World) now).players[slot];
            if (p == null || q == null || p.left) return NONE;
            return q.alive && !p.alive ? OUT : p.alive && q.shield && !p.shield ? BLOCKED : NONE;
        }
        if (now instanceof Race) {
            Race.Kart q = ((Race) old).racer(slot), p = ((Race) now).racer(slot);
            if (p == null || q == null || p.left) return NONE;
            return p.fall > 0 && q.fall == 0 ? FALLEN : p.spin > q.spin + 5 ? SPUN : q.shield > 5 && p.shield == 0 ? BLOCKED : NONE;
        }
        Arena.Fighter q = ((Arena) old).fighters[slot], p = ((Arena) now).fighters[slot];
        if (p == null || q == null || p.left) return NONE;
        return q.alive && !p.alive ? OUT : !p.alive || !q.alive ? NONE : p.ice > q.ice + 10 ? FROZEN : p.stun > q.stun + 10 ? STUNNED
                : p.small > q.small + 10 ? SHRUNK : p.hearts < q.hearts ? HURT : NONE;
    }

    /** Wie laut man das hoert: sich selbst voll, andere leiser, je weiter weg sie sind. */
    static float volume(Game now, int slot, int me) {
        if (slot == me) return 1;
        float far = 0;
        if (me >= 0 && now instanceof Race) {
            Race.Kart a = ((Race) now).racer(me), b = ((Race) now).racer(slot);
            if (a != null && b != null) far = (float) Math.hypot(a.x - b.x, a.y - b.y) / 280;
        } else if (me >= 0 && now instanceof Arena) {
            Arena.Fighter a = ((Arena) now).fighters[me], b = ((Arena) now).fighters[slot];
            if (a != null && b != null) far = (float) Math.hypot(Ground.delta(a.x, b.x), a.y - b.y) / 40;
        }
        return Math.max(0, 0.75f * (1 - far));
    }
}
