package org.erisia.stasis.client.profile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * GpuTimer's ring against a fake query pool that answers after a delay: results come back per frame and zone, a slot
 * still waiting is never written again (Vulkan's host reset), only written indices are read (GL), and unusable
 * timestamps (all zero, negative) are counted, not delivered.
 */
class GpuTimerTest {
    /** A pool whose timestamps become readable `lag` frames after they're written; time advances 1000 ticks a write. */
    static final class FakeQueries implements GpuTimer.Queries {
        final Map<Integer, Long> value = new HashMap<>();
        final Map<Integer, Integer> writtenAt = new HashMap<>();
        final Set<Integer> everWritten = new HashSet<>();
        final List<String> violations = new ArrayList<>();
        int frame, lag = 2;
        long clock;
        boolean zeros, backwards;
        boolean closed;

        @Override
        public void write(int index) {
            if (writtenAt.containsKey(index) && frame - writtenAt.get(index) < lag) violations.add("rewrote pending " + index);
            clock += 1000;
            value.put(index, zeros ? 0 : backwards ? -clock : clock);
            writtenAt.put(index, frame);
            everWritten.add(index);
        }

        @Override
        public OptionalLong[] read(int index, int count) {
            OptionalLong[] r = new OptionalLong[count];
            for (int i = 0; i < count; i++) {
                int k = index + i;
                if (!everWritten.contains(k)) violations.add("read unwritten " + k);
                r[i] = writtenAt.containsKey(k) && frame - writtenAt.get(k) >= lag ? OptionalLong.of(value.get(k)) : OptionalLong.empty();
            }
            return r;
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    static void frame(GpuTimer t, FakeQueries q, int tag, int... zones) {
        t.beginFrame(tag);
        for (int z : zones) t.begin(z);
        for (int i = zones.length - 1; i >= 0; i--) t.end(zones[i]);
        t.endFrame();
        q.frame++;
    }

    @Test
    void resultsArriveLaterTaggedAndScaled() {
        FakeQueries q = new FakeQueries();
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 2.0, got::add);
        for (int f = 0; f < 20; f++) frame(t, q, f, GpuTimer.FRAME, GpuTimer.PASS0 + 2);
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        assertTrue(got.size() >= 17, "most frames delivered: " + got.size());
        GpuTimer.Sample s = got.get(0);
        assertEquals(0, s.tag());
        // FRAME begins, PASS2 begins, PASS2 ends, FRAME ends: 1000 ticks apart, x2 ns
        assertEquals(6000, s.ns()[GpuTimer.FRAME]);
        assertEquals(2000, s.ns()[GpuTimer.PASS0 + 2]);
        assertEquals(-1, s.ns()[GpuTimer.LEVEL]);
        for (int i = 1; i < got.size(); i++) assertEquals(got.get(i - 1).tag() + 1, got.get(i).tag(), "in order");
        assertEquals(got.size(), t.good());
    }

    @Test
    void aSlowGpuSkipsFramesInsteadOfRewritingPendingSlots() {
        FakeQueries q = new FakeQueries();
        q.lag = GpuTimer.FRAMES + 3;   // longer than the ring
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 1.0, got::add);
        for (int f = 0; f < 60; f++) frame(t, q, f, GpuTimer.FRAME);
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        assertTrue(t.skipped() > 0);
        assertFalse(got.isEmpty());
    }

    @Test
    void neverAnswers() {
        FakeQueries q = new FakeQueries();
        q.lag = Integer.MAX_VALUE;
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 1.0, got::add);
        for (int f = 0; f < 30; f++) frame(t, q, -1, GpuTimer.FRAME);
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        assertEquals(0, t.read());
        assertEquals(GpuTimer.FRAMES, t.submitted());
        assertTrue(got.isEmpty());
    }

    /** Review of 040b9f6: a slot with only unclosed zones wasn't marked pending, so it was rewritten (Vulkan resets it). */
    @Test
    void aSlotWithOnlyUnclosedZonesStillWaitsForItsTimestamps() {
        FakeQueries q = new FakeQueries();
        q.lag = GpuTimer.FRAMES + 3;
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 1.0, got::add);
        for (int f = 0; f < 60; f++) {
            t.beginFrame(f);
            t.begin(GpuTimer.FRAME);   // never ended (an exception mid-frame)
            t.endFrame();
            q.frame++;
        }
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        assertTrue(t.incomplete() > 0);
        assertEquals(0, t.read(), "nothing measured, so not read");
        assertEquals(0, t.zero(), "and not an all-zero frame (the probe would call the timer unusable)");
        assertTrue(got.isEmpty());
    }

    @Test
    void aFrameWithoutEndFrameIsSealedByTheNextOne() {
        FakeQueries q = new FakeQueries();
        q.lag = GpuTimer.FRAMES + 3;
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 1.0, got::add);
        for (int f = 0; f < 60; f++) {
            t.beginFrame(f);
            t.begin(GpuTimer.FRAME);
            t.end(GpuTimer.FRAME);   // (no endFrame)
            q.frame++;
        }
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        assertFalse(got.isEmpty());
    }

    @Test
    void aSlotWhoseResultsNeverComeIsAbandonedAfterATimeout() {
        FakeQueries q = new FakeQueries();
        q.lag = Integer.MAX_VALUE;
        GpuTimer t = new GpuTimer(q, 1.0, s -> {
        });
        for (int f = 0; f < GpuTimer.ABANDON_FRAMES - 1; f++) frame(t, q, -1, GpuTimer.FRAME);
        assertEquals(0, t.abandoned());
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        for (int f = 0; f < 10; f++) frame(t, q, -1, GpuTimer.FRAME);
        assertTrue(t.abandoned() > 0);
        assertTrue(t.submitted() > GpuTimer.FRAMES, "the ring moves again");
    }

    @Test
    void zeroAndNegativeTimestampsAreCountedNotDelivered() {
        FakeQueries q = new FakeQueries();
        q.zeros = true;
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 1.0, got::add);
        for (int f = 0; f < 10; f++) frame(t, q, f, GpuTimer.FRAME);
        assertTrue(got.isEmpty());
        assertTrue(t.zero() > 0);
        assertEquals(0, t.good());

        FakeQueries q2 = new FakeQueries();
        q2.backwards = true;
        GpuTimer t2 = new GpuTimer(q2, 1.0, got::add);
        for (int f = 0; f < 10; f++) frame(t2, q2, f, GpuTimer.FRAME);
        assertTrue(got.isEmpty());
        assertTrue(t2.invalid() > 0);
    }

    @Test
    void zonesAreWrittenOncePerFrameAndUnfinishedOnesIgnored() {
        FakeQueries q = new FakeQueries();
        List<GpuTimer.Sample> got = new ArrayList<>();
        GpuTimer t = new GpuTimer(q, 1.0, got::add);
        t.beginFrame(7);
        t.begin(GpuTimer.FRAME);
        t.begin(GpuTimer.POST);
        t.end(GpuTimer.POST);
        t.begin(GpuTimer.POST);        // a second post in the same frame: ignored
        t.end(GpuTimer.POST);
        t.begin(GpuTimer.LEVEL);       // never ended: not read
        t.end(GpuTimer.MICRO);         // never begun: nothing
        t.end(GpuTimer.FRAME);
        t.endFrame();
        q.frame++;
        assertEquals(5, q.everWritten.size(), "frame x2, post x2, level begin");
        for (int f = 0; f < 4; f++) frame(t, q, -1);
        assertTrue(q.violations.isEmpty(), q.violations.toString());
        assertEquals(1, got.size());
        assertEquals(7, got.get(0).tag());
        assertEquals(-1, got.get(0).ns()[GpuTimer.LEVEL]);
        assertEquals(1000, got.get(0).ns()[GpuTimer.POST]);
        t.close();
        assertTrue(q.closed);
    }
}
