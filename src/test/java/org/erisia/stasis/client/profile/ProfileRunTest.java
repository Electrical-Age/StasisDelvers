package org.erisia.stasis.client.profile;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The profiler's phase sequencing against a fake host whose "state" is what apply() changed: each phase waits for its
 * state to take effect, settles, measures; failures and skips go on to the next phase; and however the run ends
 * (done, cancelled at any point, a throwing host) the host is restored exactly once and left as it started.
 */
class ProfileRunTest {
    static final class FakeHost implements ProfileRun.Host {
        long now;
        /** The state apply sets ("" = as found). */
        String state = "";
        int restores;
        /** Frames until a newly applied state reads ready. */
        int readyAfter = 2, sinceApply;
        String failApply, skipApply, failReady, neverReady;
        boolean failRestore;
        final List<String> log = new ArrayList<>();

        @Override
        public long nowMs() {
            return now;
        }

        @Override
        public String apply(ProfileRun.Spec s) throws Exception {
            log.add("apply " + s.name());
            if (s.name().equals(failApply)) throw new IllegalStateException("boom");
            if (s.name().equals(skipApply)) return "not here";
            state = s.name();
            sinceApply = 0;
            return null;
        }

        @Override
        public boolean ready(ProfileRun.Spec s) {
            if (s.name().equals(failReady)) throw new IllegalStateException("ready boom");
            if (s.name().equals(neverReady)) return false;
            return ++sinceApply > readyAfter;
        }

        @Override
        public void restore() {
            restores++;
            state = "";
            if (failRestore) throw new IllegalStateException("restore boom");
        }
    }

    static List<ProfileRun.Spec> specs() {
        return List.of(
            new ProfileRun.Spec("probe", ProfileRun.Kind.PROBE, null, 0, 0),
            new ProfileRun.Spec("live", ProfileRun.Kind.LIVE, "ubo", 1000, 5000),
            new ProfileRun.Spec("off", ProfileRun.Kind.OFF, null, 1000, 3000),
            new ProfileRun.Spec("live_texture", ProfileRun.Kind.LIVE, "texture", 1000, 5000),
            new ProfileRun.Spec("micro_alu", ProfileRun.Kind.MICRO, "alu", 1000, 1000));
    }

    /** Runs frames 16 ms apart until finished (or a frame budget); returns the tags seen per frame. */
    static List<Integer> drive(ProfileRun r, FakeHost h, int maxFrames) {
        List<Integer> tags = new ArrayList<>();
        for (int f = 0; f < maxFrames && !r.finished(); f++) {
            r.frame();
            r.countFrame();
            tags.add(r.measuringTag());
            h.now += 16;
        }
        return tags;
    }

    @Test
    void runsEveryPhaseInOrderAndRestoresOnce() {
        FakeHost h = new FakeHost();
        ProfileRun r = new ProfileRun(specs(), h, 8000);
        List<Integer> tags = drive(r, h, 10_000);
        assertEquals(ProfileRun.Stage.DONE, r.stage());
        assertEquals(1, h.restores);
        assertEquals("", h.state);
        assertEquals(List.of("apply probe", "apply live", "apply off", "apply live_texture", "apply micro_alu"), h.log);
        for (ProfileRun.Phase p : r.phases()) {
            assertNull(p.error, p.spec.name());
            assertNull(p.skipped, p.spec.name());
        }
        ProfileRun.Phase live = r.phases().get(1);
        assertTrue(live.measuredMs >= 5000 && live.measuredMs < 5100, "measured " + live.measuredMs);
        assertTrue(live.frames >= 300 && live.frames <= 320, "frames " + live.frames);
        assertFalse(r.phases().get(0).measured(), "the probe measures nothing");
        // measuring tags appear in phase order, never the probe's
        int last = -1;
        for (int t : tags) {
            if (t < 0) continue;
            assertTrue(t >= last && t >= 1, "tag " + t + " after " + last);
            last = t;
        }
        assertEquals(4, last);
    }

    @Test
    void waitsForTheStateAndSettlesBeforeMeasuring() {
        FakeHost h = new FakeHost();
        h.readyAfter = 30;   // e.g. a new chain compiling
        ProfileRun r = new ProfileRun(specs(), h, 8000);
        int firstMeasure = -1;
        for (int f = 0; f < 200; f++) {
            r.frame();
            if (r.measuringTag() == 1) {
                firstMeasure = f;
                break;
            }
            h.now += 16;
        }
        // probe: ready on its 31st check; live: the same, then 1000 ms of settling (63 frames)
        assertTrue(firstMeasure >= 30 + 30 + 62, "measured from frame " + firstMeasure);
        assertTrue(r.phases().get(1).waitedMs >= 30 * 16);
    }

