package org.erisia.stasis.client;

import org.joml.Matrix3d;
import org.joml.Matrix4f;
import org.joml.Vector3d;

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
 * Pure (JOML only), tested in FieldBoundsTest against rays cast through the screen as the shader casts them. Render
 * thread only: the work arrays are reused (up to 32 fields a frame, no garbage per field).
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

    /** One frame's matrix, prepared once (prepare), and the work arrays for each field's box. */
    static final class Work {
        /** Rows x, y and w of the matrix (xyz), as [row][col]. */
        final double[][] rows = new double[3][3];
        /** M3^-T, M3 the rows x, y and w (the planes' NDC half-planes); valid unless singular. */
        final Matrix3d invT = new Matrix3d();
        boolean singular;
        final Vector3d n = new Vector3d();
        final double[][] planes = new double[4][3];
        final double[] a = new double[3], ux = new double[3], uy = new double[3], bb = new double[4];
        /** The clipped polygon, ping-ponged: 4 corners, at most one more vertex per plane. */
        final double[] polyA = new double[32], polyB = new double[32];
        int count;
        double[] poly;
    }

    private static final Work RENDER = new Work();

    /**
     * Writes the boxes of field slots 0 .. n - 1 from the slots already written (centre, radius, column, stretch: the
     * shader's own numbers, eased radius and stretch, remnants and lulls included). fwd: the projection x view rotation
     * the slots' inverse [0..15] came from (StasisPost.viewProjection, no translation); the eye is the camera's fraction
     * [19..21].
     */
    static void fill(float[] d, int n, Matrix4f fwd) {
        Work wk = RENDER;
        boolean ok = prepare(fwd, wk);
        double ex = d[19], ey = d[20], ez = d[21];
        for (int i = 0; i < n && i < StasisPost.MAX_FIELDS; i++) {
            int o = StasisPost.FIELD_BASE + StasisPost.FIELD_STRIDE * i, s = o + StasisPost.STRETCH_OFF, b = BASE + 4 * i;
            if (!ok) {
                System.arraycopy(FULL, 0, d, b, 4);
                continue;
            }
            float kind = d[o + 6];
            boolean column = Math.abs(kind) > 0.5f && kind < 1.5f;   // (1 a column, -1 a lull; 2 a remnant is round)
            box(wk, d[o] - ex, d[o + 1] - ey, d[o + 2] - ez, d[o + 3], d[s], d[s + 1], d[s + 2], d[s + 3], column, d, b);
        }
    }

    /** One field's box (tests): see box(Work, ...). */
    static float[] box(Matrix4f m, double cx, double cy, double cz, double r, double e, double s, double w, double nn, boolean column) {
        Work wk = new Work();
        float[] out = new float[4];
        if (!prepare(m, wk)) return FULL.clone();
        box(wk, cx, cy, cz, r, e, s, w, nn, column, out, 0);
        return out;
    }

    /**
     * The matrix's rows x, y, w and the inverse transpose of their 3x3; false when it can't be used (a translation in
     * those rows: not a plain projection x rotation; or singular): then every box is the whole screen.
     */
    static boolean prepare(Matrix4f m, Work wk) {
        double[][] r = wk.rows;
        r[0][0] = m.m00(); r[0][1] = m.m10(); r[0][2] = m.m20();
        r[1][0] = m.m01(); r[1][1] = m.m11(); r[1][2] = m.m21();
        r[2][0] = m.m03(); r[2][1] = m.m13(); r[2][2] = m.m23();
        double scale = Math.abs(m.m00()) + Math.abs(m.m11()) + Math.abs(m.m23()) + Math.abs(m.m13()) + Math.abs(m.m03());
        if (Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m33()) > 1e-6 * scale) return false;
        // (JOML's Matrix3d takes columns: column j is (row x, row y, row w)[j])
        wk.invT.set(r[0][0], r[1][0], r[2][0], r[0][1], r[1][1], r[2][1], r[0][2], r[1][2], r[2][2]);
        double det = wk.invT.determinant();
        if (!(Math.abs(det) > 1e-12 * scale * scale * scale) || !Double.isFinite(det)) return false;
        wk.invT.invert().transpose();
        return true;
    }

    /**
     * The NDC box of one field into out[at .. at + 3]: centre (cx, cy, cz) from the eye, radius r, stretch east, south,
     * west, north (+x, +z, -x, -z; y is never stretched), column or not.
     */
    static void box(Work wk, double cx, double cy, double cz, double r, double e, double s, double w, double nn, boolean column,
                    float[] out, int at) {
        double reach = Math.max(1, Math.max(Math.max(e, w), Math.max(s, nn)));
        double R = r * reach * GROW + GROW_BLOCKS;
        if (!(Double.isFinite(cx) && Double.isFinite(cy) && Double.isFinite(cz) && Double.isFinite(R) && R > 0)) {
            System.arraycopy(FULL, 0, out, at, 4);
            return;
        }
        double[][] rows = wk.rows, planes = wk.planes;
        int np;
        if (column) {
            double D = Math.hypot(cx, cz);
            if (D <= R) {
                System.arraycopy(FULL, 0, out, at, 4);
                return;
            }
            double ax = cx / D, az = cz / D, sin = R / D, cos = Math.sqrt(Math.max(0, 1 - sin * sin));
            // (u = the horizontal perpendicular; n = a sin + u cos and a sin - u cos: the two touching vertical planes)
            double ux = -az, uz = ax;
            set(planes[0], ax * sin + ux * cos, 0, az * sin + uz * cos);
            set(planes[1], ax * sin - ux * cos, 0, az * sin - uz * cos);
            np = 2;
        } else {
            double L = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (L <= R) {
                System.arraycopy(FULL, 0, out, at, 4);
                return;
            }
            double[] a = wk.a;
            set(a, cx / L, cy / L, cz / L);
            double sin = R / L, cos = Math.sqrt(Math.max(0, 1 - sin * sin));
            // four planes touching the cone, turned towards the screen's x and y (the rows x and y, less their part along a)
            perp(rows[0], a, wk.ux);
            perp(rows[1], a, wk.uy);
            np = 0;
            for (int k = 0; k < 2; k++) {
                double[] u = k == 0 ? wk.ux : wk.uy;
                for (int sg = -1; sg <= 1; sg += 2)
                    set(planes[np++], a[0] * sin + sg * u[0] * cos, a[1] * sin + sg * u[1] * cos, a[2] * sin + sg * u[2] * cos);
            }
        }
        double[] bb = wk.bb;
        if (!clipScreen(wk, np, bb)) {
            System.arraycopy(NONE, 0, out, at, 4);
            return;
        }
        if (!column) {
            // the stretched box's corners, when all are well in front: their projections' box holds the field too
            double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
            boolean front = true;
            double g = GROW, gb = GROW_BLOCKS;
            for (int c = 0; c < 8; c++) {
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
                if (bb[2] < bb[0] || bb[3] < bb[1]) {
                    System.arraycopy(NONE, 0, out, at, 4);
                    return;
                }
            }
        }
        for (int k = 0; k < 4; k++) out[at + k] = (float) bb[k];
    }

    static void set(double[] v, double x, double y, double z) {
        v[0] = x;
        v[1] = y;
        v[2] = z;
    }

    /** u's part perpendicular to the unit vector a, normalised, into out (any perpendicular when u lies along a). */
    static void perp(double[] u, double[] a, double[] out) {
        double k = u[0] * a[0] + u[1] * a[1] + u[2] * a[2];
        set(out, u[0] - k * a[0], u[1] - k * a[1], u[2] - k * a[2]);
        double l = Math.sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2]);
        if (l < 1e-9) {
            if (Math.abs(a[1]) < 0.9) set(out, -a[2], 0, a[0]);
            else set(out, 1, 0, 0);
            k = out[0] * a[0] + out[1] * a[1] + out[2] * a[2];
            set(out, out[0] - k * a[0], out[1] - k * a[1], out[2] - k * a[2]);
            l = Math.sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2]);
        }
        set(out, out[0] / l, out[1] / l, out[2] / l);
    }

    /**
     * The screen square (with PAD) cut by the first np planes through the eye (n . dir >= 0): a pixel at NDC (x, y)
     * looks along dir = M3^-1 (x, y, 1) w with w > 0 (M3: the rows x, y, w; no translation), so n . dir >= 0 is the
     * half-plane (M3^-T n) . (x, y, 1) >= 0. The box (min x, min y, max x, max y) of what is left, PAD added, goes into
     * bb; false when nothing is left.
     */
    static boolean clipScreen(Work wk, int np, double[] bb) {
        double lim = 1 + PAD;
        double[] p = wk.polyA;
        p[0] = -lim; p[1] = -lim; p[2] = lim; p[3] = -lim; p[4] = lim; p[5] = lim; p[6] = -lim; p[7] = lim;
        wk.poly = p;
        wk.count = 4;
        for (int i = 0; i < np; i++) {
            double[] pl = wk.planes[i];
            Vector3d g = wk.invT.transform(wk.n.set(pl[0], pl[1], pl[2]));
            double len = Math.hypot(g.x, g.y);
            if (len < 1e-12) {
                if (g.z < 0) return false;   // (no pixel's ray is on its side)
                continue;
            }
            // (pushed out by PAD: the line's distance in NDC)
            clip(wk, g.x / len, g.y / len, g.z / len + PAD);
            if (wk.count == 0) return false;
        }
        double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        double[] q = wk.poly;
        for (int k = 0; k < wk.count; k++) {
            x0 = Math.min(x0, q[2 * k]);
            y0 = Math.min(y0, q[2 * k + 1]);
            x1 = Math.max(x1, q[2 * k]);
            y1 = Math.max(y1, q[2 * k + 1]);
        }
        bb[0] = x0 - PAD;
        bb[1] = y0 - PAD;
        bb[2] = x1 + PAD;
        bb[3] = y1 + PAD;
        return true;
    }

    /** Sutherland-Hodgman: the convex polygon's part where a x + b y + c >= 0 (into the other buffer). */
    static void clip(Work wk, double a, double b, double c) {
        double[] in = wk.poly, out = in == wk.polyA ? wk.polyB : wk.polyA;
        int n = wk.count, m = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double px = in[2 * i], py = in[2 * i + 1], qx = in[2 * j], qy = in[2 * j + 1];
            double fp = a * px + b * py + c, fq = a * qx + b * qy + c;
            if (fp >= 0) {
                out[2 * m] = px;
                out[2 * m + 1] = py;
                m++;
            }
            if ((fp >= 0) != (fq >= 0)) {
                double t = fp / (fp - fq);
                out[2 * m] = px + t * (qx - px);
                out[2 * m + 1] = py + t * (qy - py);
                m++;
            }
        }
        wk.poly = out;
        wk.count = m;
    }
}
