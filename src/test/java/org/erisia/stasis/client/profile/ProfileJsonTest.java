package org.erisia.stasis.client.profile;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.erisia.stasis.client.report.Redactor;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The profile file's shape (schema 1: id, created, system, timer, phases, micro, errors), that every string in it is
 * redacted, that it gzips to what ProfileUpload expects (1f 8b), the chat summary, and the pass-name parsing the
 * per-pass hook relies on.
 */
class ProfileJsonTest {
    static ProfileRun finishedRun(boolean gpu) {
        return finishedRun(name -> gpu);
    }

    /** gpuIn: the phases (by name) the GPU timer worked in. */
    static ProfileRun finishedRun(java.util.function.Predicate<String> gpuIn) {
        List<ProfileRun.Spec> specs = List.of(
            new ProfileRun.Spec("live", ProfileRun.Kind.LIVE, "ubo", 0, 10),
            new ProfileRun.Spec("off", ProfileRun.Kind.OFF, null, 0, 10),
            new ProfileRun.Spec("live_texture", ProfileRun.Kind.LIVE, "texture", 0, 10),
            new ProfileRun.Spec("live_ubo_again", ProfileRun.Kind.LIVE, "ubo", 0, 10),
            new ProfileRun.Spec("micro_alu", ProfileRun.Kind.MICRO, "alu", 0, 10),
            new ProfileRun.Spec("micro_ubo_dynamic", ProfileRun.Kind.MICRO, "ubo_dynamic", 0, 10));
        long[] now = {0};
        ProfileRun r = new ProfileRun(specs, new ProfileRun.Host() {
            public long nowMs() {
                return now[0];
            }

            public String apply(ProfileRun.Spec s) {
                if (s.name().equals("micro_ubo_dynamic")) throw new IllegalStateException("shader didn't compile");
                return null;
            }

            public boolean ready(ProfileRun.Spec s) {
                return true;
            }

            public void restore() {
            }
        }, 1000);
        while (!r.finished()) {
            r.frame();
            int tag = r.measuringTag();
            ProfileRun.Phase p = r.byTag(tag);
            if (p != null) {
                // the Stasis passes cost 2 ms on UBO, 1 ms on the texture, nothing when off
                long pass = p.spec.kind() == ProfileRun.Kind.OFF ? -1 : "texture".equals(p.spec.arg()) ? 500_000 : 1_000_000;
                long[] ns = new long[GpuTimer.ZONES];
                java.util.Arrays.fill(ns, -1);
                ns[GpuTimer.FRAME] = 8_000_000;
                ns[GpuTimer.PASS0] = pass;
                ns[GpuTimer.PASS0 + 2] = pass;
                if (gpuIn.test(p.spec.name())) ProfileJson.record(p, ns);
                p.interval.add(p.spec.kind() == ProfileRun.Kind.OFF ? 10_000_000 : 12_000_000);
                p.cpuFrame.add(5_000_000);
            }
            now[0] += 1;
        }
        return r;
    }

    @Test
    void shapeRedactionAndGzip() throws Exception {
        ProfileRun r = finishedRun(true);
        JsonObject sys = new JsonObject();
        sys.addProperty("log_path", "/home/alice/.minecraft/logs/latest.log");
        sys.addProperty("os_user", "alice-the-player");
        Redactor red = new Redactor(List.of("/home/alice/.minecraft"), "mc.example.org", "alice-the-player");
        JsonObject timer = new JsonObject();
        timer.addProperty("state", "available");
        JsonObject o = ProfileJson.build("profile-x", "2026-12-15T00:00:00Z", "full", sys, timer, r, List.of("system.gl: nope"), red);

        assertEquals(ProfileJson.SCHEMA, o.get("schema").getAsInt());
        for (String k : List.of("id", "created", "mode", "system", "timer", "phases", "micro", "errors")) assertTrue(o.has(k), k);
        assertEquals(4, o.getAsJsonArray("phases").size());
        assertEquals(2, o.getAsJsonArray("micro").size());
        String s = o.toString();
        assertFalse(s.contains("alice"), s);
        assertTrue(o.getAsJsonObject("system").get("log_path").getAsString().startsWith("<game>"));
        // errors: the given ones, then each phase's
        var errs = o.getAsJsonArray("errors");
        assertEquals("system.gl: nope", errs.get(0).getAsString());
        assertTrue(errs.get(1).getAsString().startsWith("phase micro_ubo_dynamic: setup: "), errs.toString());

        JsonObject live = o.getAsJsonArray("phases").get(0).getAsJsonObject();
        for (String k : List.of("name", "kind", "arg", "settle_ms", "measure_ms", "waited_ms", "measured_ms", "frames", "moved", "gpu",
            "cpu_frame", "frame_interval", "notes"))
            assertTrue(live.has(k), k);
        JsonObject gpu = live.getAsJsonObject("gpu");
        assertEquals(2.0, gpu.getAsJsonObject("stasis").get("median_ms").getAsDouble());
        assertEquals(1.0, gpu.getAsJsonObject("pass_mist").get("median_ms").getAsDouble());
        assertEquals(1.0, gpu.getAsJsonObject("pass_full").get("median_ms").getAsDouble());
        assertEquals(8.0, gpu.getAsJsonObject("frame").get("median_ms").getAsDouble());
        assertFalse(gpu.has("pass_strata"), "untimed zones are absent");
        assertFalse(o.getAsJsonArray("phases").get(1).getAsJsonObject().getAsJsonObject("gpu").has("stasis"), "off: no Stasis pass");

        byte[] gz = ProfileJson.gzip(o);
        assertEquals((byte) 0x1f, gz[0]);
        assertEquals((byte) 0x8b, gz[1]);
        try (var in = new GZIPInputStream(new ByteArrayInputStream(gz))) {
            JsonObject back = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(o, back);
        }
    }

