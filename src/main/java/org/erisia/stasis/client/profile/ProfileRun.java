package org.erisia.stasis.client.profile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The profiler's phases as a state machine, apart from Minecraft (ProfileRunTest drives it with a fake Host).
 * <p>
 * Each phase: APPLY (the host sets it up: data path, mask, effect off, a micro shader), WAIT (until the host sees the
 * wanted state really drawing, at most readyTimeoutMs: a path switch lands at the next client tick and the first frame
 * on a new chain compiles its shaders), SETTLE (settleMs, so the compile and the switch's own frames stay out), MEASURE
 * (measureMs). A phase that can't be set up or doesn't take effect gets its error and the run goes on. After the last
 * phase the host restores everything, then DRAIN waits DRAIN_MS for the GPU results still in flight (they carry their
 * phase's tag), and the run is DONE.
 * <p>
 * cancel() restores at once; restore runs exactly once whichever way the run ends (done, cancel, an exception in the
 * host), and a throwing restore is caught and recorded.
 */
public final class ProfileRun {
    public enum Kind {
        /** Decide whether GPU timestamps work (no measuring). */
        PROBE,
        /** The view as it is, on a data path (arg: "ubo" / "texture"). */
        LIVE,
        /** The Stasis post effect off. */
        OFF,
        /** A feature class masked (arg: rifts, fields, lightning, deeps, shields, rift_vol). */
        MASK,
        /** A microbenchmark shader (arg: its name). */
        MICRO
    }

    public record Spec(String name, Kind kind, String arg, long settleMs, long measureMs) {
    }

    /** What the run needs from the game (Profiler in the client; a fake in the tests). */
    public interface Host {
        long nowMs();

        /** Sets the phase up. Returns null, or why it's skipped (not an error: e.g. no effect in this dimension). Throws on failure. */
        String apply(Spec s) throws Exception;

        /** Whether the phase's state is really drawing now (checked once per frame while waiting). */
        boolean ready(Spec s);

        /** Puts back everything apply changed (and anything the run set up). Called once. */
        void restore();
    }

    public enum Stage { APPLY, WAIT, SETTLE, MEASURE, DRAIN, DONE, CANCELLED }

    /** A phase's record: the spec, its outcome and what was measured. */
    public static final class Phase {
        public final Spec spec;
        public String skipped, error;
        public long waitedMs, measuredMs;
        public int frames;
        public boolean moved;
        /** Per-zone GPU samples (ns), by zone name. */
        public final Map<String, Stats> gpu = new LinkedHashMap<>();
        /** Minecraft.getFrameTimeNs per frame (CPU, to before submit) and the wall-clock interval between frames. */
        public final Stats cpuFrame = new Stats(), interval = new Stats();
        /** Free-form facts the host records (the chain seen drawing, vsync, focus, ...). */
        public final Map<String, Object> notes = new LinkedHashMap<>();

        Phase(Spec spec) {
            this.spec = spec;
        }

        public boolean measured() {
            return skipped == null && error == null && measuredMs > 0;
        }

        public Stats gpu(String zone) {
            return gpu.computeIfAbsent(zone, z -> new Stats());
        }
    }

    public static final long DEFAULT_READY_TIMEOUT_MS = 8000, DRAIN_MS = 400;

    private final Host host;
    private final List<Phase> phases = new ArrayList<>();
    private final long readyTimeoutMs;
    private final List<String> errors = new ArrayList<>();
    private Stage stage = Stage.APPLY;
    private int idx;
    private long since;
    private boolean restored;
    private String cancelReason;

    public ProfileRun(List<Spec> specs, Host host, long readyTimeoutMs) {
        for (Spec s : specs) phases.add(new Phase(s));
        this.host = host;
        this.readyTimeoutMs = readyTimeoutMs;
    }

    public Stage stage() {
        return stage;
    }

    public boolean finished() {
        return stage == Stage.DONE || stage == Stage.CANCELLED;
    }

    public List<Phase> phases() {
        return phases;
    }

    public List<String> errors() {
        return errors;
    }

    public String cancelReason() {
        return cancelReason;
    }

    /** The phase now (null once past the last). */
    public Phase current() {
        return idx < phases.size() && !finished() && stage != Stage.DRAIN ? phases.get(idx) : null;
    }

    /** The tag for this frame's samples: the phase index while measuring, else -1. */
    public int measuringTag() {
        return stage == Stage.MEASURE ? idx : -1;
    }

    /** The phase with this tag, or null. */
    public Phase byTag(int tag) {
        return tag >= 0 && tag < phases.size() ? phases.get(tag) : null;
    }

    /** Advance; call once a frame (more often is harmless). */
    public void frame() {
        if (finished()) return;
        long now = host.nowMs();
        // (a loop: several stages may pass in one frame, e.g. a skipped phase straight into the next one's APPLY)
        for (int guard = 0; guard < 4 * phases.size() + 8; guard++) {
            switch (stage) {
                case APPLY -> {
                    if (idx >= phases.size()) {
                        restoreOnce();
                        stage = Stage.DRAIN;
                        since = now;
                        continue;
                    }
                    Phase p = phases.get(idx);
                    try {
                        p.skipped = host.apply(p.spec);
                    } catch (Exception e) {
                        p.error = "setup: " + e;
                    }
                    if (p.skipped != null || p.error != null) {
                        idx++;
                        continue;
                    }
                    stage = Stage.WAIT;
                    since = now;
                }
                case WAIT -> {
                    Phase p = phases.get(idx);
                    boolean ok;
                    try {
                        ok = host.ready(p.spec);
                    } catch (Exception e) {
                        p.error = "ready: " + e;
                        nextPhase();
                        continue;
                    }
                    if (ok) {
                        p.waitedMs = now - since;
                        stage = Stage.SETTLE;
                        since = now;
                        continue;
                    }
                    if (now - since >= readyTimeoutMs) {
                        p.waitedMs = now - since;
                        p.error = "didn't take effect within " + readyTimeoutMs + " ms";
                        nextPhase();
                        continue;
                    }
                    return;
                }
                case SETTLE -> {
                    Phase p = phases.get(idx);
                    if (now - since < p.spec.settleMs()) return;
                    stage = Stage.MEASURE;
                    since = now;
                    if (p.spec.measureMs() <= 0) {
                        nextPhase();
                        continue;
                    }
                    return;
                }
                case MEASURE -> {
                    Phase p = phases.get(idx);
                    if (now - since < p.spec.measureMs()) return;
                    p.measuredMs = now - since;
                    nextPhase();
                    continue;
                }
                case DRAIN -> {
                    if (now - since >= DRAIN_MS) stage = Stage.DONE;
                    return;
                }
                default -> {
                    return;
                }
            }
        }
    }

    private void nextPhase() {
        idx++;
        stage = Stage.APPLY;
    }

    /** One frame seen while measuring (for the phase's frame count). */
    public void countFrame() {
        if (stage == Stage.MEASURE) phases.get(idx).frames++;
    }

    /** The player moved or turned during this phase's measurement. */
    public void markMoved() {
        if (stage == Stage.MEASURE) phases.get(idx).moved = true;
    }

    /**
     * The current phase failed while it ran (e.g. its microbenchmark didn't draw): record it and go on to the next phase
     * at the next frame(). Its samples so far stay, but it doesn't count as measured.
     */
    public void failCurrent(String error) {
        Phase p = current();
        if (p == null || stage == Stage.APPLY) return;
        if (p.error == null) p.error = error;
        nextPhase();
    }

    /** Stop now: restore, record why. No-op once finished. */
    public void cancel(String reason) {
        if (finished()) return;
        cancelReason = reason;
        Phase p = current();
        if (p != null && p.error == null && p.skipped == null && stage != Stage.APPLY) p.error = "cancelled: " + reason;
        restoreOnce();
        stage = Stage.CANCELLED;
    }

    /** Whether restore has run (tests; the profiler's safety net). */
    public boolean restored() {
        return restored;
    }

    private void restoreOnce() {
        if (restored) return;
        restored = true;
        try {
            host.restore();
        } catch (Exception e) {
            errors.add("restore: " + e);
        }
    }
}
