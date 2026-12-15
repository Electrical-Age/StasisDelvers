package org.erisia.stasis.client.profile;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.erisia.stasis.client.report.Redactor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * The profile's JSON (docs/gpu-profile.md): {schema: 1, id, created, system, timer, phases: [...], micro: [...],
 * errors: [...]}, redacted with the bug report's Redactor and gzipped; and the chat summary. Pure (Gson only; tested in
 * ProfileJsonTest), so the shape can't drift without a test noticing.
 */
public final class ProfileJson {
    private ProfileJson() {
    }

    public static final int SCHEMA = 1;
    static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().disableHtmlEscaping().create();

    /** The Stasis chain's passes by index (post_effect/stasis.json, and stasis_tex.json generated from it). */
    static final String[] PASS_NAMES = {"mist", "strata", "full", "blit"};

    /** The JSON name of GpuTimer zone z. */
    public static String zoneName(int z) {
        if (z == GpuTimer.FRAME) return "frame";
        if (z == GpuTimer.LEVEL) return "level";
        if (z == GpuTimer.POST) return "post";
        if (z == GpuTimer.MICRO) return "micro";
        int p = z - GpuTimer.PASS0;
        return "pass_" + (p < PASS_NAMES.length ? PASS_NAMES[p] : String.valueOf(p));
    }

    /** The per-frame sum of the Stasis passes (all of the chain's GPU time). */
    public static final String STASIS = "stasis";

    /** Files a timed frame into its phase: each zone, plus the Stasis passes' sum when any ran. */
    public static void record(ProfileRun.Phase p, long[] ns) {
        long sum = 0;
        boolean any = false;
        for (int z = 0; z < ns.length; z++) {
            if (ns[z] < 0) continue;
            p.gpu(zoneName(z)).add(ns[z]);
            if (z >= GpuTimer.PASS0 && z < GpuTimer.PASS0 + GpuTimer.MAX_PASSES) {
                sum += ns[z];
                any = true;
            }
        }
        if (any) p.gpu(STASIS).add(sum);
    }

    public static JsonObject phase(ProfileRun.Phase p) {
        JsonObject o = new JsonObject();
        o.addProperty("name", p.spec.name());
        o.addProperty("kind", p.spec.kind().name().toLowerCase(java.util.Locale.ROOT));
        if (p.spec.arg() != null) o.addProperty("arg", p.spec.arg());
        o.addProperty("settle_ms", p.spec.settleMs());
        o.addProperty("measure_ms", p.spec.measureMs());
        if (p.skipped != null) o.addProperty("skipped", p.skipped);
        if (p.error != null) o.addProperty("error", p.error);
        o.addProperty("waited_ms", p.waitedMs);
        o.addProperty("measured_ms", p.measuredMs);
        o.addProperty("frames", p.frames);
        o.addProperty("moved", p.moved);
        JsonObject gpu = new JsonObject();
        for (Map.Entry<String, Stats> e : p.gpu.entrySet()) gpu.add(e.getKey(), e.getValue().json());
        o.add("gpu", gpu);
        o.add("cpu_frame", p.cpuFrame.json());
        o.add("frame_interval", p.interval.json());
        JsonObject notes = new JsonObject();
        for (Map.Entry<String, Object> e : p.notes.entrySet()) notes.add(e.getKey(), GSON.toJsonTree(e.getValue()));
        o.add("notes", notes);
        return o;
    }

    /**
     * The whole profile, redacted.
     * @param system the system section (built section by section; its failures are in errors already)
     * @param timer the GPU timer's state (available, why not, frame counts)
     * @param errors every section's and phase's failure, as "where: what"
     */
    public static JsonObject build(String id, String created, String mode, JsonElement system, JsonElement timer,
                                   ProfileRun run, List<String> errors, Redactor redactor) {
        JsonObject o = new JsonObject();
        o.addProperty("schema", SCHEMA);
        o.addProperty("id", id);
        o.addProperty("created", created);
        o.addProperty("mode", mode);
        if (run.cancelReason() != null) o.addProperty("cancelled", run.cancelReason());
        o.add("system", system);
        o.add("timer", timer);
        JsonArray phases = new JsonArray(), micro = new JsonArray();
        List<String> errs = new ArrayList<>(errors);
        for (ProfileRun.Phase p : run.phases()) {
            (p.spec.kind() == ProfileRun.Kind.MICRO ? micro : phases).add(phase(p));
            if (p.error != null) errs.add("phase " + p.spec.name() + ": " + p.error);
        }
        errs.addAll(run.errors());
        o.add("phases", phases);
        o.add("micro", micro);
        JsonArray e = new JsonArray();
        for (String s : errs) e.add(s);
        o.add("errors", e);
        JsonElement r = redactor == null ? o : redactor.redactJson(o);
        return r.getAsJsonObject();
    }

