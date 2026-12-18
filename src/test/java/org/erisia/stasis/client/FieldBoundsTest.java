package org.erisia.stasis.client;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * FieldBounds against the shader: rays cast through a grid of pixels as stasis.fsh casts them (the inverse matrix at
 * depth 0.5), each met against the field with a port of its fieldSpan (the quarters of a stretched sphere; a column's
 * xz). Every pixel whose ray meets the field ahead must lie in the field's box: a box too small cuts a shield off where
 * it is drawn (and leaves a field's colour grey), so this is the test that matters. A scene point inside a field lies
 * on such a ray, so it covers the time-runs loop too; the sky takes the eye's place there, which the inside cases cover.
 */
class FieldBoundsTest {
    /** projection x bob (a roll, the hurt tilt; a nausea-like squeeze) x view rotation, as StasisPost.viewProjection. */
    static Matrix4f camera(float fovDeg, float aspect, float yaw, float pitch, float roll, float squeeze) {
        Matrix4f m = new Matrix4f().perspective((float) Math.toRadians(fovDeg), aspect, 0.05f, 1024f);
        m.mul(new Matrix4f().rotateZ(roll).scale(1 + squeeze, 1 - squeeze, 1));
        return m.rotateX(pitch).rotateY(yaw);
    }

    /** stasis.fsh fieldSpan (the general path: the ray cut at x = 0 and z = 0, each piece a scaled sphere). */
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

    /** The pixels (on a W x H grid) whose ray meets the field ahead, outside its box. Returns {misses, hits}. */
    static int[] check(Matrix4f m, double[] c, double r, double[] st, boolean column, float[] box, int W, int H) {
        Matrix4f inv = new Matrix4f(m).invert();
        int miss = 0, hits = 0;
        double[] t = new double[2];
        for (int py = 0; py < H; py++)
            for (int px = 0; px < W; px++) {
                float x = (px + 0.5f) / W * 2 - 1, y = (py + 0.5f) / H * 2 - 1;
                Vector4f h = inv.transform(new Vector4f(x, y, 0.5f, 1));
                double[] v = {h.x / h.w, h.y / h.w, h.z / h.w};
                double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                v[0] /= l;
                v[1] /= l;
                v[2] /= l;
                double[] oc = {-c[0], -c[1], -c[2]};
                if (column) {
                    oc[1] = 0;
                    v[1] = 0;
                    if (v[0] * v[0] + v[2] * v[2] < 1e-8) continue;
                }
                if (!span(oc, v, r, st, t) || t[1] <= 0) continue;
                hits++;
                if (x < box[0] || y < box[1] || x > box[2] || y > box[3]) miss++;
            }
        return new int[]{miss, hits};
    }

    static float[] box(Matrix4f m, double[] c, double r, double[] st, boolean column) {
        return FieldBounds.box(m, c[0], c[1], c[2], r, st[0], st[1], st[2], st[3], column);
    }

    static final double[] ROUND = {1, 1, 1, 1};

    @Test
    void randomViewsNeverCutAField() {
        Random rnd = new Random(810);
        int culled = 0, cases = 400;
        long hitsAll = 0;
        for (int k = 0; k < cases; k++) {
            float aspect = rnd.nextBoolean() ? 16f / 9f : 0.5f + 2.5f * rnd.nextFloat();
            Matrix4f m = camera(30 + 80 * rnd.nextFloat(), aspect, (float) (rnd.nextDouble() * 2 * Math.PI),
                (float) Math.toRadians(-89 + 178 * rnd.nextDouble()), rnd.nextInt(3) == 0 ? 0.3f * (rnd.nextFloat() - 0.5f) : 0,
                rnd.nextInt(4) == 0 ? 0.15f * rnd.nextFloat() : 0);
            double dist = Math.pow(10, -1 + 3 * rnd.nextDouble());   // 0.1 .. 100 blocks off, then the radius
            double r = Math.pow(10, -0.5 + 2.5 * rnd.nextDouble());
            double[] dir = {rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()};
            double dl = Math.sqrt(dir[0] * dir[0] + dir[1] * dir[1] + dir[2] * dir[2]);
            double[] c = {dir[0] / dl * (dist + r), dir[1] / dl * (dist + r), dir[2] / dl * (dist + r)};
            double[] st = rnd.nextBoolean() ? ROUND : new double[]{1 + 2 * rnd.nextDouble(), 1 + 2 * rnd.nextDouble(), 1 + 2 * rnd.nextDouble(), 1 + 2 * rnd.nextDouble()};
            boolean column = rnd.nextInt(3) == 0;
            float[] b = box(m, c, r, st, column);
            int[] res = check(m, c, r, st, column, b, 192, 108);
            assertEquals(0, res[0], "case " + k + ": " + res[0] + " of " + res[1] + " pixels meeting the field are outside its box "
                + java.util.Arrays.toString(b) + " (c " + java.util.Arrays.toString(c) + ", r " + r + ", stretch "
                + java.util.Arrays.toString(st) + ", column " + column + ")");
            hitsAll += res[1];
            if (b[2] - b[0] < 3.9f || b[3] - b[1] < 3.9f) culled++;
        }
        // (and it does cull: most random fields don't cover the screen)
        assertTrue(culled > cases / 3, culled + " of " + cases + " boxes smaller than the screen");
        assertTrue(hitsAll > 0);
    }

    @Test
    void ahead() {
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        double[] c = {0, 0, -100};   // (JOML's view looks down -z)
        float[] b = box(m, c, 5, ROUND, false);
        assertEquals(0, check(m, c, 5, ROUND, false, b, 320, 180)[0]);
        // a sphere 5 blocks across 100 off subtends ~0.1 rad: a small box round the centre
        assertTrue(b[2] - b[0] < 0.2f && b[3] - b[1] < 0.3f, java.util.Arrays.toString(b));
        assertTrue(b[0] < 0 && b[2] > 0 && b[1] < 0 && b[3] > 0);
    }

    @Test
    void behindTheCameraIsOffScreen() {
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        assertArrayEquals(FieldBounds.NONE, box(m, new double[]{0, 0, 100}, 5, ROUND, false));
        // beside and a little behind, its near side reaching past the eye's plane: cut, and still holding every hit
        double[] c = {3, 0, 0.5};
        float[] b = box(m, c, 2.8, ROUND, false);
        int[] res = check(m, c, 2.8, ROUND, false, b, 320, 180);
        assertEquals(0, res[0]);
        assertTrue(res[1] > 0, "it shows");
        assertTrue(b[0] > 0, "only the right side of the screen: " + java.util.Arrays.toString(b));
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
        double[] c = {0.1, 0, -0.35};
        float[] b = box(m, c, 0.25, ROUND, false);
        assertEquals(0, check(m, c, 0.25, ROUND, false, b, 320, 180)[0]);
        c = new double[]{1.5, 0.3, -0.2};
        b = box(m, c, 1.2, ROUND, false);
        assertEquals(0, check(m, c, 1.2, ROUND, false, b, 320, 180)[0]);
        assertTrue(b[0] > -1, "the left of the screen is clear: " + java.util.Arrays.toString(b));
    }

    @Test
    void stretched() {
        Matrix4f m = camera(70, 16f / 9f, 0.4f, -0.2f, 0, 0);
        double[] st = {3, 1, 1, 2.5};
        for (double[] c : new double[][]{{-40, 0, -60}, {30, 5, -20}, {-10, -3, -12}}) {
            float[] b = box(m, c, 8, st, false);
            assertEquals(0, check(m, c, 8, st, false, b, 320, 180)[0], java.util.Arrays.toString(c));
        }
    }

    @Test
    void columnsLookingUpAndDown() {
        // a column seen steeply from outside its footprint: its sides lean towards the vanishing point, so a box made
        // from the footprint at eye height would be too narrow at the screen's top and bottom
        for (float pitch : new float[]{-1.5f, -0.9f, 0, 0.9f, 1.5f})
            for (float roll : new float[]{0, 0.2f}) {
                Matrix4f m = camera(90, 16f / 9f, 0.7f, pitch, roll, 0);
                double[] c = {12, 0, -20};
                float[] b = box(m, c, 6, ROUND, true);
                int[] res = check(m, c, 6, ROUND, true, b, 320, 180);
                assertEquals(0, res[0], "pitch " + pitch + " roll " + roll + ": " + java.util.Arrays.toString(b));
                double[] st = {1, 2, 1.5, 1};
                b = box(m, c, 6, st, true);
                assertEquals(0, check(m, c, 6, st, true, b, 320, 180)[0], "stretched column, pitch " + pitch);
            }
        // level and to the side: only a band of the screen's x
        Matrix4f m = camera(70, 16f / 9f, 0, 0, 0, 0);
        float[] b = box(m, new double[]{30, 0, -60}, 4, ROUND, true);
        assertTrue(b[0] > 0 && b[2] < 1, java.util.Arrays.toString(b));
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
        float[] want = box(m, new double[]{0, 0, -100}, 5, ROUND, false);
        for (int k = 0; k < 4; k++) assertEquals(want[k], d[FieldBounds.BASE + k], 1e-6f);
        for (int k = 0; k < 4; k++) assertEquals(FieldBounds.FULL[k], d[FieldBounds.BASE + 4 + k]);
        assertEquals(0f, d[FieldBounds.BASE + 8], "only the fields given");
    }

    @Test
    void slotsAreFreeAndTheShaderReadsThem() throws java.io.IOException {
        // after the bolt groups (4800 + 4g, g < 40) and within the 1024 x 5 texture / the 20 KB block
        int end = FieldBounds.BASE + 4 * StasisPost.MAX_FIELDS;
        assertTrue(FieldBounds.BASE >= BoltRenderer.GROUPS_AT + 1 + 4 * BoltRenderer.MAX_GROUPS, "after the bolt groups");
        assertTrue(end <= StasisPost.SLOTS, "within the slots");
        assertTrue(FieldBounds.BASE % 4 == 0, "a vec4 of the block each");
        String s = DataSlotsTest.shader();
        assertTrue(s.contains("const int FIELD_BOX = " + FieldBounds.BASE + ";"), "stasis.fsh FIELD_BOX");
        assertTrue(s.contains("data(" + StasisPost.SKIP_SHIELDS + ") < 0.5") && s.contains("data(" + StasisPost.SKIP_RIFT_VOL + ") < 0.5"),
            "stasis.fsh tests the skip flags");
    }
}
