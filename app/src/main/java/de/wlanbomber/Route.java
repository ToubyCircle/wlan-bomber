package de.wlanbomber;

/** Autopilot der Seeschlacht: Wegpunkte, die das eigene Schiff nacheinander anfaehrt. Laeuft nur auf dem eigenen Geraet, die Spielregeln sehen gewoehnliche Eingaben. */
final class Route {
    static final int MOST = 8;
    /** Innerhalb davon gilt ein Wegpunkt als erreicht; das reicht auch zum Ausrollen am letzten. */
    static final float NEAR = 16;
    final float[] x = new float[MOST], z = new float[MOST];
    int size, done;
    /** Was der Autopilot gerade will; way ist in 2D die Richtung. */
    float rudder, thrust;
    int way;
    private float closest = 1e9f;

    boolean on() { return done < size; }

    void clear() {
        size = done = 0;
        rudder = 0;
        closest = 1e9f;
    }

    /** Haengt einen Wegpunkt an. Sind alle Plaetze belegt, fallen zuerst die schon abgefahrenen weg. */
    boolean add(float px, float pz) {
        if (!on()) clear();
        if (size == MOST) {
            if (done == 0) return false;
            for (int i = done; i < size; i++) {
                x[i - done] = x[i];
                z[i - done] = z[i];
            }
            size -= done;
            done = 0;
        }
        x[size] = px;
        z[size++] = pz;
        return true;
    }

    /** Rechnet Ruder und Fahrt fuer diesen Augenblick aus. speed: gewaehlte Fahrt, 0 bis 1. Wahr, sobald der letzte Wegpunkt erreicht ist. */
    boolean steer(Sea w, Sea.Ship p, float speed) {
        while (on()) {
            float far = (float) p.far(x[done], z[done]);
            closest = Math.min(closest, far);
            // knapp verpasst, etwa mit klemmendem Ruder: nicht endlos darum kreisen
            if (far > NEAR && (closest > 1.8f * NEAR || far < closest + 6 || p.broken[Sea.RUDDER] == 0)) break;
            closest = 1e9f;
            done++;
        }
        rudder = 0;
        thrust = 0;
        if (!on()) return true;
        thrust = speed;
        way = x[done] < p.x ? -1 : 1;
        if (!w.wide()) return false;
        double error = Sea.turn(Math.atan2(z[done] - p.z, x[done] - p.x) - p.angle);
        rudder = (float) Math.max(-1, Math.min(1, error * 3));
        if (Math.abs(error) > 0.7 && p.far(x[done], z[done]) < 90) thrust = Math.min(speed, 0.45f); // langsam wird der Bogen enger
        return false;
    }
}
