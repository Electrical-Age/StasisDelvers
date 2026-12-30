package org.erisia.stasis.client;

import java.util.ArrayList;
import java.util.List;

/**
 * The stasis rig's shape on the quad bike (Baughn 2026-12-30: "cables dragged round the bike"): a lattice mast a hand high on the
 * left of the front rack, and two loose turns of cable round the whole bike, held by copper-wound standoffs at the racks'
 * corners. Plain numbers, no game classes. In the bike's own frame: pixels, x to its right, y up from the ground, the front toward -z.
 */
final class StasisRigModel {
    /** What a face is made of. GLOW: the emitters, lit while the field is up. */
    enum Mat { CABLE, SLEEVE, COPPER, STEEL, GLOW }

    /** Four corners, counter-clockwise from outside, and the way it faces. */
    record Quad(Mat mat, double[][] at, double[] n) {
    }

    /** The standoffs' emitters. */
    static final double[][] STANDOFFS = {{-10.6, 24, -19.4}, {10.6, 24, -19.4}, {-12.2, 23.4, 22}, {12.2, 23.4, 22}};

    static final List<Quad> QUADS = build();

    private static List<Quad> build() {
        List<Quad> out = new ArrayList<>();
        // the mast: a foot on the rack, four legs drawn together, three braces round them, a wound neck and the emitter in its ring
        prism(out, Mat.STEEL, -6, -14.6, 4, Math.PI / 4, 20.2, 3.0, 20.9, 3.0);
        for (int i = 0; i < 4; i++) {
            double x = i % 2 == 0 ? -1 : 1, z = i < 2 ? -1 : 1;
            tube(out, Mat.STEEL, 0.28, 4, new double[][]{{-6 + 1.8 * x, 20.8, -14.6 + 1.8 * z}, {-6 + 0.8 * x, 27.2, -14.6 + 0.8 * z}});
        }
        for (double[] r : new double[][]{{22.6, 1.52}, {24.6, 1.2}, {26.4, 0.94}}) prism(out, Mat.STEEL, -6, -14.6, 4, Math.PI / 4, r[0], r[1] * 1.42 + 0.2, r[0] + 0.3, r[1] * 1.42 + 0.2);
        prism(out, Mat.STEEL, -6, -14.6, 8, 0, 27, 1.5, 27.5, 1.5);
        prism(out, Mat.COPPER, -6, -14.6, 8, 0, 27.5, 0.9, 28.9, 0.9);
        prism(out, Mat.GLOW, -6, -14.6, 6, 0, 28.9, 0.55, 29.7, 0.95, 30.7, 0.95, 31.6, 0.3);
        // the standoffs: a clamp, a wound core, the emitter
        for (double[] at : STANDOFFS) {
            double x = at[0], y = at[1], z = at[2];
            prism(out, Mat.STEEL, x, z, 6, 0, y - 5, 1.0, y - 4, 1.0);
            prism(out, Mat.COPPER, x, z, 8, 0, y - 4, 0.75, y - 1.3, 0.75);
            for (double k = 3.6; k > 1.4; k -= 0.7) prism(out, Mat.COPPER, x, z, 8, 0, y - k, 1.05, y - k + 0.4, 1.05);
            prism(out, Mat.GLOW, x, z, 6, 0, y - 1.3, 0.45, y - 0.5, 0.8, y + 0.2, 0.8, y + 0.8, 0.3);
        }
        // two turns round the bike, each hanging its own way between the standoffs; then the mast's lead
        loop(out, 0.55, 0, 0);
        loop(out, 0.42, 1.5, 0.75);
        tube(out, Mat.CABLE, 0.4, 5, smooth(new double[][]{{-6, 28.2, -14.6}, {-7.6, 27.6, -15.6}, {-9, 23.4, -17.4}, {-10.4, 20.9, -19}}, 4));
        return out;
    }

    /** One turn: over the brush guard, down each side past the fenders to the footboards and up again, and round behind under the cargo box. low: how much further it hangs; out: how much further out it lies. */
    private static void loop(List<Quad> quads, double r, double low, double out) {
        double[][] right = {{0, 18.6 - low, -23.3 - out}, {5, 18.9 - low, -23.1 - out}, {9.4, 20 - 0.5 * low, -21.2 - 0.6 * out}, {11.7, 20.6 - 0.5 * low, -18.6}, {14.6 + out, 19 - low, -15}, {15.7 + out, 15.5 - low, -9},
            {15.7 + out, 10.5 - low, -4.2}, {15.7 + out, 8.6 - low, 0}, {15.7 + out, 10.5 - low, 4.2}, {15.7 + out, 15.5 - low, 9.5}, {15.2 + out, 18.6 - low, 15}, {13.3 + 0.5 * out, 20 - 0.5 * low, 21.2},
            {11.6, 18.6 - low, 23.6 + 0.5 * out}, {6, 14.4 - low, 24 + out}, {0, 12.9 - low, 24.1 + out}};
        double[][] ring = new double[2 * right.length - 2][];
        for (int i = 0; i < right.length; i++) ring[i] = right[i];
        for (int i = 1; i < right.length - 1; i++) ring[ring.length - i] = new double[]{-right[i][0], right[i][1], right[i][2]};
        double[][] path = smoothRing(ring, 3);
        tubeRing(quads, Mat.CABLE, r, 6, path);
        // a sleeve every so often, where it is bound
        for (int i = 5; i < path.length; i += 15) tube(quads, Mat.SLEEVE, r + 0.18, 6, new double[][]{path[i], path[i + 1]});
    }

