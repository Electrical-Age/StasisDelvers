package org.erisia.stasis.towergen;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Example;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Hull3 (joint hubs): closed, convex, holds every point, and the same hull whatever the order of the points. */
class Hull3PropertyTest {
    /** Random clouds (general position) and lattice clouds (duplicates, coplanar and collinear runs: the hard cases). */
    @Provide
    Arbitrary<double[]> clouds() {
        Arbitrary<double[]> random = Arbitraries.doubles().between(-2, 2).array(double[].class).ofMinSize(3).ofMaxSize(90)
            .filter(a -> a.length % 3 == 0);
        Arbitrary<double[]> lattice = Arbitraries.integers().between(0, 3).map(i -> i * 0.25).array(double[].class)
            .ofMinSize(3).ofMaxSize(90).filter(a -> a.length % 3 == 0);
        Arbitrary<double[]> flat = Arbitraries.doubles().between(-2, 2).array(double[].class).ofMinSize(6).ofMaxSize(60)
            .filter(a -> a.length % 3 == 0).map(a -> { for (int i = 2; i < a.length; i += 3) a[i] = 0.5 * a[i - 2] - a[i - 1]; return a; });
        return Arbitraries.oneOf(random, lattice, flat);
    }

    static double[] p(Hull3 h, int i) {
        return new double[]{h.xyz[3 * i], h.xyz[3 * i + 1], h.xyz[3 * i + 2]};
    }

    @Property(tries = 2000)
    void closedConvexAndHoldsEveryPoint(@ForAll("clouds") double[] in) {
        int m = in.length / 3;
        Hull3 h = Hull3.of(in, m);
        assertTrue(h.ok, "hull not ok");
        if (h.dim != 3) return;
        double tol = 1e-7;
        for (int i = 0; i < m; i++)
            assertTrue(h.contains(new double[]{in[3 * i], in[3 * i + 1], in[3 * i + 2]}, tol), "point " + i + " outside");
        // every directed edge has its reverse exactly once: a closed, consistently wound surface
        Map<Long, Integer> edges = new HashMap<>();
        Set<Integer> verts = new HashSet<>();
        for (int f = 0; f < h.nTri; f++)
            for (int k = 0; k < 3; k++) {
                int a = h.tri[3 * f + k], b = h.tri[3 * f + (k + 1) % 3];
                verts.add(a);
                edges.merge(((long) a << 32) | b, 1, Integer::sum);
            }
        for (var e : edges.entrySet()) {
            long rev = ((e.getKey() & 0xffffffffL) << 32) | (e.getKey() >>> 32);
            assertEquals(1, e.getValue(), "edge used twice the same way");
            assertEquals(1, edges.getOrDefault(rev, 0), "edge without its twin");
        }
        int V = verts.size(), E = edges.size() / 2, F = h.nTri;
        assertEquals(2, V - E + F, "Euler: V " + V + " E " + E + " F " + F);
        for (int f = 0; f < h.nTri; f++) {
            double nx = h.pl[4 * f], ny = h.pl[4 * f + 1], nz = h.pl[4 * f + 2];
            assertEquals(1, Math.sqrt(nx * nx + ny * ny + nz * nz), 1e-9, "unit normal");
            for (int k = 0; k < 3; k++) {
                double[] v = p(h, h.tri[3 * f + k]);
                assertEquals(h.pl[4 * f + 3], nx * v[0] + ny * v[1] + nz * v[2], 1e-7, "vertex on its face's plane");
            }
        }
    }

    static double volume(Hull3 h) {
        if (h.dim != 3) return 0;
        double v = 0;
        for (int f = 0; f < h.nTri; f++) {
            double[] a = p(h, h.tri[3 * f]), b = p(h, h.tri[3 * f + 1]), c = p(h, h.tri[3 * f + 2]);
            v += a[0] * (b[1] * c[2] - b[2] * c[1]) - a[1] * (b[0] * c[2] - b[2] * c[0]) + a[2] * (b[0] * c[1] - b[1] * c[0]);
        }
        return v / 6;
    }

