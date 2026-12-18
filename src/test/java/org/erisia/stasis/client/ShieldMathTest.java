package org.erisia.stasis.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shield shader's cheap wins (GPU plan step 0) change nothing on screen: stasis.fsh's FACE_N constants are the faces'
 * normalised centres from its own ICO and FACES; hexCell picking the lattice points by cosine (acos for the final two
 * only) gives what picking them by acos gave; and fieldSpan's round fast path gives the general path's span. Ports in
 * float, as the GPU computes; ICO, FACES and FACE_N are read from the shader.
 */
class ShieldMathTest {
    static float[][] vecs(String s, String name, String type) {
        Matcher m = Pattern.compile("const " + type + " " + name + "\\[\\d+\\] = " + type + "\\[\\d+\\]\\((.*?)\\);", Pattern.DOTALL).matcher(s);
        assertTrue(m.find(), name + " in stasis.fsh");
        Matcher v = Pattern.compile(type + "\\(([^)]*)\\)").matcher(m.group(1));
        List<float[]> out = new ArrayList<>();
        while (v.find()) {
            String[] p = v.group(1).split(",");
            float[] f = new float[3];
            for (int k = 0; k < 3; k++) f[k] = Float.parseFloat(p[k].trim());
            out.add(f);
        }
        return out.toArray(new float[0][]);
    }

    static float[][] ICO, FACE_N;
    static int[][] FACES;

    static void load() throws IOException {
        if (ICO != null) return;
        String s = DataSlotsTest.shader();
        ICO = vecs(s, "ICO", "vec3");
        FACE_N = vecs(s, "FACE_N", "vec3");
        float[][] f = vecs(s, "FACES", "ivec3");
        FACES = new int[f.length][3];
        for (int i = 0; i < f.length; i++) for (int k = 0; k < 3; k++) FACES[i][k] = (int) f[i][k];
    }

    static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static float[] norm(float[] a) {
        float l = (float) Math.sqrt(dot(a, a));
        return new float[]{a[0] / l, a[1] / l, a[2] / l};
    }

    static float[] add3(float[] a, float[] b, float[] c) {
        return new float[]{a[0] + b[0] + c[0], a[1] + b[1] + c[1], a[2] + b[2] + c[2]};
    }

    @Test
    void faceNormalsAreTheFacesCentres() throws IOException {
        load();
        assertEquals(12, ICO.length);
        assertEquals(20, FACES.length);
        assertEquals(20, FACE_N.length);
        for (int i = 0; i < 20; i++) {
            float[] c = norm(add3(ICO[FACES[i][0]], ICO[FACES[i][1]], ICO[FACES[i][2]]));
            assertArrayEquals(c, FACE_N[i], 2e-7f, "FACE_N[" + i + "]");
        }
    }

    /** stasis.fsh hexCell: {gap, centre x, y, z} (the hash of the centre is the same function of the same centre). */
    static float[] hexCell(float[] n, float f, boolean byCosine) {
        int best = 0;
        float bd = -2;
        for (int i = 0; i < 20; i++) {
            float d = dot(n, byCosine ? FACE_N[i] : norm(add3(ICO[FACES[i][0]], ICO[FACES[i][1]], ICO[FACES[i][2]])));
            if (d > bd) {
                bd = d;
                best = i;
            }
        }
        float[] A = ICO[FACES[best][0]], B = ICO[FACES[best][1]], C = ICO[FACES[best][2]];
        float[] cn = byCosine ? FACE_N[best] : norm(add3(A, B, C));
        float k = dot(A, cn) / dot(n, cn);
        float[] p = {n[0] * k, n[1] * k, n[2] * k};
        float[] v0 = {B[0] - A[0], B[1] - A[1], B[2] - A[2]}, v1 = {C[0] - A[0], C[1] - A[1], C[2] - A[2]}, v2 = {p[0] - A[0], p[1] - A[1], p[2] - A[2]};
        float d00 = dot(v0, v0), d01 = dot(v0, v1), d11 = dot(v1, v1), d20 = dot(v2, v0), d21 = dot(v2, v1);
        float den = d00 * d11 - d01 * d01;
        float wb = (d11 * d20 - d01 * d21) / den, wc = (d00 * d21 - d01 * d20) / den;
        float gi = wb * f, gj = wc * f;
        float fi = (float) Math.floor(gi), fj = (float) Math.floor(gj);
        float d1 = 9, d2 = 9, c1 = -2, c2 = -2;
        float[] q1 = n;
        for (int a = -1; a <= 2; a++)
            for (int b = -1; b <= 2; b++) {
                float i = fi + a, j = fj + b;
                float wa = f - i - j;
                float[] q = norm(new float[]{A[0] * wa + B[0] * i + C[0] * j, A[1] * wa + B[1] * i + C[1] * j, A[2] * wa + B[2] * i + C[2] * j});
                float cq = Math.max(-1, Math.min(1, dot(q, n)));
                if (byCosine) {
                    if (cq > c1) {
                        c2 = c1;
                        c1 = cq;
                        q1 = q;
                    } else if (cq > c2) c2 = cq;
                } else {
                    float d = (float) Math.acos(cq);
                    if (d < d1) {
                        d2 = d1;
                        d1 = d;
                        q1 = q;
                    } else if (d < d2) d2 = d;
                }
            }
        float gap = byCosine ? (float) Math.acos(c2) - (float) Math.acos(c1) : d2 - d1;
        return new float[]{gap, q1[0], q1[1], q1[2]};
    }