    @Test
    void summaryWithAndWithoutTheTimer() {
        List<String> g = ProfileJson.summary(finishedRun(true), "ubo");
        assertEquals(2, g.size());
        assertTrue(g.get(0).startsWith("Stasis post effect: 2.00 ms GPU a frame here (mist 1.00 ms, full 1.00 ms); whole frame 8.00 ms"), g.get(0));
        assertEquals("Data paths: uniform block 2.00 ms, texture 1.00 ms; ubo again 2.00 ms.", g.get(1));

        List<String> c = ProfileJson.summary(finishedRun(false), "ubo");
        assertTrue(c.get(0).contains("12.00 ms with the effect, 10.00 ms without"), c.get(0));
        assertTrue(c.get(1).contains("(frame time)"), c.get(1));
    }

    /** The timer lost after the first phases: GPU numbers from the phases that have them, never mixed with frame time. */
    @Test
    void summaryWhenTheTimerIsLostMidRun() {
        List<String> l = ProfileJson.summary(finishedRun(n -> n.equals("live") || n.equals("off")), "ubo");
        assertTrue(l.get(0).startsWith("Stasis post effect: 2.00 ms GPU a frame here"), l.get(0));
        assertEquals("Data paths: uniform block 2.00 ms, texture n/a (timer lost); ubo again n/a (timer lost).", l.get(1));
    }

    @Test
    void stasisPassNames() {
        assertEquals(0, ProfileHooks.passIndex("stasisdelvers:stasis/0"));
        assertEquals(3, ProfileHooks.passIndex("stasisdelvers:stasis_tex/3"));
        assertEquals(-1, ProfileHooks.passIndex("minecraft:post/blur/0"));
        assertEquals(-1, ProfileHooks.passIndex("stasisdelvers:stasis_other/1"));
        assertEquals(-1, ProfileHooks.passIndex("stasisdelvers:stasis/x"));
        assertEquals("ubo", ProfileHooks.chainOf("stasisdelvers:stasis/2"));
        assertEquals("texture", ProfileHooks.chainOf("stasisdelvers:stasis_tex/2"));
        assertEquals("pass_full", ProfileJson.zoneName(GpuTimer.PASS0 + 2));
        assertEquals("micro", ProfileJson.zoneName(GpuTimer.MICRO));
    }

    @Test
    void wrapPassIsTheIdentityOutsideARun() {
        ProfileHooks.active = false;
        Runnable r = () -> { };
        assertTrue(ProfileHooks.wrapPass("stasisdelvers:stasis/0", r) == r);
        ProfileHooks.active = true;
        try {
            assertTrue(ProfileHooks.wrapPass("minecraft:post/blur/0", r) == r, "other chains untouched");
            Runnable w = ProfileHooks.wrapPass("stasisdelvers:stasis_tex/1", r);
            assertFalse(w == r);
            ProfileHooks.resetRun();
            w.run();
            assertEquals(1, ProfileHooks.passesThisFrame);
            assertEquals("texture", ProfileHooks.chainThisFrame);
            assertTrue(ProfileHooks.hookSeen);
        } finally {
            ProfileHooks.active = false;
            ProfileHooks.resetRun();
        }
    }
}