    // ---- shapes

    static double[] mix(double[] a, double[] b, double[] c, double[] d, double t) {   // (Catmull-Rom)
        double[] o = new double[3];
        for (int i = 0; i < 3; i++)
            o[i] = 0.5 * (2 * b[i] + (c[i] - a[i]) * t + (2 * a[i] - 5 * b[i] + 4 * c[i] - d[i]) * t * t + (3 * b[i] - a[i] - 3 * c[i] + d[i]) * t * t * t);
        return o;
    }

    static double[][] smoothRing(double[][] p, int steps) {
        int n = p.length;
        double[][] o = new double[n * steps][];
        for (int i = 0; i < n; i++) for (int k = 0; k < steps; k++) o[i * steps + k] = mix(p[(i + n - 1) % n], p[i], p[(i + 1) % n], p[(i + 2) % n], k / (double) steps);
        return o;
    }

    static double[][] smooth(double[][] p, int steps) {
        int n = p.length;
        double[][] o = new double[(n - 1) * steps + 1][];
        for (int i = 0; i < n - 1; i++) for (int k = 0; k < steps; k++) o[i * steps + k] = mix(p[Math.max(0, i - 1)], p[i], p[i + 1], p[Math.min(n - 1, i + 2)], k / (double) steps);
        o[o.length - 1] = p[n - 1];
        return o;
    }

    /** A tube along a path, its ends closed. */
    static void tube(List<Quad> out, Mat mat, double r, int sides, double[][] path) {
        sweep(out, mat, r, sides, path, false);
    }

    static void tubeRing(List<Quad> out, Mat mat, double r, int sides, double[][] path) {
        sweep(out, mat, r, sides, path, true);
    }

    private static void sweep(List<Quad> out, Mat mat, double r, int sides, double[][] path, boolean closed) {
        int n = path.length;
        double[][][] rings = new double[n][sides][];
        for (int i = 0; i < n; i++) {
            double[] d = unit(sub(path[closed ? (i + 1) % n : Math.min(n - 1, i + 1)], path[closed ? (i + n - 1) % n : Math.max(0, i - 1)]));
            // (one frame for the whole path: nothing here runs straight up but the legs)
            double[] side = unit(cross(d, Math.abs(d[1]) > 0.95 ? new double[]{1, 0, 0} : new double[]{0, 1, 0})), up = cross(side, d);
            for (int k = 0; k < sides; k++) {
                double a = 2 * Math.PI * k / sides, c = r * Math.cos(a), s = r * Math.sin(a);
                rings[i][k] = new double[]{path[i][0] + c * side[0] + s * up[0], path[i][1] + c * side[1] + s * up[1], path[i][2] + c * side[2] + s * up[2]};
            }
        }
        for (int i = 0; i < (closed ? n : n - 1); i++) for (int k = 0; k < sides; k++) {
            double[][] a = rings[i], b = rings[(i + 1) % n];
            quad(out, mat, a[k], b[k], b[(k + 1) % sides], a[(k + 1) % sides]);
        }
        if (closed) return;
        cap(out, mat, rings[0], true);
        cap(out, mat, rings[n - 1], false);
    }

    /** An upright piece of this many sides about (x, z): {y, radius} pairs from the bottom up, turned by a. */
    static void prism(List<Quad> out, Mat mat, double x, double z, int sides, double a, double... yr) {
        double[][][] rings = new double[yr.length / 2][sides][];
        for (int i = 0; i < rings.length; i++) for (int k = 0; k < sides; k++) {
            double t = a - 2 * Math.PI * k / sides;
            rings[i][k] = new double[]{x + yr[2 * i + 1] * Math.cos(t), yr[2 * i], z + yr[2 * i + 1] * Math.sin(t)};
        }
        for (int i = 0; i + 1 < rings.length; i++) for (int k = 0; k < sides; k++) quad(out, mat, rings[i][k], rings[i][(k + 1) % sides], rings[i + 1][(k + 1) % sides], rings[i + 1][k]);
        cap(out, mat, rings[0], true);
        cap(out, mat, rings[rings.length - 1], false);
    }

    private static void cap(List<Quad> out, Mat mat, double[][] ring, boolean start) {
        int n = ring.length;
        for (int k = 1; k + 1 < n; k += 2) {
            double[] a = ring[0], b = ring[k], c = ring[k + 1], d = ring[Math.min(n - 1, k + 2)];
            if (start) quad(out, mat, a, d, c, b);
            else quad(out, mat, a, b, c, d);
        }
    }

    private static void quad(List<Quad> out, Mat mat, double[] a, double[] b, double[] c, double[] d) {
        out.add(new Quad(mat, new double[][]{a, b, c, d}, unit(cross(sub(c, a), sub(d, b)))));
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] unit(double[] a) {
        double l = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        return new double[]{a[0] / l, a[1] / l, a[2] / l};
    }
}
