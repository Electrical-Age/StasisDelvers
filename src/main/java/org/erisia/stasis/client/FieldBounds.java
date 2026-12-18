package org.erisia.stasis.client;

import org.joml.Matrix4f;

/**
 * Each field's box on screen, for stasis.fsh's two field loops (the time-runs loop and the shield loop): a pixel outside
 * its field's box skips that field before the dozen slot reads and the span solve (GPU plan step 0, todo #810: Baughn
 * 1583614306237284444; Neon's review asked for both loops). Like the bolts' group boxes (BoltRenderer.groups).
 * <p>
 * A box must hold every pixel whose view ray meets the field (its shield hits, its eddy mist), and every pixel whose
 * scene point lies inside it (the colour kept). A box too big costs a little; one too small cuts a shield off. So:
 * <ul>
 * <li>a sphere or stretched field (and a frozen remnant): the cone of view directions that meet its bounding sphere,
 * bounded by four planes through the eye, cut against the screen; and where all eight corners of its stretched box are
 * in front of the eye, the box of their projections too (both hold the field, so their overlap does);</li>
 * <li>a column (infinite in y; a lull too): the wedge of directions between the two vertical planes through the eye that
 * touch its footprint's bounding circle, cut against the screen;</li>
 * <li>the eye inside (or within a hair of) the bounding sphere or footprint: the whole screen. Sky pixels take the eye's
 * place in the time-runs loop, so they need that too.</li>
 * </ul>
 * Pure (JOML only), tested in FieldBoundsTest against rays cast through the screen as the shader casts them.
 */
final class FieldBounds {
    private FieldBounds() {
    }

    /** The boxes' slots: BASE + 4i for field slot i (i < MAX_FIELDS): NDC min x, min y, max x, max y. 4960-5087. */
    static final int BASE = 4960;
    /** The whole screen (and more): no cull. An all-zero box (max not above min) means the same to the shader. */
    static final float[] FULL = {-2, -2, 2, 2};
    /** Nothing on screen: a real box (max above min) that no pixel lies in. */
    static final float[] NONE = {3, 3, 4, 4};
    /** Slack in NDC on every side (GPU float rounding of the rays; a few pixels at 1440p). */
    static final double PAD = 0.004;
    /** The bounding radius grows by this share and these blocks (float rounding of the slots, and the shell's last hair). */
    static final double GROW = 1.002, GROW_BLOCKS = 0.05;

    /**
     * Writes the boxes of field slots 0 .. n - 1 from the slots already written (centre, radius, column, stretch: the
     * shader's own numbers, eased radius and stretch, remnants and lulls included). fwd: the projection x view rotation
     * the slots' inverse [0..15] came from (StasisPost.viewProjection, no translation); the eye is the camera's fraction
     * [19..21].
     */
    static void fill(float[] d, int n, Matrix4f fwd) {
        double ex = d[19], ey = d[20], ez = d[21];
        for (int i = 0; i < n && i < StasisPost.MAX_FIELDS; i++) {
            int o = StasisPost.FIELD_BASE + StasisPost.FIELD_STRIDE * i, s = o + StasisPost.STRETCH_OFF;
            float kind = d[o + 6];
            boolean column = Math.abs(kind) > 0.5f && kind < 1.5f;   // (1 a column, -1 a lull; 2 a remnant is round)
            float[] b = box(fwd, d[o] - ex, d[o + 1] - ey, d[o + 2] - ez, d[o + 3], d[s], d[s + 1], d[s + 2], d[s + 3], column);
            System.arraycopy(b, 0, d, BASE + 4 * i, 4);
        }
    }