    @Test
    void failuresAndSkipsGoOnToTheNextPhase() {
        FakeHost h = new FakeHost();
        h.failApply = "off";
        h.skipApply = "micro_alu";
        h.neverReady = "live_texture";
        ProfileRun r = new ProfileRun(specs(), h, 2000);
        drive(r, h, 10_000);
        assertEquals(ProfileRun.Stage.DONE, r.stage());
        assertTrue(r.phases().get(2).error.startsWith("setup: "), r.phases().get(2).error);
        assertTrue(r.phases().get(3).error.contains("didn't take effect"), r.phases().get(3).error);
        assertEquals("not here", r.phases().get(4).skipped);
        assertTrue(r.phases().get(1).measured());
        assertEquals(1, h.restores);

        FakeHost h2 = new FakeHost();
        h2.failReady = "live";
        ProfileRun r2 = new ProfileRun(specs(), h2, 2000);
        drive(r2, h2, 10_000);
        assertTrue(r2.phases().get(1).error.startsWith("ready: "));
        assertTrue(r2.phases().get(2).measured());
        assertEquals(1, h2.restores);
    }

    @Test
    void cancelAtAnyFrameRestoresOnceAndLeavesTheHostAsFound() {
        // a full run is ~1300 frames; cancel at each of a spread of points
        for (int at = 0; at < 1400; at += 37) {
            FakeHost h = new FakeHost();
            ProfileRun r = new ProfileRun(specs(), h, 8000);
            for (int f = 0; f < at && !r.finished(); f++) {
                r.frame();
                h.now += 16;
            }
            boolean wasDone = r.finished();
            r.cancel("test");
            r.cancel("again");
            r.frame();
            assertEquals(1, h.restores, "restores at frame " + at);
            assertEquals("", h.state, "state at frame " + at);
            assertTrue(r.finished());
            if (!wasDone) {
                assertEquals(ProfileRun.Stage.CANCELLED, r.stage());
                assertEquals("test", r.cancelReason());
            }
        }
    }

    @Test
    void cancelDuringMeasureMarksThePhase() {
        FakeHost h = new FakeHost();
        ProfileRun r = new ProfileRun(specs(), h, 8000);
        while (r.measuringTag() != 1) {
            r.frame();
            h.now += 16;
        }
        r.markMoved();
        r.cancel("a screen opened");
        ProfileRun.Phase live = r.phases().get(1);
        assertNotNull(live.error);
        assertTrue(live.error.contains("a screen opened"));
        assertTrue(live.moved);
        assertEquals(-1, r.measuringTag());
    }

    @Test
    void aThrowingRestoreIsRecordedNotThrown() {
        FakeHost h = new FakeHost();
        h.failRestore = true;
        ProfileRun r = new ProfileRun(specs(), h, 8000);
        drive(r, h, 10_000);
        assertEquals(ProfileRun.Stage.DONE, r.stage());
        assertEquals(1, h.restores);
        assertEquals(1, r.errors().size());
        assertTrue(r.errors().get(0).startsWith("restore: "));
    }

    @Test
    void drainsAfterRestoringSoLateResultsStillLand() {
        FakeHost h = new FakeHost();
        ProfileRun r = new ProfileRun(specs(), h, 8000);
        while (r.stage() != ProfileRun.Stage.DRAIN) {
            r.frame();
            h.now += 16;
        }
        assertEquals(1, h.restores, "restored before the drain");
        assertNotNull(r.byTag(4), "the last phase's late samples still have a home");
        h.now += ProfileRun.DRAIN_MS;
        r.frame();
        assertEquals(ProfileRun.Stage.DONE, r.stage());
    }

    @Test
    void aPhaseThatFailsWhileRunningCostsOnlyThatPhase() {
        FakeHost h = new FakeHost();
        ProfileRun r = new ProfileRun(specs(), h, 8000);
        while (r.measuringTag() != 2) {
            r.frame();
            h.now += 16;
        }
        r.failCurrent("draw: boom");
        r.frame();
        assertEquals("draw: boom", r.phases().get(2).error);
        assertFalse(r.phases().get(2).measured());
        drive(r, h, 10_000);
        assertEquals(ProfileRun.Stage.DONE, r.stage());
        assertTrue(r.phases().get(3).measured());
        assertTrue(r.phases().get(4).measured());
        assertEquals(1, h.restores);
    }
}
