package org.erisia.stasis.client.profile;

import com.google.gson.JsonObject;

import java.util.Arrays;

/**
 * A growable list of samples in nanoseconds and its summary for the profile JSON: count, median, p95, p99, mean, min,
 * max, in milliseconds. Percentiles are nearest-rank on the sorted samples (p = the value at ceil(p n) - 1), so a p99
 * of 100 frames is the second-worst one. Pure Java (unit-tested in StatsTest).
 */
public final class Stats {
    private long[] v = new long[64];
    private int n;

    public void add(long ns) {
        if (n == v.length) v = Arrays.copyOf(v, n * 2);
        v[n++] = ns;
    }

    public int count() {
        return n;
    }

    /** The p-quantile (0..1) in ns, nearest rank; NaN when empty. */
    public double percentile(double p) {
        if (n == 0) return Double.NaN;
        long[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        return s[rank(p, n)];
    }

    static int rank(double p, int n) {
        int r = (int) Math.ceil(p * n) - 1;
        return Math.max(0, Math.min(n - 1, r));
    }

    public double median() {
        return percentile(0.5);
    }

    public double mean() {
        if (n == 0) return Double.NaN;
        double sum = 0;
        for (int i = 0; i < n; i++) sum += v[i];
        return sum / n;
    }

    /** {n, median_ms, p95_ms, p99_ms, mean_ms, min_ms, max_ms}; only n when empty. */
    public JsonObject json() {
        JsonObject o = new JsonObject();
        o.addProperty("n", n);
        if (n == 0) return o;
        long[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        o.addProperty("median_ms", ms(s[rank(0.5, n)]));
        o.addProperty("p95_ms", ms(s[rank(0.95, n)]));
        o.addProperty("p99_ms", ms(s[rank(0.99, n)]));
        o.addProperty("mean_ms", Math.round(mean() / 1e3) / 1e3);
        o.addProperty("min_ms", ms(s[0]));
        o.addProperty("max_ms", ms(s[n - 1]));
        return o;
    }

    /** ns to ms with microsecond resolution (the JSON stays short). */
    static double ms(double ns) {
        return Math.round(ns / 1e3) / 1e3;
    }
}
