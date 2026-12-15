package org.erisia.stasis.client.profile;

/**
 * What the profiler's mixins call (mixin/client/PostPassProfileMixin, GameRendererProfileMixin). Each hook tests
 * {@link #active} first, so outside a run they cost a static read. Render thread only.
 */
public final class ProfileHooks {
    private ProfileHooks() {
    }

    /** A run is in progress (Profiler sets and clears it). */
    public static volatile boolean active;
    /** The run's timer, or null (no timer, or not decided yet / unavailable). */
    static GpuTimer timer;

    /** Stasis passes run this frame (counted on the CPU, with or without a timer) and by which chain. */
    static int passesThisFrame;
    static String chainThisFrame;
    /** The same for the last finished frame (Profiler's ready checks). */
    static int passesLastFrame;
    static String chainLastFrame;
    /** A Stasis pass has gone through the hook this run: the PostPass mixin is applied. */
    static boolean hookSeen;

    static void resetFrame() {
        passesLastFrame = passesThisFrame;
        chainLastFrame = chainThisFrame;
        passesThisFrame = 0;
        chainThisFrame = null;
    }

    static void resetRun() {
        failure = null;
        passesThisFrame = passesLastFrame = 0;
        chainThisFrame = chainLastFrame = null;
        hookSeen = false;
    }

    /**
     * The pass index of a Stasis chain's pass from its name (PostChain names them "&lt;chain id&gt;/&lt;index&gt;"):
     * "stasisdelvers:stasis/2" is 2; -1 for any other chain's pass.
     */
    static int passIndex(String name) {
        String rest = name.startsWith(UBO_PREFIX) ? name.substring(UBO_PREFIX.length())
            : name.startsWith(TEX_PREFIX) ? name.substring(TEX_PREFIX.length()) : null;
        if (rest == null || rest.isEmpty() || rest.length() > 2) return -1;
        for (int i = 0; i < rest.length(); i++) if (!Character.isDigit(rest.charAt(i))) return -1;
        return Integer.parseInt(rest);
    }

    /** "ubo" / "texture" for a Stasis pass name (StasisPost.activePath's words), else null. */
    static String chainOf(String name) {
        return name.startsWith(TEX_PREFIX) ? "texture" : name.startsWith(UBO_PREFIX) ? "ubo" : null;
    }

    static final String UBO_PREFIX = "stasisdelvers:stasis/", TEX_PREFIX = "stasisdelvers:stasis_tex/";

    /** PostPass.addToFrame: wraps a Stasis pass's draw between timestamps, and counts it. */
    public static Runnable wrapPass(String name, Runnable draw) {
        if (!active || name == null) return draw;
        int i = passIndex(name);
        if (i < 0) return draw;
        String chain = chainOf(name);
        int zone = i < GpuTimer.MAX_PASSES ? GpuTimer.PASS0 + i : -1;
        return () -> {
            hookSeen = true;
            passesThisFrame++;
            chainThisFrame = chain;
            if (zone >= 0) begin(zone);
            try {
                draw.run();
            } finally {
                if (zone >= 0) end(zone);
            }
        };
    }

    public static void begin(int zone) {
        if (!active) return;
        GpuTimer t = timer;
        if (t == null) return;
        try {
            t.begin(zone);
        } catch (Throwable e) {
            failed(e);
        }
    }

    public static void end(int zone) {
        if (!active) return;
        GpuTimer t = timer;
        if (t == null) return;
        try {
            t.end(zone);
        } catch (Throwable e) {
            failed(e);
        }
    }

    /**
     * A timestamp write threw inside vanilla's rendering (GameRenderer, a post pass): never let it out there (it would
     * crash the game, or mark the Stasis chain failed until a reload). The timer is dropped; Profiler.pre picks the
     * failure up for errors and the run carries on without GPU times.
     */
    static void failed(Throwable e) {
        if (e instanceof VirtualMachineError v) throw v;
        timer = null;
        if (failure == null) failure = e;
    }

    /** The first timer failure inside a hook (Profiler.pre moves it into errors and clears it). */
    static volatile Throwable failure;
}