    public static byte[] gzip(JsonObject o) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(bo)) {
            gz.write(GSON.toJson(o).getBytes(StandardCharsets.UTF_8));
        }
        return bo.toByteArray();
    }

    // ---- the chat summary

    static String fmt(double ns) {
        return String.format(java.util.Locale.ROOT, "%.2f ms", ns / 1e6);
    }

    /** The first measured phase of a kind (and arg, if not null). */
    static ProfileRun.Phase find(ProfileRun run, ProfileRun.Kind kind, String arg) {
        for (ProfileRun.Phase p : run.phases())
            if (p.spec.kind() == kind && (arg == null || arg.equals(p.spec.arg())) && p.measured()) return p;
        return null;
    }

    /** A phase's cost for the A/B line: "n/a" when not measured, "n/a (timer lost)" when the line is GPU and it has none. */
    static String value(ProfileRun.Phase p, boolean gpu) {
        if (p == null) return "n/a";
        if (gpu && !hasGpu(p)) return "n/a (timer lost)";
        double c = cost(p, gpu);
        return Double.isNaN(c) ? "n/a" : fmt(c);
    }

    /** Whether the phase has GPU times (the timer worked while it was measured: it may be lost mid-run). */
    static boolean hasGpu(ProfileRun.Phase p) {
        Stats f = p == null ? null : p.gpu.get("frame");
        return f != null && f.count() > 0;
    }

    /** The phase's cost of the effect: the Stasis passes' median GPU time, or (no timer) the median frame interval. */
    static double cost(ProfileRun.Phase p, boolean gpu) {
        if (p == null) return Double.NaN;
        if (gpu) {
            Stats s = p.gpu.get(STASIS);
            return s == null ? Double.NaN : s.median();
        }
        return p.interval.median();
    }

    /**
     * Two chat lines: the effect's cost on this view, and the two data paths. Per phase, whatever it has: the Stasis
     * passes' median GPU time where the timer worked during that phase (it can fail mid-run), else frame intervals
     * (on vs off), marked as CPU timing. The A/B line never mixes the two: GPU only when every phase in it has GPU times.
     */
    public static List<String> summary(ProfileRun run, String currentPath) {
        List<String> out = new ArrayList<>();
        ProfileRun.Phase live = find(run, ProfileRun.Kind.LIVE, currentPath), off = find(run, ProfileRun.Kind.OFF, null);
        if (live == null) out.add("Stasis post effect: no measurement on this view (see errors in the file).");
        else if (hasGpu(live)) {
            double c = cost(live, true);
            StringBuilder b = new StringBuilder("Stasis post effect: " + (Double.isNaN(c) ? "not seen drawing" : fmt(c)) + " GPU a frame here");
            List<String> parts = new ArrayList<>();
            for (String n : PASS_NAMES) {
                Stats s = live.gpu.get("pass_" + n);
                if (s != null && s.count() > 0 && !n.equals("blit")) parts.add(n + " " + fmt(s.median()));
            }
            if (!parts.isEmpty()) b.append(" (").append(String.join(", ", parts)).append(")");
            Stats f = live.gpu.get("frame");
            if (f != null && f.count() > 0) b.append("; whole frame ").append(fmt(f.median()));
            out.add(b.append('.').toString());
        } else {
            double on = live.interval.median(), no = off == null ? Double.NaN : off.interval.median();
            out.add("No GPU timing: frame time " + fmt(on) + " with the effect, " + (Double.isNaN(no) ? "n/a" : fmt(no)) + " without (CPU timing).");
        }
        ProfileRun.Phase pa = find(run, ProfileRun.Kind.LIVE, "ubo"), pt = find(run, ProfileRun.Kind.LIVE, "texture");
        // the current path measured again at the end: drift between the two shows how far to trust the A/B
        ProfileRun.Phase again = null;
        for (ProfileRun.Phase p : run.phases())
            if (p.spec.kind() == ProfileRun.Kind.LIVE && currentPath.equals(p.spec.arg()) && p.measured() && p != live) again = p;
        // GPU times wherever any phase here has them (a phase without, once the timer was lost, is n/a: its frame time
        // ran without vsync or the cap, so it can't stand next to the others); frame time only when none has them
        boolean gpu = hasGpu(pa) || hasGpu(pt) || hasGpu(again);
        double a = cost(pa, gpu), t = cost(pt, gpu);
        if (!Double.isNaN(a) || !Double.isNaN(t)) {
            String s = "Data paths: uniform block " + value(pa, gpu) + ", texture " + value(pt, gpu) + (gpu ? "" : " (frame time)");
            if (again != null) s += "; " + currentPath + " again " + value(again, gpu);
            out.add(s + ".");
        } else out.add("Data paths: not compared.");
        return out;
    }
}
