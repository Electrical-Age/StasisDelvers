package org.erisia.stasis.client.profile;

import java.util.OptionalLong;
import java.util.function.Consumer;

/**
 * GPU timestamps for the profiler: a ring of FRAMES frames in flight, each with a begin/end timestamp pair per zone
 * (ZONES). A frame's results are read some frames later, when the GPU has them; until then its slot is not reused.
 * The queries themselves are behind {@link Queries} (ProfileHooks makes one from renderpearl's GpuQueryPool, the same
 * backend-neutral timestamps as vanilla's TimerQuery and TracyGpuProfiler), so this bookkeeping is pure Java and
 * unit-tested (GpuTimerTest).
 * <p>
 * Rules the backends need (checked in the 26.3 sources):
 * <ul>
 * <li>Only indices written this run are ever read: GL's pool generates its query names up front, and reading one that
 *   was never issued is an invalid-operation error.</li>
 * <li>A slot is never written again before its results were read: Vulkan's writeTimestamp host-resets the query at
 *   once (vkResetQueryPool), which would lose (or race) a result still in flight. When the slot due is still pending,
 *   the frame isn't timed (skipped()).</li>
 * <li>A zone is written at most once per frame (a second begin in the same frame is ignored).</li>
 * </ul>
 * Render thread only.
 */
public final class GpuTimer {
    /** The query pool, by index. read returns one OptionalLong per index, empty while the GPU hasn't written it. */
    public interface Queries {
        void write(int index);

        OptionalLong[] read(int index, int count);

        void close();
    }

    /** One timed frame: its tag (ProfileRun's phase while measuring, else -1) and ns per zone (-1: not timed). */
    public record Sample(int tag, long[] ns) {
    }

    public static final int FRAMES = 8;
    /** Zones: the whole GameRenderer.render, renderLevel, applyPostEffects, the Stasis chain's passes 0..5, a microbenchmark draw. */
    public static final int FRAME = 0, LEVEL = 1, POST = 2, PASS0 = 3, MAX_PASSES = 6, MICRO = PASS0 + MAX_PASSES, ZONES = MICRO + 1;
    public static final int QUERIES = FRAMES * ZONES * 2;

    private final Queries q;
    private final double periodNs;
    private final Consumer<Sample> sink;
    private final int[] tag = new int[FRAMES];
    private final int[] written = new int[FRAMES];
    private final boolean[] pending = new boolean[FRAMES];
    private int cur = -1, next, begun, ended;
    private long submitted, read, skipped, invalid, zero;

    /**
     * @param periodNs ns per timestamp tick (DeviceInfo.timestampPeriod)
     * @param sink gets each frame's sample once its results are in, from harvest() (in beginFrame)
     */
    public GpuTimer(Queries q, double periodNs, Consumer<Sample> sink) {
        this.q = q;
        this.periodNs = periodNs;
        this.sink = sink;
    }

    /** At the start of a frame: collect finished frames, then time this one in the next slot if it's free. */
    public void beginFrame(int frameTag) {
        harvest();
        cur = -1;
        if (pending[next]) {
            skipped++;
            return;
        }
        cur = next;
        next = (next + 1) % FRAMES;
        tag[cur] = frameTag;
        begun = ended = 0;
    }

    public boolean timing() {
        return cur >= 0;
    }

    public void begin(int zone) {
        if (cur < 0 || zone < 0 || zone >= ZONES || (begun & (1 << zone)) != 0) return;
        q.write(index(cur, zone));
        begun |= 1 << zone;
    }

    public void end(int zone) {
        if (cur < 0 || zone < 0 || zone >= ZONES || (begun & (1 << zone)) == 0 || (ended & (1 << zone)) != 0) return;
        q.write(index(cur, zone) + 1);
        ended |= 1 << zone;
    }

    /** At the end of a frame: the zones begun and ended in it wait for their results. */
    public void endFrame() {
        if (cur < 0) return;
        int w = begun & ended;
        if (w != 0) {
            written[cur] = w;
            pending[cur] = true;
            submitted++;
        }
        cur = -1;
    }

    static int index(int slot, int zone) {
        return (slot * ZONES + zone) * 2;
    }

    /** Reads every pending frame whose timestamps have all arrived and hands it to the sink. */
    public void harvest() {
        for (int k = 0; k < FRAMES; k++) {
            int slot = (next + k) % FRAMES;   // oldest first
            if (!pending[slot]) continue;
            int w = written[slot];
            long[] ns = new long[ZONES];
            boolean all = true, bad = false, allZero = true;
            for (int z = 0; z < ZONES && all; z++) {
                ns[z] = -1;
                if ((w & (1 << z)) == 0) continue;
                OptionalLong[] r = q.read(index(slot, z), 2);
                if (r.length < 2 || r[0] == null || r[1] == null || r[0].isEmpty() || r[1].isEmpty()) {
                    all = false;
                    break;
                }
                long d = r[1].getAsLong() - r[0].getAsLong();
                if (d < 0) bad = true;
                if (d != 0) allZero = false;
                ns[z] = Math.round(d * periodNs);
            }
            if (!all) continue;
            pending[slot] = false;
            read++;
            if (bad) {
                invalid++;
                continue;
            }
            if (allZero) {
                zero++;
                continue;
            }
            sink.accept(new Sample(tag[slot], ns));
        }
    }

    /** Frames whose timestamps were written. */
    public long submitted() {
        return submitted;
    }

    /** Frames whose results came back (valid or not). */
    public long read() {
        return read;
    }

    /** Frames not timed because their slot was still waiting for the GPU. */
    public long skipped() {
        return skipped;
    }

    /** Frames read with a negative interval (end before begin: the timestamps can't be trusted). */
    public long invalid() {
        return invalid;
    }

    /** Frames read with every interval exactly 0 (a Vulkan queue without timestamp bits reads 0 for all). */
    public long zero() {
        return zero;
    }

    /** Frames delivered to the sink. */
    public long good() {
        return read - invalid - zero;
    }

    public void close() {
        q.close();
    }
}