    @Property(tries = 1000)
    void orderOfThePointsDoesNotMatter(@ForAll("clouds") double[] in, @ForAll long seed) {
        int m = in.length / 3;
        Integer[] perm = new Integer[m];
        for (int i = 0; i < m; i++) perm[i] = i;
        java.util.Collections.shuffle(java.util.Arrays.asList(perm), new java.util.Random(seed));
        double[] sh = new double[in.length];
        for (int i = 0; i < m; i++) System.arraycopy(in, 3 * perm[i], sh, 3 * i, 3);
        Hull3 a = Hull3.of(in, m), b = Hull3.of(sh, m);
        assertEquals(a.dim, b.dim);
        assertEquals(volume(a), volume(b), 1e-9);
        if (a.dim == 3) assertTrue(volume(a) > 0, "outward winding");
        if (a.dim == 2) assertEquals(a.poly.length, b.poly.length, "polygon corners");
    }

    /** A flat cloud: the given points, plus the origin repeated (as jqwik shrank them), in the given order. */
    static double[] flat(int zeros, double... pts) {
        double[] a = new double[3 * zeros + pts.length];
        System.arraycopy(pts, 0, a, 3 * zeros, pts.length);
        return a;
    }

    /**
     * Todo #122 (Baughn: "take a look at the ... property test"): orderOfThePointsDoesNotMatter failed for seed
     * 6958958309186360505 (and -4300465104733893565), "polygon corners expected 4 was 3". Flat clouds with three collinear
     * points on one side of the polygon: depending on the input order the middle one stayed a corner. The planar chain
     * compared an area to eps squared, and never tested the first point in (u, v) order, which rounding could pick
     * from the middle of a side across u. The exact corner count is asserted, for both orders.
     */
    @Example
    void collinearSideCornersDoNotDependOnOrder() {
        // seed 6958958309186360505, first shrink: origin on the side (0.01, 0, 0.005) .. (-0.02, 0, -0.01)
        corners(flat(14, 0.01, 0, 0.005, -0.02, 0, -0.01, -0.02, 0.01, -0.02), 1, 3);
        // the same seed after the chain fix: (-0.02, 0.01, -0.02) in the middle of a side across u
        corners(flat(14, -0.02, 0, -0.01, -0.02, 0.01, -0.02, -0.02, 0.02, -0.03), 1, 3);
        // seed -4300465104733893565: (0, 0.01, -0.01) on the side from the origin to (0, 0.07, -0.07)
        corners(flat(2, -0.01, 0, -0.005, 0, 0.01, -0.01, 0, 0.07, -0.07, -0.01, 0.01, -0.015), 2, 4);
        // seed 5072246736757574251: the corner (-0.04, 0, -0.02) was lost, and two points on its sides became corners
        corners(flat(7, -0.04, 0, -0.02, -0.04, 0.01, -0.03, 0.01, 0, 0.005, -0.04, 0.04, -0.06), 2, 3);
    }

    /** Grid points in a tilted plane, where many lie on one side: the corners are those of the exact hull in integers. */
    @Property(tries = 2000)
    void flatGridsHaveTheExactCorners(@ForAll("grids") List<List<Integer>> pts) {
        double[] in = new double[3 * pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            in[3 * i] = pts.get(i).get(0) * 0.01;
            in[3 * i + 1] = pts.get(i).get(1) * 0.01;
            in[3 * i + 2] = 0.5 * in[3 * i] - in[3 * i + 1];
        }
        Set<List<Integer>> exact = new HashSet<>();
        for (var p : pts) if (isCorner(p, pts)) exact.add(p);
        Hull3 h = Hull3.of(in, pts.size());
        Set<List<Integer>> got = new HashSet<>();
        if (h.dim == 2) for (int i : h.poly) got.add(List.of((int) Math.round(h.x(i) * 100), (int) Math.round(p(h, i)[1] * 100)));
        assertEquals(exact.size() < 3 ? Set.of() : exact, got);
        if (h.dim == 2) turnsLeft(h);
    }

    /** Points a few eps apart: still one simple polygon, counter-clockwise, with every point inside it. */
    @Property(tries = 2000)
    void flatNearDuplicatesGiveAPolygon(@ForAll long seed) {
        java.util.Random r = new java.util.Random(seed);
        int m = 3 + r.nextInt(10);
        double[] in = new double[3 * m];
        for (int i = 0; i < m; i++) {
            boolean twin = i > 0 && r.nextBoolean();
            int of = twin ? r.nextInt(i) : 0;
            for (int c = 0; c < 2; c++) in[3 * i + c] = twin ? in[3 * of + c] + (r.nextDouble() - 0.5) * 1e-8 : r.nextDouble() * 2 - 1;
            in[3 * i + 2] = 0.5 * in[3 * i] - in[3 * i + 1];
        }
        Hull3 h = Hull3.of(in, m);
        if (h.dim == 2) turnsLeft(h);
    }