    @Test
    void hexCellByCosineIsTheSameCell() throws IOException {
        load();
        Random rnd = new Random(624);
        int n = 200_000, otherCentre = 0;
        float worst = 0;
        for (int k = 0; k < n; k++) {
            float[] v = norm(new float[]{(float) rnd.nextGaussian(), (float) rnd.nextGaussian(), (float) rnd.nextGaussian()});
            float f = Math.max(4, (float) Math.floor((1 + 120 * rnd.nextFloat()) / 2.3f + 0.5f));
            float[] a = hexCell(v, f, false), b = hexCell(v, f, true);
            worst = Math.max(worst, Math.abs(a[0] - b[0]));
            if (a[1] != b[1] || a[2] != b[2] || a[3] != b[3]) otherCentre++;
        }
        // (the gap in radians; times a radius of 100 blocks, 1e-5 is a thousandth of a block)
        assertTrue(worst < 1e-5f, "largest gap difference " + worst);
        // a different cell only where two lattice points are equally near (on a cell's edge, where the gap is 0)
        assertTrue(otherCentre <= n / 10_000, otherCentre + " of " + n + " in another cell");
    }

    /** stasis.fsh fieldSpan's fast path (stretch all 1): the plain sphere. */
    static boolean sphere(double[] oc, double[] v, double r, double[] t) {
        float aa = (float) (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]), b = (float) (oc[0] * v[0] + oc[1] * v[1] + oc[2] * v[2]);
        float cc = (float) (oc[0] * oc[0] + oc[1] * oc[1] + oc[2] * oc[2] - r * r), disc = b * b - aa * cc;
        if (disc <= 0) return false;
        float sq = (float) Math.sqrt(disc);
        t[0] = (-b - sq) / aa;
        t[1] = (-b + sq) / aa;
        return t[1] > t[0];
    }

    @Test
    void roundFieldSpanIsTheGeneralOne() {
        Random rnd = new Random(233);
        double[] one = {1, 1, 1, 1}, ta = new double[2], tb = new double[2];
        for (int k = 0; k < 100_000; k++) {
            double r = 1 + 60 * rnd.nextDouble();
            double[] oc = {(rnd.nextDouble() - 0.5) * 6 * r, (rnd.nextDouble() - 0.5) * 6 * r, (rnd.nextDouble() - 0.5) * 6 * r};
            double[] v = {rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()};
            if (rnd.nextInt(4) == 0) {   // (a column: the ray's xz, not unit)
                oc[1] = 0;
                v[1] = 0;
            } else {
                double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                for (int j = 0; j < 3; j++) v[j] /= l;
            }
            if (rnd.nextInt(20) == 0) v[rnd.nextBoolean() ? 0 : 2] = 0;   // (rays along a quarter's border)
            boolean a = FieldBoundsTest.span(oc, v, r, one, ta), b = sphere(oc, v, r, tb);
            double l = Math.sqrt(oc[0] * oc[0] + oc[1] * oc[1] + oc[2] * oc[2]) + r;
            // (a ray grazing the sphere may fall either side in float)
            if (a != b) {
                double tm = -(oc[0] * v[0] + oc[1] * v[1] + oc[2] * v[2]) / (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                double gx = oc[0] + v[0] * tm, gy = oc[1] + v[1] * tm, gz = oc[2] + v[2] * tm;
                assertEquals(r, Math.sqrt(gx * gx + gy * gy + gz * gz), 1e-3 * r, "only a grazing ray differs");
                continue;
            }
            if (!a) continue;
            assertEquals(ta[0], tb[0], 1e-4 * l, "entry");
            assertEquals(ta[1], tb[1], 1e-4 * l, "exit");
        }
    }
}
