package org.erisia.stasis.client.profile;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.erisia.stasis.StasisDelvers;
import org.erisia.stasis.client.ChainProbe;
import org.erisia.stasis.client.StasisPost;
import org.erisia.stasis.client.report.BugReport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.concurrent.ThreadLocalRandom;

/**
 * /stasisprofile: the GPU profiler (Baughn 2026-12-14: Isaarlk's old GPU seemed slower after the post effect moved to
 * a uniform block; docs/gpu-profile.md, notes/stasis/profile/p1-spec.md Part B). The player confirms in chat, closes
 * the chat, and stands still; the run (ProfileRun) goes through the phases, each timed per frame with GPU timestamps
 * (GpuTimer: the frame, the level, the post effects, each Stasis pass, the microbenchmarks) and CPU frame times. The
 * result is one JSON, redacted, gzipped, saved in {@code <game>/stasisprofiles/} and uploaded (ProfileUpload).
 * <p>
 * Everything it changes (the data path override, StasisPost.profileOff and profileMask, vsync and the fps cap in the
 * no-timer fallback, the microbenchmark's GPU objects) is put back by restore(): when the run ends, is cancelled
 * (/stasisprofile cancel, a screen opening, leaving the level or the server) or a hook throws; finish() puts the two
 * options back again whatever happened, and saves options.txt if the run had changed them (a save mid-run, F11 or the
 * options screen, may have written the run's values). Vanilla's inactivity limit (30 fps after 60 s without input) is
 * held off for the run by reporting input each frame, which changes no option. Nothing is sent to the server but the
 * finished file. Render thread only (client commands and frame events run there).
 */
public final class Profiler implements ProfileRun.Host {
    /** -Dstasis.profile.noTimer=true: act as if GPU timestamps were unavailable (tests the CPU fallback on any GPU). */
    static final boolean NO_TIMER = Boolean.getBoolean("stasis.profile.noTimer");
    static final long SETTLE_MS = 1000, SCREEN_WAIT_MS = 30_000;
    /** The probe: results within this long decide the timer works; none by PROBE_MAX_MS: unavailable. */
    static final long PROBE_MIN_MS = 1000, PROBE_MAX_MS = 3000;
    /** Frames to wait after a phase's setup before its ready check counts (the mask and path apply a frame or a tick later). */
    static final int APPLY_FRAMES = 3;
    /** The fps cap for the fallback: Options' "unlimited" (260). */
    static final int UNLIMITED_FPS = 260;
    static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    enum Mode { FULL, VIEW }

    private static Profiler cur;
    private static boolean registered;

    final Minecraft mc;
    final Mode mode;
    final String id, created, currentPath;
    final ProfileRun run;
    final List<String> errors = new ArrayList<>();
    final Level level;
    final boolean effectAtStart;
    JsonObject system;
    /** What the view held as the run began (StasisPost.scene: the last frame drawn without a mask). */
    JsonObject scene;

    /** Waiting for the chat (where [Start] was clicked) to close; the run starts on the first frame without a screen. */
    boolean waitingForScreen = true;
    final long requested;

    // the timer
    GpuTimer timer;
    String timerState = "probing", timerWhy;
    double periodNs = Double.NaN;
    long probeStart;

    // what restore (and finish, again) puts back: the player's values, read once when the run begins
    boolean savedOptions, savedVsync, optionsChanged;
    int savedFps;
    /** The phase during which the GPU timer was lost (it worked before), or null. */
    String timerLostAt;
    final Micro micro = new Micro();

    // per frame
    long lastFrameNs;
    int prevTag = -1, refTag = -1, framesSinceApply;
    double refX, refY, refZ, refYaw, refPitch;
    boolean finished;