    /**
     * The NDC box of one field: centre (cx, cy, cz) from the eye, radius r, stretch east, south, west, north (+x, +z, -x,
     * -z; y is never stretched), column or not.
     */
    static float[] box(Matrix4f m, double cx, double cy, double cz, double r, double e, double s, double w, double nn, boolean column) {
        double reach = Math.max(1, Math.max(Math.max(e, w), Math.max(s, nn)));
        double R = r * reach * GROW + GROW_BLOCKS;
        if (!(Double.isFinite(cx) && Double.isFinite(cy) && Double.isFinite(cz) && Double.isFinite(R) && R > 0)) return FULL.clone();
        // rows x, y and w of the matrix (xyz); a translation there (not a plain projection x rotation) isn't handled
        double[][] rows = {{m.m00(), m.m10(), m.m20()}, {m.m01(), m.m11(), m.m21()}, {m.m03(), m.m13(), m.m23()}};
        double scale = Math.abs(m.m00()) + Math.abs(m.m11()) + Math.abs(m.m23()) + Math.abs(m.m13()) + Math.abs(m.m03());
        if (Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m33()) > 1e-6 * scale) return FULL.clone();
        double[][] invT = inverseTranspose(rows);
        if (invT == null) return FULL.clone();
        double[][] planes;
        if (column) {
            double D = Math.hypot(cx, cz);
            if (D <= R) return FULL.clone();
            double ax = cx / D, az = cz / D, sin = R / D, cos = Math.sqrt(Math.max(0, 1 - sin * sin));
            // (u = the horizontal perpendicular; n = a sin + u cos and a sin - u cos: the two touching vertical planes)
            double ux = -az, uz = ax;
            planes = new double[][]{{ax * sin + ux * cos, 0, az * sin + uz * cos}, {ax * sin - ux * cos, 0, az * sin - uz * cos}};
        } else {
            double L = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (L <= R) return FULL.clone();
            double[] a = {cx / L, cy / L, cz / L};
            double sin = R / L, cos = Math.sqrt(Math.max(0, 1 - sin * sin));
            // four planes touching the cone, turned towards the screen's x and y (the rows x and y, less their part along a)
            double[] ux = perp(rows[0], a), uy = perp(rows[1], a);
            planes = new double[4][];
            int k = 0;
            for (double[] u : new double[][]{ux, uy})
                for (int sg = -1; sg <= 1; sg += 2)
                    planes[k++] = new double[]{a[0] * sin + sg * u[0] * cos, a[1] * sin + sg * u[1] * cos, a[2] * sin + sg * u[2] * cos};
        }
        double[] bb = clipScreen(planes, invT);
        if (bb == null) return NONE.clone();
        if (!column) {
            // the stretched box's corners, when all are well in front: their projections' box holds the field too
            double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
            boolean front = true;
            double g = GROW, gb = GROW_BLOCKS;
            for (int c = 0; c < 8 && front; c++) {
                double px = cx + ((c & 1) == 0 ? -r * w * g - gb : r * e * g + gb);
                double py = cy + ((c & 2) == 0 ? -r * g - gb : r * g + gb);
                double pz = cz + ((c & 4) == 0 ? -r * nn * g - gb : r * s * g + gb);
                double cw = rows[2][0] * px + rows[2][1] * py + rows[2][2] * pz;
                if (!(cw > 1e-3)) {
                    front = false;
                    break;
                }
                double nx = (rows[0][0] * px + rows[0][1] * py + rows[0][2] * pz) / cw;
                double ny = (rows[1][0] * px + rows[1][1] * py + rows[1][2] * pz) / cw;
                x0 = Math.min(x0, nx);
                y0 = Math.min(y0, ny);
                x1 = Math.max(x1, nx);
                y1 = Math.max(y1, ny);
            }
            if (front) {
                bb[0] = Math.max(bb[0], x0 - PAD);
                bb[1] = Math.max(bb[1], y0 - PAD);
                bb[2] = Math.min(bb[2], x1 + PAD);
                bb[3] = Math.min(bb[3], y1 + PAD);
                if (bb[2] < bb[0] || bb[3] < bb[1]) return NONE.clone();
            }
        }
        return new float[]{(float) bb[0], (float) bb[1], (float) bb[2], (float) bb[3]};
    }

    /** u's part perpendicular to the unit vector a, normalised (any perpendicular when u lies along a). */
    static double[] perp(double[] u, double[] a) {
        double k = u[0] * a[0] + u[1] * a[1] + u[2] * a[2];
        double[] p = {u[0] - k * a[0], u[1] - k * a[1], u[2] - k * a[2]};
        double l = Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        if (l < 1e-9) {
            p = Math.abs(a[1]) < 0.9 ? new double[]{-a[2], 0, a[0]} : new double[]{1, 0, 0};
            k = p[0] * a[0] + p[1] * a[1] + p[2] * a[2];
            p = new double[]{p[0] - k * a[0], p[1] - k * a[1], p[2] - k * a[2]};
            l = Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        }
        return new double[]{p[0] / l, p[1] / l, p[2] / l};
    }

    /** The inverse transpose of the 3x3 rows (x, y, w of the matrix), or null when singular. */
    static double[][] inverseTranspose(double[][] a) {
        double c00 = a[1][1] * a[2][2] - a[1][2] * a[2][1], c01 = a[1][2] * a[2][0] - a[1][0] * a[2][2], c02 = a[1][0] * a[2][1] - a[1][1] * a[2][0];
        double det = a[0][0] * c00 + a[0][1] * c01 + a[0][2] * c02;
        if (!(Math.abs(det) > 1e-12)) return null;
        double c10 = a[0][2] * a[2][1] - a[0][1] * a[2][2], c11 = a[0][0] * a[2][2] - a[0][2] * a[2][0], c12 = a[0][1] * a[2][0] - a[0][0] * a[2][1];
        double c20 = a[0][1] * a[1][2] - a[0][2] * a[1][1], c21 = a[0][2] * a[1][0] - a[0][0] * a[1][2], c22 = a[0][0] * a[1][1] - a[0][1] * a[1][0];
        // (the cofactor matrix over det is the inverse's transpose)
        return new double[][]{{c00 / det, c01 / det, c02 / det}, {c10 / det, c11 / det, c12 / det}, {c20 / det, c21 / det, c22 / det}};
    }

    /**
     * The screen square (with PAD) cut by each plane through the eye (n . dir >= 0): a pixel at NDC (x, y) looks along
     * dir = M3^-1 (x, y, 1) w with w > 0 (M3: the rows x, y, w; no translation), so n . dir >= 0 is the half-plane
     * (M3^-T n) . (x, y, 1) >= 0. Returns the box (min x, min y, max x, max y) of what is left, PAD added, or null.
     */
    static double[] clipScreen(double[][] planes, double[][] invT) {
        double lim = 1 + PAD;
        double[][] poly = {{-lim, -lim}, {lim, -lim}, {lim, lim}, {-lim, lim}};
        for (double[] n : planes) {
            // g = M3^-T n
            double ga = invT[0][0] * n[0] + invT[0][1] * n[1] + invT[0][2] * n[2];
            double gb = invT[1][0] * n[0] + invT[1][1] * n[1] + invT[1][2] * n[2];
            double gc = invT[2][0] * n[0] + invT[2][1] * n[1] + invT[2][2] * n[2];
            double len = Math.hypot(ga, gb);
            if (len < 1e-12) {
                if (gc < 0) return null;   // (no pixel's ray is on its side)
                continue;
            }
            double off = gc / len + PAD;   // (pushed out by PAD: the line's distance in NDC)
            double na = ga / len, nb = gb / len;
            poly = clip(poly, na, nb, off);
            if (poly.length == 0) return null;
        }
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (double[] p : poly) {
            x0 = Math.min(x0, p[0]);
            y0 = Math.min(y0, p[1]);
            x1 = Math.max(x1, p[0]);
            y1 = Math.max(y1, p[1]);
        }
        return new double[]{x0 - PAD, y0 - PAD, x1 + PAD, y1 + PAD};
    }

    /** Sutherland-Hodgman: the convex polygon's part where a x + b y + c >= 0. */
    static double[][] clip(double[][] poly, double a, double b, double c) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (int i = 0; i < poly.length; i++) {
            double[] p = poly[i], q = poly[(i + 1) % poly.length];
            double fp = a * p[0] + b * p[1] + c, fq = a * q[0] + b * q[1] + c;
            if (fp >= 0) out.add(p);
            if ((fp >= 0) != (fq >= 0)) {
                double t = fp / (fp - fq);
                out.add(new double[]{p[0] + t * (q[0] - p[0]), p[1] + t * (q[1] - p[1])});
            }
        }
        return out.toArray(new double[0][]);
    }
}