    @Example
    void flatCornersWithinEpsOfTheirNeighbours() {
        // a blunt tip, farthest from the first point, within eps of the chord past it
        Hull3 h = Hull3.of(new double[]{0, 0, 0, 1, 0, 0, 0.9999999995, -3e-5, 0, 0.9999999995, 3e-5, 0, 0.5, 0, 0}, 5);
        assertEquals(3, h.poly.length);
        turnsLeft(h);
        // two points 1.4 eps apart at one corner
        turnsLeft(Hull3.of(new double[]{-0.49657130504603386, -0.05845460260804159, -0.18983104991497535,
            -1.11005181000457, 0.8762334051248076, -1.4312593101270927, -1.1100518114537166, 0.8762334041726032, -1.4312593098994615,
            -0.6134805088851796, 0.9346880051090084, -1.2414282595515982}, 4));
    }

    /** dim 2: a polygon convex within a few eps, counter-clockwise about the normal, no corner twice, and no point more than a few eps outside. */
    static void turnsLeft(Hull3 h) {
        assertEquals(2, h.dim);
        int m = h.poly.length;
        assertEquals(m, java.util.Arrays.stream(h.poly).distinct().count(), "a corner twice");
        for (int j = 0; j < m; j++) {
            double[] a = p(h, h.poly[j]), side = V.sub(p(h, h.poly[(j + 1) % m]), a), in = V.unit(V.cross(h.normal, side));
            for (int i = 0; i < h.n; i++)
                assertTrue(V.dot(in, V.sub(p(h, i), a)) >= -5 * h.eps, "point " + i + " outside side " + j);
        }
    }

    @Provide
    Arbitrary<List<List<Integer>>> grids() {
        return Arbitraries.integers().between(1, 8).flatMap(r ->
            Arbitraries.integers().between(-r, r).list().ofSize(2).list().ofMinSize(3).ofMaxSize(14));
    }

    /** p is a corner unless it lies in a triangle or on a segment of the other points (exact integers). */
    static boolean isCorner(List<Integer> p, List<List<Integer>> pts) {
        for (var a : pts)
            for (var b : pts) {
                if (a.equals(p) || b.equals(p)) continue;
                long ab = turn(p, a, b);
                if (ab == 0 && dot(p, a, b) < 0) return false;                       // between a and b
                if (ab > 0) for (var c : pts)
                    if (!c.equals(p) && turn(p, b, c) > 0 && turn(p, c, a) > 0) return false;   // strictly inside a b c
            }
        return true;
    }

    static long turn(List<Integer> o, List<Integer> a, List<Integer> b) {
        return (long) (a.get(0) - o.get(0)) * (b.get(1) - o.get(1)) - (long) (a.get(1) - o.get(1)) * (b.get(0) - o.get(0));
    }

    static long dot(List<Integer> o, List<Integer> a, List<Integer> b) {
        return (long) (a.get(0) - o.get(0)) * (b.get(0) - o.get(0)) + (long) (a.get(1) - o.get(1)) * (b.get(1) - o.get(1));
    }

    static void corners(double[] in, long seed, int expected) {
        int m = in.length / 3;
        Integer[] perm = new Integer[m];
        for (int i = 0; i < m; i++) perm[i] = i;
        java.util.Collections.shuffle(java.util.Arrays.asList(perm), new java.util.Random(seed));
        double[] sh = new double[in.length];
        for (int i = 0; i < m; i++) System.arraycopy(in, 3 * perm[i], sh, 3 * i, 3);
        Hull3 a = Hull3.of(in, m), b = Hull3.of(sh, m);
        assertEquals(2, a.dim);
        assertEquals(2, b.dim);
        assertEquals(expected, a.poly.length, "corners in the given order");
        assertEquals(expected, b.poly.length, "corners shuffled");
    }

    @Property(tries = 300)
    void degenerateCloudsGiveNothingOrAPolygon(@ForAll @net.jqwik.api.constraints.IntRange(min = 1, max = 20) int m, @ForAll long seed) {
        java.util.Random r = new java.util.Random(seed);
        double[] line = new double[3 * m];
        for (int i = 0; i < m; i++) { double t = r.nextDouble(); line[3 * i] = t; line[3 * i + 1] = 2 * t; line[3 * i + 2] = -t; }
        Hull3 h = Hull3.of(line, m);
        assertTrue(h.ok && h.dim < 2, "collinear: dim " + h.dim);
    }
}