    private Profiler(Minecraft mc, Mode mode) {
        this.mc = mc;
        this.mode = mode;
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        this.created = DateTimeFormatter.ISO_INSTANT.format(now.toInstant().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        this.id = "profile-" + FILE_TIME.format(now) + "-" + String.format("%04x", ThreadLocalRandom.current().nextInt(0x10000));
        this.currentPath = StasisPost.dataPath().name().toLowerCase(Locale.ROOT);
        this.level = mc.level;
        this.effectAtStart = StasisPost.effectOn();
        this.requested = Util.getMillis();
        this.run = new ProfileRun(specs(mode, currentPath), this, ProfileRun.DEFAULT_READY_TIMEOUT_MS);
    }

    /** The phases of a mode (docs/gpu-profile.md lists them with their timing). */
    static List<ProfileRun.Spec> specs(Mode mode, String currentPath) {
        String other = "ubo".equals(currentPath) ? "texture" : "ubo";
        List<ProfileRun.Spec> l = new ArrayList<>();
        l.add(new ProfileRun.Spec("probe", ProfileRun.Kind.PROBE, null, 0, 0));
        l.add(new ProfileRun.Spec("live", ProfileRun.Kind.LIVE, currentPath, SETTLE_MS, 5000));
        l.add(new ProfileRun.Spec("off", ProfileRun.Kind.OFF, null, SETTLE_MS, 3000));
        if (mode == Mode.FULL)
            // (shields and rift_vol after the first four, which keep their names and order: old and new profiles compare)
            for (String m : List.of("rifts", "fields", "lightning", "deeps", "shields", "rift_vol"))
                l.add(new ProfileRun.Spec("mask_" + m, ProfileRun.Kind.MASK, m, SETTLE_MS, 3000));
        l.add(new ProfileRun.Spec("live_" + other, ProfileRun.Kind.LIVE, other, SETTLE_MS, 5000));
        if (mode == Mode.FULL) {
            l.add(new ProfileRun.Spec("live_" + currentPath + "_again", ProfileRun.Kind.LIVE, currentPath, SETTLE_MS, 5000));
            for (String v : Micro.VARIANTS.keySet()) l.add(new ProfileRun.Spec("micro_" + v, ProfileRun.Kind.MICRO, v, SETTLE_MS, 1000));
        }
        return l;
    }

    static int maskBit(String m) {
        return switch (m) {
            case "rifts" -> StasisPost.MASK_RIFTS;
            case "fields" -> StasisPost.MASK_FIELDS;
            case "lightning" -> StasisPost.MASK_LIGHTNING;
            case "deeps" -> StasisPost.MASK_DEEPS;
            case "shields" -> StasisPost.MASK_SHIELDS;
            case "rift_vol" -> StasisPost.MASK_RIFT_VOL;
            default -> throw new IllegalArgumentException("no mask " + m);
        };
    }

    static StasisPost.DataPath path(String p) {
        return "texture".equals(p) ? StasisPost.DataPath.TEXTURE : StasisPost.DataPath.UBO;
    }

    // ---- wiring

    /** From StasisClient: the command, the frame hooks, leaving the server. */
    public static void init() {
        if (registered) return;
        registered = true;
        NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, Profiler::registerCommand);
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> framePre());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> framePost());
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut.class, e -> {
            Profiler p = cur;
            if (p != null) p.stop("left the server");
        });
    }

    static void registerCommand(RegisterClientCommandsEvent e) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("stasisprofile")
            .executes(c -> offer(c.getSource(), Mode.FULL))
            .then(Commands.literal("start").executes(c -> start(c.getSource(), Mode.FULL)))
            .then(Commands.literal("view")
                .executes(c -> offer(c.getSource(), Mode.VIEW))
                .then(Commands.literal("start").executes(c -> start(c.getSource(), Mode.VIEW))))
            .then(Commands.literal("cancel").executes(c -> {
                Profiler p = cur;
                if (p == null) {
                    c.getSource().sendFailure(Component.literal("No GPU profile is running."));
                    return 0;
                }
                p.stop("cancelled");
                return 1;
            }));
        e.getDispatcher().register(root);
    }

    /** The first step: what will run and what is sent, and a [Start] to click. */
    static int offer(CommandSourceStack src, Mode mode) {
        String cmd = mode == Mode.FULL ? "/stasisprofile start" : "/stasisprofile view start";
        String took = mode == Mode.FULL ? "about 70 s" : "about 20 s";
        MutableComponent start = Component.literal("[Start]").withStyle(ChatFormatting.GREEN, ChatFormatting.UNDERLINE)
            .withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand(cmd)));
        // (three lines, not one paragraph of a hundred words; what is collected stays in full)
        src.sendSuccess(() -> Component.literal("GPU profile (" + took + "): times Stasis' screen effect on your GPU on this view, "
            + "with parts of it switched off in turn and with both data paths" + (mode == Mode.FULL ? ", then a few tiny test shaders" : "")
            + "."), false);
        src.sendSuccess(() -> Component.literal("Collected: GPU and driver, OS, CPU, memory, video settings, window size, language, "
            + "resource and shader pack names, mods and versions, Stasis' client settings, your dimension, whether time stops there, "
            + "how many fields, rifts and the like the effect draws, and the timings. No position or world contents. Saved in "
            + "stasisprofiles/ and uploaded to the server."), false);
        src.sendSuccess(() -> Component.literal("Close the chat after clicking and stand still; the screen will flicker. ").append(start), false);
        return 1;
    }

    static int start(CommandSourceStack src, Mode mode) {
        Minecraft mc = Minecraft.getInstance();
        if (cur != null) {
            src.sendFailure(Component.literal("A GPU profile is already running (/stasisprofile cancel stops it)."));
            return 0;
        }
        if (mc.level == null || mc.player == null) {
            src.sendFailure(Component.literal("Join a world first."));
            return 0;
        }
        try {
            cur = new Profiler(mc, mode);
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.error("GPU profile failed to start", t);
            src.sendFailure(Component.literal("GPU profile failed to start: " + t));
            return 0;
        }
        BugReport.actionBar(mc, "GPU profile: close the chat to start, then stand still");
        return 1;
    }

    // ---- frames

    static void framePre() {
        Profiler p = cur;
        if (p == null) return;
        try {
            p.pre();
        } catch (Throwable t) {
            p.abort("frame", t);
        }
    }

    static void framePost() {
        Profiler p = cur;
        if (p == null) return;
        try {
            p.post();
        } catch (Throwable t) {
            p.abort("frame end", t);
        }
    }

    void pre() {
        long now = Util.getNanos();
        ProfileRun.Phase prev = run.byTag(prevTag);
        if (prev != null && lastFrameNs != 0) {
            prev.interval.add(now - lastFrameNs);
            long ft = mc.getFrameTimeNs();
            if (ft > 0) prev.cpuFrame.add(ft);
        }
        lastFrameNs = now;
        prevTag = -1;
        ProfileHooks.resetFrame();
        Throwable hf = ProfileHooks.failure;
        if (hf != null) {
            // a timestamp write threw inside the renderer: the hooks dropped the timer; carry on without it
            ProfileHooks.failure = null;
            StasisDelvers.LOG.warn("GPU profile {}: the GPU timer failed in a render hook; going on without it", id, hf);
            errors.add("timer (render hook): " + hf);
            closeTimer();
            if ("available".equals(timerState)) {
                // the phases measured so far keep their GPU times; the later ones are marked (notePhase) and timed on the CPU
                ProfileRun.Phase at = run.current();
                timerLostAt = at != null ? at.spec.name() : run.finished() || run.stage() == ProfileRun.Stage.DRAIN ? "the end" : "between phases";
                if (at != null) at.notes.put("timer", "lost during this phase");
                lost("lost at phase " + timerLostAt + ": failed in a render hook: " + hf);
            } else if ("probing".equals(timerState)) unavailable("failed in a render hook: " + hf);
        }
        if (waitingForScreen) {
            if (mc.level != level || mc.player == null) {
                stop("left the level");
                return;
            }
            if (mc.gui.screen() != null) {
                if (Util.getMillis() - requested > SCREEN_WAIT_MS) stop("the chat (or another screen) stayed open");
                return;
            }
            waitingForScreen = false;
            begin();
        }
        if (mc.level != level || mc.player == null) {
            stop("left the level");
            return;
        }
        if (mc.gui.screen() != null && !run.finished() && run.stage() != ProfileRun.Stage.DRAIN) {
            stop("a screen opened");
            return;
        }
        framesSinceApply++;
        // vanilla's inactivity limit (inactivityFpsLimit = afk: 30 fps after 60 s without input) would throttle the late
        // phases of a run the player stands still for; input reported each frame holds it off and changes no option
        mc.getFramerateLimitTracker().onInputReceived();
        ProfileRun.Phase before = run.current();
        run.frame();
        ProfileRun.Phase now2 = run.current();
        if (now2 != null && now2 != before && run.stage() != ProfileRun.Stage.DONE)
            // (the step, not the phase's name: mask_lightning, live_ubo_again meant nothing to players; the file has them)
            BugReport.actionBar(mc, "GPU profile: step " + (run.phases().indexOf(now2) + 1) + "/" + run.phases().size() + ", stand still");
        if (run.finished()) {
            finish();
            return;
        }
        int tag = run.measuringTag();
        if (tag >= 0) {
            var pl = mc.player;
            if (tag != refTag) {
                refTag = tag;
                refX = pl.getX();
                refY = pl.getY();
                refZ = pl.getZ();
                refYaw = pl.getYRot();
                refPitch = pl.getXRot();
                notePhase(run.byTag(tag));
            } else if (Math.abs(pl.getX() - refX) + Math.abs(pl.getY() - refY) + Math.abs(pl.getZ() - refZ) > 0.1
                || Math.abs(pl.getYRot() - refYaw) > 2 || Math.abs(pl.getXRot() - refPitch) > 2) run.markMoved();
            noteThrottle(run.byTag(tag));
            run.countFrame();
        }
        prevTag = tag;
        GpuTimer t = timer;
        if (t != null) {
            try {
                t.beginFrame(tag);
                t.begin(GpuTimer.FRAME);
            } catch (Throwable e) {
                ProfileHooks.failed(e);   // (picked up at the next frame's start, like a render hook's failure)
            }
        }
    }

    void post() {
        if (waitingForScreen || finished) return;
        ProfileRun.Phase p = run.current();
        if (p != null && p.spec.kind() == ProfileRun.Kind.MICRO && micro.variant() != null) {
            try {
                micro.draw(timer);
            } catch (Throwable t) {
                if (t instanceof VirtualMachineError v) throw v;
                // (one variant failing to draw costs that phase, not the run)
                StasisDelvers.LOG.warn("GPU profile {}: micro {} failed to draw", id, micro.variant(), t);
                run.failCurrent("draw: " + t);
                try {
                    micro.close();
                } catch (Throwable t2) {
                    if (t2 instanceof VirtualMachineError v) throw v;
                    errors.add("micro close: " + t2);
                }
            }
        }
        GpuTimer t = timer;
        if (t != null) {
            try {
                t.end(GpuTimer.FRAME);
                t.endFrame();
            } catch (Throwable e) {
                ProfileHooks.failed(e);
            }
        }
    }

    /** What a phase ran under: the chain seen drawing, the requested path and mask, vsync, the fps limit, focus. */
    void notePhase(ProfileRun.Phase p) {
        if (p == null) return;
        p.notes.put("chain_drawn", ProfileHooks.hookSeen ? (ProfileHooks.passesLastFrame > 0 ? ProfileHooks.chainLastFrame : "off") : "unknown (no pass hook)");
        p.notes.put("passes_drawn", ProfileHooks.passesLastFrame);
        p.notes.put("chain_requested", StasisPost.activePath());
        p.notes.put("mask", StasisPost.profileMask);
        p.notes.put("vsync", mc.options.enableVsync().get());
        p.notes.put("fps_limit", mc.getFramerateLimitTracker().getFramerateLimit());
        p.notes.put("focused", mc.isWindowActive());
        p.notes.put("timer", timerLostAt != null ? "lost at phase " + timerLostAt : timer != null ? "gpu" : "none (" + timerState + ")");
        p.notes.put("window", mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
        if (p.spec.kind() == ProfileRun.Kind.MICRO) p.notes.put("target", micro.width() + "x" + micro.height());
    }

    /**
     * While measuring: the effective fps limit was below the configured cap (an iconified window, or a throttle the
     * per-frame input report can't lift), with vanilla's reason; once per phase, at the first such frame.
     */
    void noteThrottle(ProfileRun.Phase p) {
        if (p == null || p.notes.containsKey("fps_throttled")) return;
        var tracker = mc.getFramerateLimitTracker();
        int limit = tracker.getFramerateLimit(), cap = mc.options.framerateLimit().get();
        if (limit < cap) p.notes.put("fps_throttled", tracker.getThrottleReason().name().toLowerCase(Locale.ROOT) + " (" + limit + " < " + cap + ")");
    }

    /** The chat closed: collect the system section, make the timer, start timing. */
    void begin() {
        savedVsync = mc.options.enableVsync().get();
        savedFps = mc.options.framerateLimit().get();
        savedOptions = true;
        ProfileHooks.resetRun();
        ProfileHooks.active = true;
        system = SystemInfo.collect(mc, errors);
        try {
            scene = ProfileJson.GSON.toJsonTree(StasisPost.scene()).getAsJsonObject();
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            errors.add("scene: " + t);
        }
        makeTimer();
        probeStart = Util.getMillis();
        StasisDelvers.LOG.info("GPU profile {} started ({}, path {}, effect {}, timer {})", id, mode, currentPath,
            effectAtStart ? "on" : "off", timer != null ? "probing" : timerWhy);
    }

    void makeTimer() {
        if (NO_TIMER) {
            timerWhy = "forced off (-Dstasis.profile.noTimer=true)";
            return;
        }
        try {
            var device = RenderSystem.getDevice();
            periodNs = device.getDeviceInfo().timestampPeriod();
            if (!(periodNs > 0)) {
                timerWhy = "timestamp period " + periodNs;
                return;
            }
            GpuQueryPool pool = device.createTimestampQueryPool(GpuTimer.QUERIES);
            GpuTimer.Queries q = new GpuTimer.Queries() {
                @Override
                public void write(int index) {
                    RenderSystem.getDevice().createCommandEncoder().writeTimestamp(pool, index);
                }

                @Override
                public OptionalLong[] read(int index, int count) {
                    return pool.getValues(index, count);
                }

                @Override
                public void close() {
                    pool.close();
                }
            };
            timer = new GpuTimer(q, periodNs, s -> {
                ProfileRun.Phase ph = run.byTag(s.tag());
                if (ph != null) ProfileJson.record(ph, s.ns());
            });
            ProfileHooks.timer = timer;
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            timerWhy = "query pool: " + t;
            errors.add("timer: " + t);
            closeTimer();
        }
    }

    /** The probe's verdict: true once decided (available, or unavailable and the fallback set up). */
    boolean decideTimer() {
        if (!"probing".equals(timerState)) return true;
        long el = Util.getMillis() - probeStart;
        if (timer == null) return unavailable(timerWhy == null ? "no timer" : timerWhy);
        if (timer.good() >= 5 && el >= PROBE_MIN_MS / 4) {
            timerState = "available";
            return true;
        }
        if (el >= PROBE_MIN_MS && timer.read() >= 10 && timer.good() == 0)
            return unavailable("results unusable (" + timer.zero() + " frames all zero, " + timer.invalid() + " negative)");
        if (el >= PROBE_MAX_MS)
            return unavailable("no results within " + PROBE_MAX_MS + " ms (" + timer.submitted() + " frames timed, " + timer.read() + " read)");
        return false;
    }

    /** No GPU timer: CPU frame times instead, with vsync off and the fps cap lifted (put back by restore). */
    boolean unavailable(String why) {
        timerState = "unavailable";
        timerWhy = why;
        closeTimer();
        liftLimits(why);
        return true;
    }

    /** The timer worked, then failed: the later phases are timed on the CPU, without vsync or the cap like the fallback. */
    void lost(String why) {
        timerState = "lost";
        timerWhy = why;
        liftLimits(why);
    }

    /**
     * Vsync off and the fps cap at unlimited for the CPU timing. Never once the run has restored (the timer can fail in
     * DRAIN, after restore): that would leave the player's options changed, as nothing restores them again.
     */
    void liftLimits(String why) {
        if (run.restored() || finished || !savedOptions) return;
        var o = mc.options;
        if (o.enableVsync().get()) {
            o.enableVsync().set(false);
            optionsChanged = true;
        }
        if (o.framerateLimit().get() != UNLIMITED_FPS) {
            o.framerateLimit().set(UNLIMITED_FPS);
            optionsChanged = true;
        }
        StasisDelvers.LOG.info("GPU profile {}: no GPU timer ({}); CPU frame times, vsync off and no fps cap for the run", id, why);
    }

    /**
     * Vsync and the fps cap back to the player's values when they differ (idempotent: restore and finish both call it),
     * then options.txt saved once if the run changed them: a save during the run (F11, the options screen) may have
     * written the run's values, and saving now writes the player's own back.
     */
    void putBackOptions() {
        if (!savedOptions) return;
        var o = mc.options;
        if (o.enableVsync().get() != savedVsync) o.enableVsync().set(savedVsync);
        if (o.framerateLimit().get() != savedFps) o.framerateLimit().set(savedFps);
        if (optionsChanged) {
            optionsChanged = false;
            o.save();
        }
    }

    void closeTimer() {
        GpuTimer t = timer;
        timer = null;
        ProfileHooks.timer = null;
        if (t != null) {
            try {
                t.close();
            } catch (Throwable e) {
                if (e instanceof VirtualMachineError v) throw v;
                errors.add("timer close: " + e);
            }
        }
    }

    // ---- ProfileRun.Host

    @Override
    public long nowMs() {
        return Util.getMillis();
    }

    @Override
    public String apply(ProfileRun.Spec s) {
        framesSinceApply = 0;
        StasisPost.profileOff = false;
        StasisPost.profileMask = 0;
        // (a texture path from the config may never have been probed, if the effect was off when the run began)
        StasisPost.overridePath(path(currentPath) == StasisPost.DataPath.TEXTURE && ChainProbe.problem(StasisPost.EFFECT_TEX) != null
            ? StasisPost.DataPath.UBO : path(currentPath));
        String noEffect = "the Stasis effect isn't drawn in this dimension";
        switch (s.kind()) {
            case PROBE -> {
            }
            case LIVE -> {
                if (!effectAtStart && !currentPath.equals(s.arg())) return noEffect;
                // the texture chain may never have loaded here: one that doesn't compile would go through
                // ShaderManager.getPostChain's resource-pack recovery, so it's probed first and the phase fails instead
                if (path(s.arg()) == StasisPost.DataPath.TEXTURE) {
                    String why = ChainProbe.problem(path(s.arg()).effect());
                    if (why != null) throw new IllegalStateException("the " + s.arg() + " chain doesn't compile on this GPU: " + why);
                }
                StasisPost.overridePath(path(s.arg()));
            }
            case OFF -> {
                if (!effectAtStart) return noEffect;
                StasisPost.profileOff = true;
            }
            case MASK -> {
                if (!effectAtStart) return noEffect;
                StasisPost.profileMask = maskBit(s.arg());
            }
            case MICRO -> {
                if (timer == null) return "no GPU timer";
                micro.select(s.arg());
            }
        }
        return null;
    }

    @Override
    public boolean ready(ProfileRun.Spec s) {
        if (framesSinceApply < APPLY_FRAMES) return false;
        return switch (s.kind()) {
            case PROBE -> decideTimer();
            case LIVE -> !effectAtStart || drawing(s.arg());
            case OFF -> !StasisPost.effectOn() && ProfileHooks.passesLastFrame == 0;
            case MASK -> drawing(currentPath);
            case MICRO -> micro.ready();
        };
    }

    /**
     * Whether the Stasis chain of this data path ("ubo" / "texture") ran its passes in the last finished frame, as the
     * pass hook (PostPassProfileMixin) counted them. The requested chain alone isn't enough: one that fails to load
     * anyway is requested (StasisPost.activePath) but never draws, and would look very fast. Without the hook (no Stasis
     * pass went through it this run: the mixin not applied, or another mod changed PostPass), the requested chain once
     * 20 frames have passed since the phase's setup; finish() then adds an error saying the phases waited on it.
     */
    boolean drawing(String path) {
        if (ProfileHooks.hookSeen) return ProfileHooks.passesLastFrame > 0 && path.equals(ProfileHooks.chainLastFrame);
        return path.equals(StasisPost.activePath()) && framesSinceApply >= 20;
    }

    @Override
    public void restore() {
        List<Runnable> steps = List.of(
            () -> StasisPost.overridePath(null),
            () -> StasisPost.profileOff = false,
            () -> StasisPost.profileMask = 0,
            this::putBackOptions,
            micro::close);
        for (Runnable r : steps) {
            try {
                r.run();
            } catch (Throwable t) {
                if (t instanceof VirtualMachineError v) throw v;
                StasisDelvers.LOG.warn("GPU profile {}: restore step failed", id, t);
                errors.add("restore: " + t);
            }
        }
    }

    // ---- the end

    /** Cancel (the command, a screen, leaving): restore now, save what there is (not uploaded). */
    void stop(String why) {
        if (finished) return;
        if (waitingForScreen) {
            // nothing was changed yet
            finished = true;
            cur = null;
            BugReport.say(mc, Component.literal("GPU profile not started: " + why + ".").withStyle(ChatFormatting.YELLOW));
            return;
        }
        run.cancel(why);
        finish();
    }

    void abort(String where, Throwable t) {
        StasisDelvers.LOG.error("GPU profile {} failed in {}", id, where, t);
        errors.add(where + ": " + t);
        try {
            if (waitingForScreen) {
                finished = true;
                cur = null;
                BugReport.say(mc, Component.literal("GPU profile failed: " + t).withStyle(ChatFormatting.RED));
            } else {
                run.cancel("error: " + t);
                finish();
            }
        } catch (Throwable t2) {
            if (t2 instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.error("GPU profile {}: cleanup failed", id, t2);
            ProfileHooks.active = false;
            try {
                restore();
            } finally {
                closeTimer();
                ProfileHooks.resetRun();
                cur = null;
                finished = true;
            }
        }
        if (t instanceof VirtualMachineError v) throw v;
    }

    /** The run is done or cancelled (its restore has run): the JSON, the file, the upload and the chat summary. */
    void finish() {
        if (finished) return;
        finished = true;
        if (cur == this) cur = null;
        if (!run.restored()) restore();   // (safety net: ProfileRun restores on done and cancel)
        try {
            putBackOptions();   // (again, whatever happened since the restore)
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.warn("GPU profile {}: putting the options back failed", id, t);
            errors.add("restore options: " + t);
        }
        closeTimer();
        ProfileHooks.active = false;
        if (effectAtStart && !ProfileHooks.hookSeen)
            errors.add("pass hook: no Stasis pass went through PostPassProfileMixin (not applied?): no per-pass timing; phases waited on the requested chain");
        ProfileHooks.resetRun();
        boolean cancelled = run.stage() == ProfileRun.Stage.CANCELLED;
        byte[] gz;
        Path file;
        List<String> lines;
        try {
            JsonObject timerJson = new JsonObject();
            timerJson.addProperty("state", timerState);
            if (timerWhy != null) timerJson.addProperty("why", timerWhy);
            timerJson.addProperty("period_ns", periodNs);
            timerJson.addProperty("debug_no_timer", NO_TIMER);
            timerJson.addProperty("debug_fail_micro", Micro.FAIL);
            JsonObject sys = system != null ? system : new JsonObject();
            JsonObject o = ProfileJson.build(id, created, mode.name().toLowerCase(Locale.ROOT) + (cancelled ? " (cancelled)" : ""), sys, timerJson, run,
                errors, BugReport.redactor(mc));
            o.addProperty("current_path", currentPath);
            o.addProperty("effect_at_start", effectAtStart);
            if (scene != null) o.add("scene", scene);   // (numbers and fixed keys only: nothing to redact)
            if (timerLostAt != null) timerJson.addProperty("lost_at", timerLostAt);
            lines = ProfileJson.summary(run, currentPath);
            gz = ProfileJson.gzip(o);
            file = save(gz);
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.error("GPU profile {}: couldn't write the profile", id, t);
            BugReport.say(mc, Component.literal("GPU profile failed: couldn't write it: " + t).withStyle(ChatFormatting.RED));
            return;
        }
        StasisDelvers.LOG.info("GPU profile {} saved: {} ({} bytes){}", id, file.getFileName(), gz.length, cancelled ? ", cancelled: " + run.cancelReason() : "");
        // a run that failed (rather than one the player stopped) is uploaded: the broken run from an old GPU is the
        // profile most wanted
        boolean failed = cancelled && run.cancelReason() != null && run.cancelReason().startsWith("error: ");
        if (failed) {
            BugReport.say(mc, Component.literal("GPU profile failed (" + run.cancelReason() + "); settings restored. Uploading what there is.").withStyle(ChatFormatting.YELLOW));
            ProfileUpload.send(gz, r -> BugReport.say(mc, Component.literal("Upload: " + r + " (" + file.getFileName() + ")")));
            return;
        }
        if (cancelled) {
            BugReport.say(mc, Component.literal("GPU profile cancelled (" + run.cancelReason() + "); settings restored. The partial profile is in stasisprofiles/"
                + file.getFileName() + " (not uploaded).").withStyle(ChatFormatting.YELLOW));
            return;
        }
        BugReport.say(mc, Component.literal("GPU profile done; settings restored.").withStyle(ChatFormatting.GREEN));
        for (String l : lines) BugReport.say(mc, Component.literal(l));
        ProfileUpload.send(gz, r -> BugReport.say(mc, Component.literal("Upload: " + r + " (" + file.getFileName() + ")")));
    }

    /** {@code <game>/stasisprofiles/<utc>.json.gz} (-1, -2.. if taken), written to a tmp file and moved. */
    Path save(byte[] gz) throws IOException {
        Path dir = mc.gameDirectory.toPath().resolve("stasisprofiles");
        Files.createDirectories(dir);
        String base = id.substring("profile-".length(), "profile-".length() + 15);
        Path f = dir.resolve(base + ".json.gz");
        for (int i = 1; Files.exists(f); i++) f = dir.resolve(base + "-" + i + ".json.gz");
        Path tmp = Files.createTempFile(dir, "profile-", ".tmp");
        try {
            Files.write(tmp, gz);
            try {
                Files.move(tmp, f, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, f);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
        return f;
    }

    /** Running (tests, the bug report). */
    public static boolean running() {
        return cur != null;
    }
}
