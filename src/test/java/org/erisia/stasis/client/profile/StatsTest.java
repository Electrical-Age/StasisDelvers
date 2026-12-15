package org.erisia.stasis.client.profile;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The profile's per-zone statistics: nearest-rank percentiles, mean, ms rounding, empty lists. */
class StatsTest {
    @Test
    void percentilesAreNearestRank() {
        Stats s = new Stats();
        for (int i = 100; i >= 1; i--) s.add(i * 1_000_000L);   // 1..100 ms, added out of order
        assertEquals(100, s.count());
        assertEquals(50e6, s.median());
        assertEquals(95e6, s.percentile(0.95));
        assertEquals(99e6, s.percentile(0.99));
        assertEquals(1e6, s.percentile(0));
        assertEquals(100e6, s.percentile(1));
        assertEquals(50.5e6, s.mean(), 1e-6);
        JsonObject j = s.json();
        assertEquals(100, j.get("n").getAsInt());
        assertEquals(50.0, j.get("median_ms").getAsDouble());
        assertEquals(95.0, j.get("p95_ms").getAsDouble());
        assertEquals(99.0, j.get("p99_ms").getAsDouble());
        assertEquals(50.5, j.get("mean_ms").getAsDouble());
        assertEquals(1.0, j.get("min_ms").getAsDouble());
        assertEquals(100.0, j.get("max_ms").getAsDouble());
    }

    @Test
    void smallAndEmpty() {
        Stats s = new Stats();
        assertTrue(Double.isNaN(s.median()));
        assertEquals(0, s.json().get("n").getAsInt());
        assertFalse(s.json().has("median_ms"));
        s.add(1_234_567);
        assertEquals(1_234_567, s.median());
        assertEquals(1.235, s.json().get("p99_ms").getAsDouble());
        // two samples: the median is the lower one (nearest rank), p95 the upper
        s.add(3_000_000);
        assertEquals(1_234_567, s.median());
        assertEquals(3_000_000, s.percentile(0.95));
    }

    @Test
    void growsPastItsFirstArray() {
        Stats s = new Stats();
        for (int i = 0; i < 1000; i++) s.add(i);
        assertEquals(1000, s.count());
        assertEquals(499, s.median());
    }
}
