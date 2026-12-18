package org.erisia.stasis.client;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FieldBounds against the shader. Rays are cast as stasis.fsh casts them, in float: the float inverse of the matrix at
 * NDC depth 0.5, from the eye's fraction of a block, met against the field's float slots with its fieldSpan (the round
 * fast path, else the quarters of a stretched sphere; a column's xz). Two uses are checked:
 * <ul>
 * <li>the shield loop: every pixel whose ray meets the field ahead (t2 > 0: a shell hit or its eddy mist) lies in the
 * box;</li>
 * <li>the time-runs loop: every pixel whose scene point (along its ray, at any of ~60 distances, or the eye itself for the
 * sky) is inside the field by the loop's own test (length(unstretch(p - centre)) < r, y dropped for columns and lulls)
 * lies in the box.</li>
 * </ul>
 * Pixels on a grid, and probes 1e-4 NDC outside each box edge that is on screen (they must miss), over random views
 * (FOV 5-170 degrees: the spyglass to Quake Pro with a speed boost; aspect 0.3-4; pitch to exactly +-90 degrees; roll; a
 * nausea-like squeeze). A box too small cuts a shield off where it is drawn, so this is the test that matters.
 */
class FieldBoundsTest {
    /** projection x bob (a roll, the hurt tilt; a nausea-like squeeze) x view rotation, as StasisPost.viewProjection. */
    static Matrix4f camera(float fovDeg, float aspect, float yaw, float pitch, float roll, float squeeze) {
        Matrix4f m = new Matrix4f().perspective((float) Math.toRadians(fovDeg), aspect, 0.05f, 1024f);
        m.mul(new Matrix4f().rotateZ(roll).scale(1 + squeeze, 1 - squeeze, 1));
        return m.rotateX(pitch).rotateY(yaw);
    }

    /** stasis.fsh fieldSpan's general path (the ray cut at x = 0 and z = 0, each piece a scaled sphere), in double. */
    static boolean span(double[] oc, double[] v, double r, double[] st, double[] t) {
        double bx = Math.abs(v[0]) > 1e-7 ? -oc[0] / v[0] : 1e30, bz = Math.abs(v[2]) > 1e-7 ? -oc[2] / v[2] : 1e30;
        double b0 = Math.min(bx, bz), b1 = Math.max(bx, bz);
        double t1 = 1e30, t2 = -1e30;
        for (int j = 0; j < 3; j++) {
            double lo = j == 0 ? -1e30 : j == 1 ? b0 : b1, hi = j == 0 ? b0 : j == 1 ? b1 : 1e30;
            if (hi <= lo) continue;
            double tm = j == 0 ? (b0 < 1e29 ? b0 - 1 : 0) : j == 1 ? (b1 < 1e29 ? 0.5 * (b0 + b1) : b0 + 1) : b1 + 1;
            double pmx = oc[0] + v[0] * tm, pmz = oc[2] + v[2] * tm;
            double sx = pmx >= 0 ? st[0] : st[2], sz = pmz >= 0 ? st[1] : st[3];
            double ox = oc[0] / sx, oy = oc[1], oz = oc[2] / sz, vx = v[0] / sx, vy = v[1], vz = v[2] / sz;
            double aa = vx * vx + vy * vy + vz * vz, b = ox * vx + oy * vy + oz * vz, cc = ox * ox + oy * oy + oz * oz - r * r;
            double disc = b * b - aa * cc;
            if (disc <= 0) continue;
            double sq = Math.sqrt(disc), e1 = Math.max((-b - sq) / aa, lo), e2 = Math.min((-b + sq) / aa, hi);
            if (e2 <= e1) continue;
            t1 = Math.min(t1, e1);
            t2 = Math.max(t2, e2);
        }
        t[0] = t1;
        t[1] = t2;
        return t2 > t1;
    }

    /** stasis.fsh fieldSpan as the GPU runs it: in float, with the round fast path. */
    static boolean spanF(float[] oc, float[] v, float r, float[] st, float[] t) {
        if (st[0] == 1 && st[1] == 1 && st[2] == 1 && st[3] == 1) {
            float aa = v[0] * v[0] + v[1] * v[1] + v[2] * v[2], b = oc[0] * v[0] + oc[1] * v[1] + oc[2] * v[2];
            float cc = oc[0] * oc[0] + oc[1] * oc[1] + oc[2] * oc[2] - r * r, disc = b * b - aa * cc;
            if (disc <= 0) return false;
            float sq = (float) Math.sqrt(disc);
            t[0] = (-b - sq) / aa;
            t[1] = (-b + sq) / aa;
            return t[1] > t[0];
        }
        float bx = Math.abs(v[0]) > 1e-7f ? -oc[0] / v[0] : 1e30f, bz = Math.abs(v[2]) > 1e-7f ? -oc[2] / v[2] : 1e30f;
        float b0 = Math.min(bx, bz), b1 = Math.max(bx, bz);
        float t1 = 1e30f, t2 = -1e30f;
        for (int j = 0; j < 3; j++) {
            float lo = j == 0 ? -1e30f : j == 1 ? b0 : b1, hi = j == 0 ? b0 : j == 1 ? b1 : 1e30f;
            if (hi <= lo) continue;
            float tm = j == 0 ? (b0 < 1e29f ? b0 - 1 : 0) : j == 1 ? (b1 < 1e29f ? 0.5f * (b0 + b1) : b0 + 1) : b1 + 1;
            float pmx = oc[0] + v[0] * tm, pmz = oc[2] + v[2] * tm;
            float sx = pmx >= 0 ? st[0] : st[2], sz = pmz >= 0 ? st[1] : st[3];
            float ox = oc[0] / sx, oy = oc[1], oz = oc[2] / sz, vx = v[0] / sx, vy = v[1], vz = v[2] / sz;
            float aa = vx * vx + vy * vy + vz * vz, b = ox * vx + oy * vy + oz * vz, cc = ox * ox + oy * oy + oz * oz - r * r;
            float disc = b * b - aa * cc;
            if (disc <= 0) continue;
            float sq = (float) Math.sqrt(disc), e1 = Math.max((-b - sq) / aa, lo), e2 = Math.min((-b + sq) / aa, hi);
            if (e2 <= e1) continue;
            t1 = Math.min(t1, e1);
            t2 = Math.max(t2, e2);
        }
        t[0] = t1;
        t[1] = t2;
        return t2 > t1;
    }

    /** One field in the slots, the eye at a fraction of a block, as StasisPost writes them; its box from FieldBounds.fill. */
    static final class Scene {
        final Matrix4f m, inv;
        final float[] eye = new float[3], fc = new float[3], st = new float[4];
        final float r, kind;
        final float[] box = new float[4];

        Scene(Matrix4f m, float[] eye, double[] c, double r, double[] st, float kind) {
            this.m = m;
            this.inv = new Matrix4f(m).invert();
            System.arraycopy(eye, 0, this.eye, 0, 3);
            for (int k = 0; k < 3; k++) fc[k] = (float) (eye[k] + c[k]);   // (centre - floor(camera), as a float slot)
            this.r = (float) r;
            for (int k = 0; k < 4; k++) this.st[k] = (float) st[k];
            this.kind = kind;
            float[] d = new float[StasisPost.SLOTS];
            System.arraycopy(eye, 0, d, 19, 3);
            int o = StasisPost.FIELD_BASE;
            System.arraycopy(fc, 0, d, o, 3);
            d[o + 3] = this.r;
            d[o + 6] = kind;
            System.arraycopy(this.st, 0, d, o + StasisPost.STRETCH_OFF, 4);
            d[24] = 1;
            FieldBounds.fill(d, 1, m);
            System.arraycopy(d, FieldBounds.BASE, box, 0, 4);
        }

        boolean column() {
            return Math.abs(kind) > 0.5f && kind < 1.5f;
        }

        /** stasis.fsh offField: the box culls this pixel. */
        boolean culled(float x, float y) {
            return box[2] > box[0] && (x < box[0] || y < box[1] || x > box[2] || y > box[3]);
        }

        /** The pixel's ray (the shader's v: inverse at depth 0.5, normalised), in float. */
        float[] ray(float x, float y) {
            Vector4f h = inv.transform(new Vector4f(x, y, 0.5f, 1));
            float vx = h.x / h.w, vy = h.y / h.w, vz = h.z / h.w;
            float l = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
            return new float[]{vx / l, vy / l, vz / l};
        }

        /** The shield loop: the ray meets the field ahead (a remnant is round; a lull has no shell). */
        boolean shieldHit(float[] v) {
            if (kind < -0.5f) return false;
            float[] oc = {eye[0] - fc[0], eye[1] - fc[1], eye[2] - fc[2]}, vv = v.clone(), t = new float[2];
            if (column()) {
                oc[1] = 0;
                vv[1] = 0;
                if (vv[0] * vv[0] + vv[2] * vv[2] < 1e-8f) return false;
            }
            return spanF(oc, vv, r, st, t) && t[1] > 0;
        }

        /** The time-runs loop's test of a scene point p (world - floor(camera)): inside the field (remnants skipped). */
        boolean runsAt(float px, float py, float pz) {
            if (kind > 1.5f) return false;
            float dx = px - fc[0], dy = column() ? 0 : py - fc[1], dz = pz - fc[2];
            dx /= dx >= 0 ? st[0] : st[2];
            dz /= dz >= 0 ? st[1] : st[3];
            return (float) Math.sqrt(dx * dx + dy * dy + dz * dz) < r;
        }

        /** Some scene point along the ray (at ~60 distances out to 4 km, Distant Horizons' range) runs in the field. */
        boolean runHit(float[] v) {
            for (float t = 0.05f; t < 4000; t *= 1.2f)
                if (runsAt(eye[0] + v[0] * t, eye[1] + v[1] * t, eye[2] + v[2] * t)) return true;
            return false;
        }

        /** The sky takes the eye's place in the time-runs loop: inside, the box must cover the screen. */
        boolean skyRuns() {
            return runsAt(eye[0], eye[1], eye[2]);
        }
    }

    /** {pixels meeting the field outside its box, pixels meeting it}, over a W x H grid; run: the time-runs use too. */
    static int[] check(Scene s, int W, int H, boolean run) {
        int miss = 0, hits = 0;
        for (int py = 0; py < H; py++)
            for (int px = 0; px < W; px++) {
                float x = (px + 0.5f) / W * 2 - 1, y = (py + 0.5f) / H * 2 - 1;
                float[] v = s.ray(x, y);
                boolean hit = s.shieldHit(v) || run && s.runHit(v);
                if (!hit) continue;
                hits++;
                if (s.culled(x, y)) miss++;
            }
        if (s.skyRuns()) {
            hits++;
            if (s.culled(-1, -1) || s.culled(1, 1)) miss++;
        }
        return new int[]{miss, hits};
    }

    /** Probes 1e-4 NDC outside each box edge that's on screen (n along it): those culled must miss. Returns the misses. */
    static int edgeBand(Scene s, int n) {
        float[] b = s.box;
        if (!(b[2] > b[0])) return 0;
        int bad = 0;
        float e = 1e-4f;
        for (int edge = 0; edge < 4; edge++) {
            boolean xEdge = edge == 0 || edge == 2;
            float at = edge == 0 ? b[0] - e : edge == 1 ? b[1] - e : edge == 2 ? b[2] + e : b[3] + e;
            if (at <= -1 || at >= 1) continue;   // (off screen: no pixel there)
            float lo = Math.max(-1, xEdge ? b[1] - e : b[0] - e), hi = Math.min(1, xEdge ? b[3] + e : b[2] + e);
            if (hi <= lo) continue;
            for (int k = 0; k <= n; k++) {
                float u = lo + (hi - lo) * k / n;
                float x = xEdge ? at : u, y = xEdge ? u : at;
                if (!s.culled(x, y)) continue;
                float[] v = s.ray(x, y);
                if (s.shieldHit(v) || s.runHit(v)) bad++;
            }
        }
        return bad;
    }

    static final double[] ROUND = {1, 1, 1, 1};

    static Scene scene(Matrix4f m, double[] c, double r, double[] st, boolean column) {
        return new Scene(m, new float[]{0.5f, 0.62f, 0.5f}, c, r, st, column ? 1 : 0);
    }

    static float[] box(Matrix4f m, double[] c, double r, double[] st, boolean column) {
        return scene(m, c, r, st, column).box;
    }

    @Test
    void randomViewsNeverCutAField() {
        Random rnd = new Random(810);
        int culled = 0, cases = 400, kinds[] = new int[4];
        long hitsAll = 0;
        for (int k = 0; k < cases; k++) {
            float fov = 5 + 165 * rnd.nextFloat();
            float aspect = 0.3f + 3.7f * rnd.nextFloat();
            float pitch = rnd.nextInt(10) == 0 ? (rnd.nextBoolean() ? 1 : -1) * (float) (Math.PI / 2)
                : (float) Math.toRadians(-90 + 180 * rnd.nextDouble());
            Matrix4f m = camera(fov, aspect, (float) (rnd.nextDouble() * 2 * Math.PI), pitch,
                rnd.nextInt(3) == 0 ? 0.3f * (rnd.nextFloat() - 0.5f) : 0, rnd.nextInt(4) == 0 ? 0.15f * rnd.nextFloat() : 0);
            double dist = Math.pow(10, -1 + 3 * rnd.nextDouble());   // 0.1 .. 100 blocks off the bounding radius
            double r = Math.pow(10, -0.5 + 2.5 * rnd.nextDouble());
            double[] dir = {rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()};
            double dl = Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
            double[] c = {dir[0] / dl * (dist + r), dir[1] / dl * (dist + r), dir[2] / dl * (dist + r)};
            // (now and then the eye inside it: the sky's time-runs case)
            if (rnd.nextInt(12) == 0) c = new double[]{c[0] / (dist + r) * 0.5 * r, c[1] / (dist + r) * 0.5 * r, c[2] / (dist + r) * 0.5 * r};
            double[] st = rnd.nextBoolean() ? ROUND : new double[]{1 + 2 * rnd.nextDouble(), 1 + 2 * rnd.nextDouble(), 1 + 2 * rnd.nextDouble(), 1 + 2 * rnd.nextDouble()};
            int ki = rnd.nextInt(4);   // round, column, lull, remnant
            kinds[ki]++;
            float kind = new float[]{0, 1, -1, 2}[ki];
            float[] eye = {rnd.nextFloat(), rnd.nextFloat(), rnd.nextFloat()};
            Scene s = new Scene(m, eye, c, r, st, kind);
            int[] res = check(s, 128, 72, false);
            int[] run = check(s, 64, 36, true);
            int band = edgeBand(s, 300);
            String what = "case " + k + " (fov " + fov + ", aspect " + aspect + ", pitch " + pitch + "): box " + Arrays.toString(s.box)
                + " (c " + Arrays.toString(c) + ", r " + r + ", stretch " + Arrays.toString(st) + ", kind " + kind + ")";
            assertEquals(0, res[0], what + ": " + res[0] + " of " + res[1] + " pixels meeting the field are outside its box");
            assertEquals(0, run[0], what + ": " + run[0] + " of " + run[1] + " pixels (time runs, or shield) outside its box");
            assertEquals(0, band, what + ": " + band + " probes just outside the box meet the field");
            hitsAll += res[1] + run[1];
            if (s.box[2] - s.box[0] < 3.9f || s.box[3] - s.box[1] < 3.9f) culled++;
        }
        // (and it does cull: most random fields don't cover the screen)
        assertTrue(culled > cases / 3, culled + " of " + cases + " boxes smaller than the screen");
        assertTrue(hitsAll > 0);
        for (int n : kinds) assertTrue(n > cases / 8, "every kind drawn: " + Arrays.toString(kinds));
    }

    @Test
    void ahead() {
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        Scene s = scene(m, new double[]{0, 0, -100}, 5, ROUND, false);   // (JOML's view looks down -z)
        assertEquals(0, check(s, 320, 180, true)[0]);
        assertEquals(0, edgeBand(s, 1000));
        // a sphere 5 blocks across 100 off subtends ~0.1 rad: a small box round the centre
        float[] b = s.box;
        assertTrue(b[2] - b[0] < 0.2f && b[3] - b[1] < 0.3f, Arrays.toString(b));
        assertTrue(b[0] < 0 && b[2] > 0 && b[1] < 0 && b[3] > 0);
    }

    @Test
    void behindTheCameraIsOffScreen() {
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        assertArrayEquals(FieldBounds.NONE, box(m, new double[]{0, 0, 100}, 5, ROUND, false));
        // beside and a little behind, its near side reaching past the eye's plane: cut, and still holding every hit
        Scene s = scene(m, new double[]{3, 0, 0.5}, 2.8, ROUND, false);
        int[] res = check(s, 320, 180, true);
        assertEquals(0, res[0]);
        assertEquals(0, edgeBand(s, 1000));
        assertTrue(res[1] > 0, "it shows");
        assertTrue(s.box[0] > 0, "only the right side of the screen: " + Arrays.toString(s.box));
    }

    @Test
    void cameraInsideIsTheWholeScreen() {
        Matrix4f m = camera(70, 16f / 9f, 1, 0.3f, 0, 0);
        assertArrayEquals(FieldBounds.FULL, box(m, new double[]{3, -2, 1}, 10, ROUND, false));
        // inside a stretched one only by its stretch (5 blocks east of the centre, radius 4, reach east 2)
        assertArrayEquals(FieldBounds.FULL, box(m, new double[]{-5, 0, 0}, 4, new double[]{2, 1, 1, 1}, false));
        // a column: inside its footprint, however high above the centre
        assertArrayEquals(FieldBounds.FULL, box(m, new double[]{2, -500, 1}, 10, ROUND, true));
    }

    @Test
    void crossingTheNearPlane() {
        // just in front of the eye and wider than the near plane's distance: the corners' box is skipped, the cone's holds
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        Scene s = scene(m, new double[]{0.1, 0, -0.35}, 0.25, ROUND, false);
        assertEquals(0, check(s, 320, 180, true)[0]);
        assertEquals(0, edgeBand(s, 1000));
        s = scene(m, new double[]{1.5, 0.3, -0.2}, 1.2, ROUND, false);
        assertEquals(0, check(s, 320, 180, true)[0]);
        assertEquals(0, edgeBand(s, 1000));
        assertTrue(s.box[0] > -1, "the left of the screen is clear: " + Arrays.toString(s.box));
    }

    @Test
    void stretched() {
        Matrix4f m = camera(70, 16f / 9f, 0.4f, -0.2f, 0, 0);
        double[] st = {3, 1, 1, 2.5};
        for (double[] c : new double[][]{{-40, 0, -60}, {30, 5, -20}, {-10, -3, -12}}) {
            Scene s = scene(m, c, 8, st, false);
            assertEquals(0, check(s, 320, 180, true)[0], Arrays.toString(c));
            assertEquals(0, edgeBand(s, 1000), Arrays.toString(c));
        }
    }

    @Test
    void columnsLookingUpAndDown() {
        // a column seen steeply from outside its footprint: its sides lean towards the vanishing point, so a box made
        // from the footprint at eye height would be too narrow at the screen's top and bottom
        for (float pitch : new float[]{(float) -Math.PI / 2, -1.5f, -0.9f, 0, 0.9f, 1.5f, (float) Math.PI / 2})
            for (float roll : new float[]{0, 0.2f}) {
                Matrix4f m = camera(90, 16f / 9f, 0.7f, pitch, roll, 0);
                double[] c = {12, 0, -20};
                Scene s = scene(m, c, 6, ROUND, true);
                assertEquals(0, check(s, 320, 180, true)[0], "pitch " + pitch + " roll " + roll + ": " + Arrays.toString(s.box));
                assertEquals(0, edgeBand(s, 1000), "pitch " + pitch + " roll " + roll);
                s = scene(m, c, 6, new double[]{1, 2, 1.5, 1}, true);
                assertEquals(0, check(s, 320, 180, true)[0], "stretched column, pitch " + pitch);
                assertEquals(0, edgeBand(s, 1000), "stretched column, pitch " + pitch);
            }
        // level and to the side: only a band of the screen's x
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        float[] b = box(m, new double[]{30, 0, -60}, 4, ROUND, true);
        assertTrue(b[0] > 0 && b[2] < 1, Arrays.toString(b));
    }

    @Test
    void extremeFieldsOfView() {
        // the spyglass (a few degrees) and Quake Pro with a speed boost (~170), at narrow and wide windows
        for (float fov : new float[]{5, 30, 110, 170})
            for (float aspect : new float[]{0.3f, 16f / 9f, 4})
                for (double[] c : new double[][]{{0, 0, -300}, {8, 2, -3}, {-20, -5, 1}, {40, 0, -40}}) {
                    Matrix4f m = camera(fov, aspect, 0.2f, -0.3f, 0, 0);
                    for (boolean column : new boolean[]{false, true}) {
                        Scene s = scene(m, c, 4, ROUND, column);
                        String what = "fov " + fov + " aspect " + aspect + " c " + Arrays.toString(c) + " column " + column;
                        assertEquals(0, check(s, 320, 180, true)[0], what + ": " + Arrays.toString(s.box));
                        assertEquals(0, edgeBand(s, 1000), what);
                    }
                }
    }

    @Test
    void fillReadsTheSlots() {
        float[] d = new float[StasisPost.SLOTS];
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        d[19] = 0.5f;
        d[20] = 0.25f;
        d[21] = 0.75f;
        int o = StasisPost.FIELD_BASE;
        d[o] = 0.5f;
        d[o + 1] = 0.25f;
        d[o + 2] = 0.75f - 100;   // (100 ahead of the eye)
        d[o + 3] = 5;
        for (int k = 0; k < 4; k++) d[o + StasisPost.STRETCH_OFF + k] = 1;
        int o2 = o + StasisPost.FIELD_STRIDE;
        d[o2 + 3] = 50;   // (round the eye)
        d[o2 + 6] = 2;    // (a remnant: drawn round)
        for (int k = 0; k < 4; k++) d[o2 + StasisPost.STRETCH_OFF + k] = 1;
        FieldBounds.fill(d, 2, m);
        float[] want = FieldBounds.box(m, 0, 0, -100, 5, 1, 1, 1, 1, false);
        for (int k = 0; k < 4; k++) assertEquals(want[k], d[FieldBounds.BASE + k], 1e-6f);
        for (int k = 0; k < 4; k++) assertEquals(FieldBounds.FULL[k], d[FieldBounds.BASE + 4 + k]);
        assertEquals(0f, d[FieldBounds.BASE + 8], "only the fields given");
        // a matrix with a translation (not projection x rotation): no cull rather than a wrong box
        FieldBounds.fill(d, 1, new Matrix4f(m).translate(0, 0, 1));
        for (int k = 0; k < 4; k++) assertEquals(FieldBounds.FULL[k], d[FieldBounds.BASE + k]);
    }

    @Test
    void slotsAreFreeAndTheShaderReadsThem() throws java.io.IOException {
        // after the bolt groups (4800 + 4g, g < 40) and within the 1024 x 5 texture / the 20 KB block
        int end = FieldBounds.BASE + 4 * StasisPost.MAX_FIELDS;
        assertTrue(FieldBounds.BASE >= BoltRenderer.GROUPS_AT + 1 + 4 * BoltRenderer.MAX_GROUPS, "after the bolt groups");
        assertTrue(end <= StasisPost.SLOTS, "within the slots");
        assertTrue(FieldBounds.BASE % 4 == 0, "a vec4 of the block each (offField reads D[(FIELD_BOX >> 2) + i])");
        String s = DataSlotsTest.shader();
        assertTrue(s.contains("const int FIELD_BOX = " + FieldBounds.BASE + ";"), "stasis.fsh FIELD_BOX");
        assertTrue(s.contains("data(" + StasisPost.SKIP_SHIELDS + ") < 0.5") && s.contains("data(" + StasisPost.SKIP_RIFT_VOL + ") < 0.5"),
            "stasis.fsh tests the skip flags");
    }
}
