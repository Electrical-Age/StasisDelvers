package org.erisia.stasis.client;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.FrameGraphSetupEvent;
import org.erisia.stasis.ClientFields;
import org.erisia.stasis.Field;
import org.erisia.stasis.Stasis;
import org.erisia.stasis.StasisDelvers;
import org.erisia.stasis.StasisNet;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * The desaturation of stopped land and the freeze warning: a post effect (assets/stasisdelvers/post_effect/stasis.json)
 * that reads the depth buffer. It learns where the fields are from SLOTS floats in the StasisData uniform block,
 * written every frame (the layout is in shaders/post/stasis.fsh). They were a texture of packed floats until
 * StasisDelvers#1 (rbb30) measured its per-pixel fetch and unpack as most of the pass's GPU cost. Requested through
 * the player's active post effects while the player is in a dimension where time stops.
 */
public final class StasisPost {
    private StasisPost() {
    }

    public static final Identifier EFFECT = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "stasis");
    /** init() has run (the textures the chain binds exist). */
    static boolean ready;
    /** The last frame's slots (StasisReport). */
    static float[] last;
    /** The slot count: 1024 x 5 (once a texture's rows; the shader's block is vec4 D[1280], 20 KB). */
    static final int WIDTH = 1024, ROWS = 5, SLOTS = WIDTH * ROWS;
    /**
     * Fields: at most MAX_FIELDS (stasis.fsh; was 13 in shared slots: Baughn asked for more, as rift querns come in
     * numbers), FIELD_STRIDE slots each from FIELD_BASE (the 5th row): 10 core (centre, radius, ...), then the shield
     * (amber, dropout, side, remnant eddy clock) at +10, then the stretch (e, s, w, n) at +14, then at +18 an
     * acceleration field's rate (0 for the rest: Field.fast; λ-Nero: its shield turns gold and its hexes shimmer faster).
     */
    /** Riftstone rooms (Rooms): ROOM_BASE count, then 6 slots a room (stasis.fsh; in the old free block 32-161). */
    static final int ROOM_BASE = 32, MAX_ROOMS = 16;
    static double sq(double v) {
        return v * v;
    }

    /**
     * The projection the level was drawn with this frame (GameRendererMixin: vanilla's projection times the view bob,
     * the hurt tilt and the nausea warp), or null when the hook didn't run. CameraRenderState.projectionMatrix lacks
     * all three, so world positions rebuilt from depth with it swayed as the camera bobbed (Baughn: "view bobbing
     * moves fields").
     */
    private static Matrix4f levelProjection;

    /** GameRendererMixin, in renderLevel: the projection the level is drawn with (null at the start of the frame). */
    public static void levelProjection(Matrix4f m) {
        levelProjection = m == null ? null : new Matrix4f(m);
    }

    /**
     * Follow the view bob and hurt tilt the level was drawn with (Baughn: the fields swayed as the camera bobbed). The
     * first try put the bob's shift inside the post matrix and made the hexes jump (7da4925); now only its turn goes
     * there and the eye moves by the shift. -Dstasis.bobProjection=false turns it off.
     */
    static final boolean BOB_PROJECTION = !"false".equals(System.getProperty("stasis.bobProjection"));

    /**
     * The bob as the level applied it this frame: B with level projection = camera projection x B (view bob, hurt tilt,
     * nausea warp), or null when not in use. B is affine: a linear part and the view bob's sideways and downward shift.
     */
    static Matrix4f bob(net.minecraft.client.renderer.state.level.CameraRenderState cs) {
        Matrix4f p = BOB_PROJECTION ? levelProjection : null;
        return p == null ? null : new Matrix4f(cs.projectionMatrix).invert().mul(p);
    }

    /**
     * projection x view rotation as the post shaders invert it. With the bob, only its linear part goes in here; its
     * shift moves the eye instead ({@link #eye}). The shaders cast every ray from the camera's position, so a shift
     * inside the matrix put each ray's start a few centimetres off; rebuilt from a point near the near plane (the sky
     * and the shells read depth there), its direction swung wildly as the camera bobbed (AdventurAgent: the hexes
     * jumped every frame while walking, steady with the bob off or under the hurt tilt alone).
     */
    static Matrix4f viewProjection(net.minecraft.client.renderer.state.level.CameraRenderState cs) {
        Matrix4f b = bob(cs);
        Matrix4f m = new Matrix4f(cs.projectionMatrix);
        if (b != null) m.mul(new Matrix4f(b).setTranslation(0, 0, 0));
        return m.mul(cs.viewRotationMatrix);
    }

    /**
     * Where the eye really is: the camera's position, moved by the view bob's shift (with B = [L | t], the bobbed view
     * has its origin at -L^-1 t in the camera's view space, turned into the world by the view rotation's inverse).
     */
    static net.minecraft.world.phys.Vec3 eye(net.minecraft.client.renderer.state.level.CameraRenderState cs) {
        Matrix4f b = bob(cs);
        if (b == null) return cs.pos;
        org.joml.Vector3f t = b.getTranslation(new org.joml.Vector3f());
        org.joml.Vector3f e = new Matrix4f(b).setTranslation(0, 0, 0).invert().transformPosition(t.negate());
        new Matrix4f(cs.viewRotationMatrix).invert().transformPosition(e);
        return cs.pos.add(e.x, e.y, e.z);
    }

    static final int FIELD_BASE = 4096, FIELD_STRIDE = 19, MAX_FIELDS = 32, SHIELD_OFF = 10, STRETCH_OFF = 14, SPEED_OFF = 18;
    /** Drifting deeps: at most MAX_DEEPS (stasis.fsh MAX_DEEPS), DEEP_STRIDE slots each from DEEP_BASE. */
    static final int DEEP_BASE = 1024, DEEP_STRIDE = 12, MAX_DEEPS = 24;
    /** Ground grids (G x G surface heights) of the drifting deeps (GROUND_BASE + G*G i) and the static deeps (STATIC_GROUND_BASE + G*G i). */
    static final int G = 8, GROUND_BASE = 2048, STATIC_GROUND_BASE = GROUND_BASE + G * G * MAX_DEEPS;
    /** Static deep i's inhale before a puff (INHALE + i, i < 4), and the possessed eyes (POSSESSED: the count, then 3 a
     *  point, at most 16: up to 1648). stasis.fsh reads the same slots. (The inhale was at 1597 + i, so the fourth rift's
     *  wrote the eye count's slot: review of 2026-11-09.) */
    static final int INHALE = 1812, POSSESSED = 1600, MAX_EYES = 16;
    /** A deep's ground grid, absolute surface y (grid()). */
    record Grid(double ox, double oz, double step, float[] h, float min, float max, boolean complete, long made) {
        /** The bilinear ground at (x, z), clamped to the grid (stasis.fsh groundAt). */
        double at(double x, double z) {
            double lx = Math.max(0, Math.min(G - 1 - 1e-3, (x - ox) / step)), lz = Math.max(0, Math.min(G - 1 - 1e-3, (z - oz) / step));
            int i = (int) lx, j = (int) lz;
            double fx = lx - i, fz = lz - j;
            double a = h[j * G + i] * (1 - fx) + h[j * G + i + 1] * fx, b = h[(j + 1) * G + i] * (1 - fx) + h[(j + 1) * G + i + 1] * fx;
            return a * (1 - fz) + b * fz;
        }
    }
    static final java.util.Map<Integer, Grid> grids = new java.util.HashMap<>();
    static final int GRID_TICKS = 10;
    /** A drifting deep's ground lattice spacing: G - 1 steps cover radius + 6 (at most ~54) on both sides plus a step of slack. */
    static final double MOVING_STEP = 19;

    /**
     * Spreading mode: the rank window, SPREAD_WINDOW x SPREAD_WINDOW cells of the client's rank tiles round the camera
     * (one rank per texel, int bits in rgba; stasis.fsh spreadRank), its first cell in slots 198, 199, P in 197.
     */
    static final Identifier SPREAD = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "textures/effect/spreadranks.png");
    /** The far drifting deeps for Distant Horizons' terrain, refreshed once a second (spreadFrame's caller). */
    static List<org.erisia.stasis.Deeps.Deep> farDeeps;
    static long farDeepsAt;
    static final int SPREAD_WINDOW = 256;   // (8192 blocks: Distant Horizons' far terrain; 64 was the vanilla view, Nero)
    /** Re-centred once the camera is this many cells off the window's centre (64 cells = 2048 blocks; terrain <= 512 + a cell). */
    static final int SPREAD_RECENTRE = 12;
    static DynamicTexture spreadTexture;
    /** The window's first cell, and what it was filled from (refilled when the tiles or the map change). */
    static int spreadX0 = Integer.MIN_VALUE, spreadZ0;
    static int spreadGeneration = -1;
    static Object spreadMap;

    /** On the render thread (texture creation asserts it): the first frame. */
    static void init() {
        ready = true;
        spreadTexture = new DynamicTexture(() -> "stasisdelvers spread ranks", SPREAD_WINDOW, SPREAD_WINDOW, true);
        Minecraft.getInstance().getTextureManager().register(SPREAD, spreadTexture);
        StrataMask.init();
        Minecraft.getInstance().getTextureManager().register(DH_DEPTH, new DhDepthTexture(false));
        Minecraft.getInstance().getTextureManager().register(DH_COLOR, new DhDepthTexture(true));
        if (DhDepthTexture.DH) org.erisia.stasis.compat.dh.DhDepth.init();
    }

    /** Distant Horizons' depth for the passes (DhDepthTexture; Nero: the grey followed the camera over DH's LODs). */
    static final Identifier DH_DEPTH = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "textures/effect/dh_depth.png"),
        DH_COLOR = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "textures/effect/dh_color.png");   // (the chain's "location" is textures/effect/<name>.png: AdventurAgent's debug showed the missing texture)

    static void tick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        List<Identifier> effects = mc.player.getActivePostEffects();
        // only once its textures exist: the chain binds them when it loads
        boolean want = ready && (Stasis.stops(mc.level) || returnsOnly(mc.level));
        if (want != effects.contains(EFFECT)) {
            List<Identifier> l = new ArrayList<>(effects);
            if (want) l.add(EFFECT);
            else l.remove(EFFECT);
            mc.player.setActivePostEffects(l);
        }
    }

    /**
     * A level where time runs but a lance's return rifts hang (spreading mode: the Nether until the spread is complete,
     * the End until it stills; AdventurAgent: the return rift at a Nether pad wasn't drawn, though it worked as a door).
     * The post chain runs there for them alone, with all the land running: their black, fringe, mist and eye, as a rift
     * in the overworld's running land, and nothing grey. A chronal damper's room there (the Nether; Baughn 2026-12-05)
     * needs the same: all the land running but the stopped room, grey.
     */
    static boolean returnsOnly(net.minecraft.world.level.Level level) {
        if (Stasis.stops(level)) return false;
        int seed = ClientFields.deepSeed();
        return seed != 0 && org.erisia.stasis.StaticDeeps.hasReturns(seed) || Stasis.gated(level);
    }

    private static List<org.erisia.stasis.StaticDeeps.Deep> nearCache = List.of();
    private static double nearX = Double.NaN, nearY, nearZ;
    private static int nearRange, nearSeed;
    private static long nearAt;

    /** The static deeps within range (StaticDeeps.near), looked up again after 32 blocks of movement, 2 s (a new
     *  return rift) or a change of range (over Distant Horizons' kilometres it's hundreds of cells). */
    static List<org.erisia.stasis.StaticDeeps.Deep> nearRifts(double x, double y, double z, int range) {
        int seed = ClientFields.deepSeed();
        long now = System.currentTimeMillis();
        if (Double.isNaN(nearX) || range != nearRange || seed != nearSeed || now - nearAt > 2000
            || Math.abs(x - nearX) + Math.abs(y - nearY) + Math.abs(z - nearZ) > 32) {
            nearAt = now;
            nearCache = org.erisia.stasis.StaticDeeps.near((float) x, (float) y, (float) z, range + 92, seed);
            nearX = x;
            nearY = y;
            nearZ = z;
            nearRange = range;
            nearSeed = seed;
        }
        return nearCache;
    }

    static void frame(FrameGraphSetupEvent e) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (!ready) init();
        var camState = e.getCameraState();
        float[] d = new float[SLOTS];
        Matrix4f vp = viewProjection(camState).invert();
        vp.get(d, 0);   // column-major
        if (DhDepthTexture.DH) org.erisia.stasis.compat.dh.DhDepth.fill(d);
        var cam = eye(camState);
        double fx = Math.floor(cam.x), fy = Math.floor(cam.y), fz = Math.floor(cam.z);
        d[16] = (float) fx;
        d[17] = (float) fy;
        d[18] = (float) fz;
        d[19] = (float) (cam.x - fx);
        d[20] = (float) (cam.y - fy);
        d[21] = (float) (cam.z - fz);
        boolean returnsOnly = returnsOnly(mc.level);
        d[22] = Stasis.stops(mc.level) || returnsOnly ? 1 : 0;
        d[23] = StasisNet.clientFreeze;
        // all time-driven visuals on the smoothed clock: in a slow field the client ticks slowly and the server's time
        // packet steps its game time every second (AdventurAgent: the whole screen stepped once a second)
        double clock = weatherClock(mc);
        // the drifting weather's clock, warped by storms (Storms.tau: up to 10x); pockets and the eye keep real time
        double wclock = org.erisia.stasis.Storms.tau(ClientFields.deepSeed(), org.erisia.stasis.Storms.clientOverrideForClient(),
            org.erisia.stasis.Storms.clientOrigin(), clock);
        debugFrame++;
        d[29] = (float) ((clock % 1200.0));
        // eddy time (Eddies.time), with the partial tick so the mist drifts smoothly
        d[30] = (float) (clock % (1048576 / 20.0));
        int[] spawn = Stasis.spawnArea(mc.level);
        if (returnsOnly) {   // (time runs everywhere here: the spawn area's rectangle over the whole world)
            d[25] = d[26] = -3.0e7f;
            d[27] = d[28] = 3.0e7f;
        } else if (spawn != null) {
            d[25] = spawn[0];
            d[26] = spawn[1];
            d[27] = spawn[2];
            d[28] = spawn[3];
        } else {
            d[25] = 1;
            d[27] = 0;   // empty
        }
        int n = 0;
        java.util.List<Field> fields = new java.util.ArrayList<>(ClientFields.fields());
        // lulls (Lulls: running-time weather) within the render distance, as column fields without a shell (id < 0)
        if (Stasis.stops(mc.level))
            for (var l : org.erisia.stasis.Lulls.within(cam.x, cam.z, mc.options.getEffectiveRenderDistance() * 16 + 48,
                org.erisia.stasis.Lulls.time(mc.level), ClientFields.deepSeed()))
                fields.add(new Field(-1 - l.id(), l.x(), cam.y, l.z(), l.radius(), true));
        // a collapsing field is held for a moment after it goes, until its remnant arrives (the block update can come a
        // frame later: AdventurAgent saw the shield blank for a frame as it froze)
        long nowN = System.nanoTime();
        java.util.Set<Integer> live = new java.util.HashSet<>();
        for (Field f : fields) live.add(f.id());
        LAST_COLLAPSING.entrySet().removeIf(h -> !live.contains(h.getKey()) && (nowN - h.getValue().nanos() > 1_500_000_000L
            || Remnants.has(net.minecraft.core.BlockPos.containing(h.getValue().field().x(), h.getValue().field().y(), h.getValue().field().z()))));
        for (var h : LAST_COLLAPSING.entrySet()) if (!live.contains(h.getKey())) fields.add(h.getValue().field());
        // the nearest MAX_FIELDS (Argon: the first 13 in list order let far querns hide a new tower's field), live ones
        // before remnants; not those whose centre's chunk this client hasn't loaded (Baughn: their shields drew through
        // terrain that wasn't there yet)
        fields.removeIf(f -> !mc.level.getChunkSource().hasChunk((int) Math.floor(f.x()) >> 4, (int) Math.floor(f.z()) >> 4));
        fields.sort(java.util.Comparator.comparingDouble(f -> gap(f, cam.x, cam.y, cam.z)));
        for (Field f : fields) {
            if (n == MAX_FIELDS) break;
            double sc = live.contains(f.id()) ? shownCollapse(f) : f.collapse();
            if (f.collapse() > 0 && live.contains(f.id())) LAST_COLLAPSING.put(f.id(), new Held(f.withCollapse(sc), nowN));
            int o = FIELD_BASE + FIELD_STRIDE * n++;
            d[o] = (float) (f.x() - fx);
            d[o + 1] = (float) (f.y() - fy);
            d[o + 2] = (float) (f.z() - fz);
            d[o + 3] = (float) shownRadius(f);
            d[o + 4] = (float) sc;
            d[o + 5] = (float) f.failing();
            d[o + 6] = f.id() < 0 ? -1 : f.column() ? 1 : 0;   // (-1: a lull, a column with no shell)
            d[o + 7] = f.seed();
            d[o + 8] = f.formedAt() > 0
                ? (mc.level.getGameTime() - f.formedAt() + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)) / 20f : -1;
            int sh = o + SHIELD_OFF;
            d[sh] = (float) f.amber();
            d[sh + 1] = (float) f.dropout();
            d[sh + 2] = (float) f.side();
            putStretch(d, n - 1, shownStretch(f));
            d[o + SPEED_OFF] = f.fast() ? (float) f.rate() : 0;
        }
        // frozen remnants of collapsed towers (column 2: the shader draws them at a fixed time, and time doesn't run there),
        // nearest first, in the slots left
        var rems = new java.util.ArrayList<>(Remnants.all());
        rems.removeIf(re -> !mc.level.getChunkSource().hasChunk(re.getKey().getX() >> 4, re.getKey().getZ() >> 4));
        rems.sort(java.util.Comparator.comparingDouble(re -> re.getKey().distToCenterSqr(cam.x, cam.y, cam.z)));
        for (var re : rems) {
            if (n == MAX_FIELDS) break;
            var rem = re.getValue();
            int o = FIELD_BASE + FIELD_STRIDE * n++;
            d[o] = (float) (re.getKey().getX() + 0.5 - fx);
            d[o + 1] = (float) (re.getKey().getY() + 0.5 - fy);
            d[o + 2] = (float) (re.getKey().getZ() + 0.5 - fz);
            d[o + 3] = (float) rem.radius();
            d[o + 4] = (float) rem.collapse();
            d[o + 5] = 1;
            d[o + 6] = 2;
            d[o + 7] = rem.seed();
            d[o + 8] = -1;
            int sh = o + SHIELD_OFF;
            d[sh] = 1;
            d[sh + 1] = (float) rem.dropout();
            d[sh + 2] = (float) rem.side();
            putStretch(d, n - 1, rem.stretch() == null ? Field.Stretch.ONE : rem.stretch());
            d[o + 9] = (float) ((rem.frozeAt() / 20.0) % 1200.0);              // (the clocks as it froze: [29], [30])
            d[sh + 3] = (float) ((rem.frozeAt() / 20.0) % (1048576 / 20.0));
        }
        d[24] = n;
        // riftstone rooms (Rooms): up to MAX_ROOMS boxes, nearest first, relative to floor(camera): [32] count, [33 + 6i]
        // min x y z, max x y z (exclusive), walls included. An accelerator's lights up in colour with its walls. A stopped
        // damper's goes grey with its walls, whatever runs round it (AdventurAgent: seen through riftstone glass, the
        // glass is the nearest surface, so a cells-only box left the room in colour), marked by a max x half a block
        // short (the shader's integer block test reads it the same). A slowed damper's isn't drawn.
        var rooms = new java.util.ArrayList<>(org.erisia.stasis.Rooms.all(mc.level));
        rooms.removeIf(r -> r.slow() && r.rate() > 0);
        rooms.sort(java.util.Comparator.comparingDouble(r -> sq(r.x0() + r.sx() / 2.0 - cam.x) + sq(r.y0() + r.sy() / 2.0 - cam.y) + sq(r.z0() + r.sz() / 2.0 - cam.z)));
        int nr = Math.min(MAX_ROOMS, rooms.size());
        d[ROOM_BASE] = nr;
        for (int i = 0; i < nr; i++) {
            var r = rooms.get(i);
            int o = ROOM_BASE + 1 + 6 * i, wall = 1;
            d[o] = (float) (r.x0() - wall - fx);
            d[o + 1] = (float) (r.y0() - wall - fy);
            d[o + 2] = (float) (r.z0() - wall - fz);
            d[o + 3] = (float) (r.x0() + r.sx() + wall - fx - (r.slow() ? 0.5 : 0));
            d[o + 4] = (float) (r.y0() + r.sy() + wall - fy);
            d[o + 5] = (float) (r.z0() + r.sz() + wall - fz);
        }
        // the client's render distance in blocks (terrain ends, and vanilla's render-distance fog with it, there)
        float view = mc.options.getEffectiveRenderDistance() * 16f;
        d[216] = view;
        // drifting deeps within the render distance (Deeps), nearest first: centre - floor(camera) (x, z), radius,
        // strength, local surface y - floor(camera y), edge-noise id; at most MAX_DEEPS
        int nd = 0;
        if (Stasis.stops(mc.level)) {
            double t = wclock;
            List<org.erisia.stasis.Deeps.Deep> deeps = new ArrayList<>();
            List<Double> gaps = new ArrayList<>();
            for (var dp : org.erisia.stasis.Deeps.calmed(mc.level, org.erisia.stasis.Deeps.within((float) cam.x, (float) cam.z, view + 50, t, ClientFields.deepSeed()))) {
                // the shader's cylinder is radius + 6 (ragged edge); past the render distance it's fogged away
                double gap = Math.hypot(dp.x() - cam.x, dp.z() - cam.z) - dp.radius();
                if (gap - 6 > view || dp.strength() <= 0) continue;
                deeps.add(dp);
                gaps.add(gap);
            }
            Integer[] order = new Integer[deeps.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(gaps::get));
            for (int i : order) {
                if (nd == MAX_DEEPS) break;
                var dp = deeps.get(i);
                double surface = surface(mc, dp.x(), dp.z(), cam.y - 10);
                Grid g = grid(mc, dp.id(), dp.x(), dp.z(), dp.radius() + 6, (float) surface, true);
                packGrid(d, GROUND_BASE + G * G * nd, g, fy);
                // the deep's surface for the shader: the ground grid at the centre (bilinear on the fixed lattice), not
                // the centre column itself, which hops onto trunks and back as the deep moves (the tint blinked off)
                surface = g.at(dp.x(), dp.z());
                int o = DEEP_BASE + DEEP_STRIDE * nd++;
                d[o + 6] = (float) (g.min() - fy);
                d[o + 7] = (float) (g.max() - fy);
                d[o + 8] = (float) (g.ox() - fx);
                d[o + 9] = (float) (g.oz() - fz);
                d[o + 10] = (float) g.step();
                if (DEBUG_DEEPS) StasisDelvers.LOG.info("deep frame={} clock={} id={} x={} z={} r={} st={} surface={} gmin={} gmax={} complete={}",
                    debugFrame, String.format("%.3f", t), dp.id(), String.format("%.2f", dp.x()), String.format("%.2f", dp.z()),
                    String.format("%.2f", dp.radius()), String.format("%.3f", dp.strength()), surface, g.min(), g.max(), g.complete());
                d[o] = (float) (dp.x() - fx);
                d[o + 1] = (float) (dp.z() - fz);
                d[o + 2] = dp.radius();
                d[o + 3] = dp.strength() + (dp.puff() ? 2 : 0);   // (stasis.fsh: over 1.5 = a puff from a rift)
                d[o + 4] = (float) (surface - fy);
                d[o + 5] = dp.id() & 0xFFFFFF;
            }
        }
        d[31] = nd;
        // Distant Horizons' far terrain: the drifting deeps out to its distance (horizontal only: no ground grid that far),
        // for the spread's "a deep stops running land" there (AdventurAgent: a lake under one read running): [1900] count,
        // [1901 + 5i ..] centre - floor(camera) (x, z), radius, strength (+2 a puff), id; nearest first, at most 24
        d[1900] = 0;
        if (d[1700] > 0.5 && Stasis.stops(mc.level)) {
            // (once a second, not every frame: over DH's 8 km the search cost ~6 ms a frame, AdventurAgent; the deeps
            // drift slowly, and their positions are made relative to the camera below each frame)
            long nowMs = net.minecraft.util.Util.getMillis();
            if (farDeeps == null || nowMs - farDeepsAt > 1000) {
                float far = Math.min(8192f, org.erisia.stasis.compat.dh.DhDepth.farBlocks());
                var found = new ArrayList<>(org.erisia.stasis.Deeps.calmed(mc.level, org.erisia.stasis.Deeps.within((float) cam.x, (float) cam.z, far, wclock, ClientFields.deepSeed())));
                found.removeIf(dp -> dp.strength() <= 0);
                found.sort(java.util.Comparator.comparingDouble(dp -> Math.hypot(dp.x() - cam.x, dp.z() - cam.z) - dp.radius()));
                farDeeps = found.subList(0, Math.min(24, found.size()));
                farDeepsAt = nowMs;
            }
            var all = farDeeps;
            int nf = Math.min(24, all.size());
            d[1900] = nf;
            for (int i = 0; i < nf; i++) {
                var dp = all.get(i);
                int o = 1901 + 5 * i;
                d[o] = (float) (dp.x() - fx);
                d[o + 1] = (float) (dp.z() - fz);
                d[o + 2] = dp.radius();
                d[o + 3] = dp.strength() + (dp.puff() ? 2 : 0);
                d[o + 4] = dp.id() & 0xFFFFFF;
            }
        }
        // the mist's clocks (stasis.fsh mistWind ..), wrapped here in double where each is seamless
        double mt = wclock;
        d[176] = (float) ((0.4 * mt) % 96.0);
        d[177] = (float) ((0.25 * mt) % 96.0);
        d[178] = (float) ((0.02 * mt) % 32.0);
        d[179] = (float) ((0.014 * mt) % 32.0);
        d[180] = (float) ((0.015 * mt) % 32.0);
        d[181] = (float) ((0.0105 * mt) % 32.0);
        d[182] = (float) ((0.39 * mt) % (2 * Math.PI));
        // static deeps near the camera (StaticDeeps): centre - floor(camera), radius, shape id; at most 4
        int ns = 0;
        if ((Stasis.stops(mc.level) || returnsOnly) && ClientFields.deepSeed() != 0) {
            int riftRange = org.erisia.stasis.client.report.ReportConfig.riftRange();
            d[251] = riftRange;
            // nearest first (the shader keeps 4; over a wide range the cells come in grid order)
            var near = new ArrayList<>(nearRifts(cam.x, cam.y, cam.z, riftRange));
            near.sort(java.util.Comparator.comparingDouble(sd -> Math.pow(sd.x() - cam.x, 2) + Math.pow(sd.y() - cam.y, 2) + Math.pow(sd.z() - cam.z, 2)));
            for (var sd : near) {
                if (ns == 4) break;
                if (returnsOnly && !org.erisia.stasis.StaticDeeps.isReturn(sd)) continue;   // (the land's own rifts aren't there yet)
                double dist = Math.sqrt(Math.pow(sd.x() - cam.x, 2) + Math.pow(sd.y() - cam.y, 2) + Math.pow(sd.z() - cam.z, 2));
                if (dist - sd.radius() * 1.5 > riftRange) continue;
                // the mist's reach (stasis.fsh STATIC_REACH): the warped, roughened shape stays within ~1.3 r + 8
                Grid g = grid(mc, ~sd.id(), sd.x(), sd.z(), sd.radius() * 1.3f + 10, sd.y(), false);
                packGrid(d, STATIC_GROUND_BASE + G * G * ns, g, fy);
                d[168 + 2 * ns] = (float) (g.min() - fy);
                d[169 + 2 * ns] = (float) (g.max() - fy);
                int o = 220 + 5 * ns++;
                d[o] = (float) (sd.x() - fx);
                d[o + 1] = (float) (sd.y() - fy);
                d[o + 2] = (float) (sd.z() - fz);
                d[o + 3] = sd.radius();
                d[o + 4] = sd.id() & 0xFFFFFF;
                // its strength (Lance: a breach steps the radius down; 1 unless lanced): the shader shrinks the body, mist and eye
                d[240 + ns - 1] = shownStrength(sd.id(), org.erisia.stasis.StaticDeeps.strength(ClientFields.deepSeed(), sd));
                // the inhale before a puff (0..1 over its last 4 s): the rift's mist draws in and darkens
                double inh = org.erisia.stasis.Deeps.nextPuffIn(sd, wclock, ClientFields.deepSeed());
                d[INHALE + ns - 1] = inh < 4 ? (float) Math.pow(1 - inh / 4, 2) : 0;
                // the eye (λ-Nero): upright at the warped core; it holds its facing and twitches towards the nearest
                // player now and then (saccades: parallax as you walk round it, not a sticker); plus its destination
                float[] core = org.erisia.stasis.StaticDeeps.core(sd);
                d[204 + 3 * (ns - 1)] = (float) (core[0] - fx);
                d[205 + 3 * (ns - 1)] = (float) (core[1] - fy);
                d[206 + 3 * (ns - 1)] = (float) (core[2] - fz);
                double best = Double.MAX_VALUE, want = 0, wantPitch = 0;
                for (var pl : mc.level.players()) {
                    double dx = pl.getX() - core[0], dz = pl.getZ() - core[2], dd = dx * dx + dz * dz + Math.pow(pl.getEyeY() - core[1], 2);
                    if (dd < best) {
                        best = dd;
                        want = Math.atan2(dx, dz);
                        wantPitch = Math.atan2(pl.getEyeY() - core[1], Math.sqrt(dx * dx + dz * dz));
                    }
                }
                // a lance pouring power into it: the eye fixes on the boom's tip (LANCE-v2 point 2)
                for (var l : org.erisia.stasis.LanceBlockEntity.CLIENT.values())
                    if (l.beam() && l.boundId() == sd.id() && l.tip() != null && l.getLevel() == mc.level) {
                        double tx = l.tip().getX() + 0.5 - core[0], tz = l.tip().getZ() + 0.5 - core[2];
                        want = Math.atan2(tx, tz);
                        wantPitch = Math.atan2(l.tip().getY() + 0.5 - core[1], Math.sqrt(tx * tx + tz * tz));
                        break;
                    }
                double yaw = saccade(EYES, sd.id(), want, clock);
                // and up or down (λ-Nero: not held level), within 60 degrees, twitching with the same clock
                d[1808 + ns - 1] = (float) saccade(EYE_PITCHES, sd.id(), Math.max(-1.05, Math.min(1.05, wantPitch)), clock);
                String dest = org.erisia.stasis.Gates.destination(sd);
                int destCode = dest.equals("minecraft:the_end") ? 0 : dest.equals("minecraft:the_nether") ? 1 : 2;
                d[200 + ns - 1] = (float) (yaw + 10 * destCode);
            }
        }
        d[218] = ns;
        // the nearest lance beam (LanceBlockEntity: on while it pours power into its rift): boom tip and eye - floor(camera)
        double bestBeam = 192 * 192;
        for (var l : org.erisia.stasis.LanceBlockEntity.CLIENT.values()) {
            if (!l.beam() || l.tip() == null || l.getLevel() != mc.level) continue;
            double dd = l.tip().distToCenterSqr(cam.x, cam.y, cam.z);
            if (dd >= bestBeam) continue;
            bestBeam = dd;
            float[] eye = l.eye();
            d[244] = (float) (l.tip().getX() + 0.5 - fx);
            d[245] = (float) (l.tip().getY() + 0.5 - fy);
            d[246] = (float) (l.tip().getZ() + 0.5 - fz);
            d[247] = (float) (eye[0] - fx);
            d[248] = (float) (eye[1] - fy);
            d[249] = (float) (eye[2] - fz);
            d[250] = 1;
        }
        // possessed mobs' eyes (Possession): up to 8 hosts within 48 blocks, two points each, drawn purple by the shader
        int ne = 0;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        for (var en : mc.level.entitiesForRendering()) {
            if (ne > 14) break;
            if (!(en instanceof net.minecraft.world.entity.LivingEntity le) || !en.getData(org.erisia.stasis.StasisRegistry.POSSESSED.get())
                || en.distanceToSqr(cam.x, cam.y, cam.z) > 48 * 48) continue;
            for (double[] eye : PossessedLook.eyes(le, pt)) {
                d[POSSESSED + 1 + 3 * ne] = (float) (eye[0] - fx);
                d[POSSESSED + 2 + 3 * ne] = (float) (eye[1] - fy);
                d[POSSESSED + 3 + 3 * ne] = (float) (eye[2] - fz);
                ne++;
            }
        }
        d[POSSESSED] = ne;
        // rift core surroundings (λ-Nero): each core's place on screen (for the lens pull) and the strain on reality,
        // stronger nearer a core, so players can home in by following "darker and greyer"
        Matrix4f fwd0 = viewProjection(camState);
        float strain = 0;
        for (int i = 0; i < ns; i++) {
            float cx = d[204 + 3 * i] + (float) fx, cy = d[205 + 3 * i] + (float) fy, cz = d[206 + 3 * i] + (float) fz;
            double dist = Math.sqrt(Math.pow(cx - cam.x, 2) + Math.pow(cy - cam.y, 2) + Math.pow(cz - cam.z, 2));
            float R = d[223 + 5 * i] * d[240 + i];
            strain = (float) Math.max(strain, 1 - dist / (R * 2.5 + 20));
            org.joml.Vector4f v = new org.joml.Vector4f((float) (cx - cam.x), (float) (cy - cam.y), (float) (cz - cam.z), 1f);
            fwd0.transform(v);
            int o = 1580 + 4 * i;
            d[o] = v.w > 0.05f ? v.x / v.w : 0;
            d[o + 1] = v.w > 0.05f ? v.y / v.w : 0;
            d[o + 2] = (float) dist;
            d[o + 3] = v.w > 0.05f ? 1 : 0;
        }
        d[1596] = Math.max(0, strain);
        lastStrain = Math.max(0, strain);
        // strata weather (rift stage 2): the mask around the camera, and the weather clock per pocket epoch length
        // (wrapped here in double; the shader adds a pocket's phase and carries)
        if (Stasis.stops(mc.level)) StrataMask.frame(cam.x, cam.y, cam.z, ClientFields.deepSeed(), d, fx, fy, fz);
        // storms (stage 3): intensity, warning, the upwind direction, the storm field's noise origin at floor(camera)
        // and its thresholds, and a 16 x 16 ground grid (spacing 16) around the camera for the storm's height band
        if (Stasis.stops(mc.level) && ClientFields.deepSeed() != 0) {
            int seed = ClientFields.deepSeed();
            double[] ov = org.erisia.stasis.Storms.clientOverrideForClient();
            double so = org.erisia.stasis.Storms.clientOrigin();
            double si = org.erisia.stasis.Storms.intensity(seed, ov, so, clock);
            d[1312] = (float) si;
            d[1313] = (float) org.erisia.stasis.Storms.warning(seed, ov, so, clock);
            d[1314] = org.erisia.stasis.Deeps.windAngle(seed);
            if (si > 0) {
                double[] dr = org.erisia.stasis.Deeps.drift(wclock, seed);
                d[1315] = (float) ((fx - dr[0]) / org.erisia.stasis.Storms.SCALE);
                d[1316] = (float) ((fz - dr[1]) / org.erisia.stasis.Storms.SCALE);
                d[1317] = org.erisia.stasis.Storms.threshold(org.erisia.stasis.Storms.mistShare(si));
                d[1318] = org.erisia.stasis.Storms.threshold(org.erisia.stasis.Storms.riftShare(si));
                d[1319] = seed ^ 0x5701;
                double gx = Math.floor(cam.x / 16) * 16 - 120, gz = Math.floor(cam.z / 16) * 16 - 120;
                d[1576] = (float) (gx - fx);
                d[1577] = (float) (gz - fz);
                for (int j = 0; j < 16; j++)
                    for (int i = 0; i < 16; i++)
                        d[1320 + j * 16 + i] = (float) (surface(mc, gx + i * 16, gz + j * 16, cam.y - 10) - fy);
            }
        }
        spreadFrame(mc, d, cam.x, cam.z);
        int[] periods = {600, 900, 1200, 1800};
        for (int i = 0; i < 4; i++) {
            d[188 + i] = (float) (clock - Math.floor(clock / periods[i]) * periods[i]);
            d[192 + i] = (float) Math.floor(clock / periods[i]);
        }
        long now = mc.level.getGameTime();
        grids.values().removeIf(g -> now - g.made() > 200);
        // lightning bolts (BoltRenderer), projected to the screen
        Matrix4f fwd = viewProjection(camState);
        d[256] = BoltRenderer.fill(d, 260, 150, fwd, cam);
        BoltRenderer.groups(d, 260, (int) d[256]);
        last = d;
        // (only while the effect is on: elsewhere nothing reads the slots, and loading the chain in every world would
        // compile it there too, and a failed compile triggers resource-pack recovery)
        if (mc.player != null && mc.player.getActivePostEffects().contains(EFFECT)) upload(mc, d);
    }

    static final String BLOCK = "StasisData";
    private static java.nio.ByteBuffer staging;

    /**
     * Writes the slots into each Stasis pass's StasisData block. post_effect/stasis.json declares the group with one
     * placeholder vec4 (so the pipeline binds it), and PostPass makes a 16-byte buffer from that: the first time a pass
     * is seen, its buffer is swapped for a full-size writable one (the pass closes it with the chain, on a reload).
     * Done here, before the frame graph runs the chain, every frame.
     */
    static void upload(Minecraft mc, float[] d) {
        PostChain chain = mc.getShaderManager().getPostChain(EFFECT, LevelTargetBundle.MAIN_TARGETS);
        if (chain == null) return;
        if (staging == null) staging = java.nio.ByteBuffer.allocateDirect(SLOTS * 4).order(java.nio.ByteOrder.nativeOrder());
        staging.clear();
        staging.asFloatBuffer().put(d);
        var device = RenderSystem.getDevice();
        var encoder = device.createCommandEncoder();
        for (PostPass pass : chain.passes) {
            GpuBuffer buf = pass.customUniforms.get(BLOCK);
            if (buf == null) continue;
            if (buf.size() < SLOTS * 4L) {
                GpuBuffer full = device.createBuffer(() -> "stasisdelvers field data", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, SLOTS * 4L);
                pass.customUniforms.put(BLOCK, full);
                buf.close();
                buf = full;
            }
            staging.position(0).limit(SLOTS * 4);
            encoder.writeToBuffer(buf.slice(), staging);
        }
    }

    /**
     * Spreading mode's slots (196 on/off, 197 P, 198-199 the window's first cell) and the rank window: re-centred when
     * the camera wanders SPREAD_RECENTRE cells off, refilled when tiles come or go. Off (196 = 0): the base rules, as
     * when the spread is complete or the dimension isn't the overworld. No map yet: on, with every cell MISSING (runs).
     */
    static void spreadFrame(Minecraft mc, float[] d, double camX, double camZ) {
        if (!org.erisia.stasis.Spread.active(mc.level) || !Stasis.stops(mc.level) || spreadTexture == null) {
            d[196] = 0;
            return;
        }
        var s = org.erisia.stasis.Spread.client;
        int ccx = Math.floorDiv((int) Math.floor(camX) - 16, org.erisia.stasis.SpreadMap.CELL);
        int ccz = Math.floorDiv((int) Math.floor(camZ) - 16, org.erisia.stasis.SpreadMap.CELL);
        int half = SPREAD_WINDOW / 2;
        boolean moved = spreadX0 == Integer.MIN_VALUE || Math.abs(ccx - (spreadX0 + half)) > SPREAD_RECENTRE
            || Math.abs(ccz - (spreadZ0 + half)) > SPREAD_RECENTRE;
        int gen = org.erisia.stasis.Spread.clientTiles.generation();
        if (moved || gen != spreadGeneration || s.map() != spreadMap) {
            if (moved) {
                spreadX0 = ccx - half;
                spreadZ0 = ccz - half;
            }
            spreadGeneration = gen;
            spreadMap = s.map();
            var img = spreadTexture.getPixels();
            if (img != null) {
                for (int k = 0; k < SPREAD_WINDOW; k++)
                    for (int i = 0; i < SPREAD_WINDOW; i++)
                        img.setPixelABGR(i, k, s.map() == null ? org.erisia.stasis.SpreadTiles.MISSING : s.map().rank(spreadX0 + i, spreadZ0 + k));
                spreadTexture.upload();
            }
        }
        d[196] = 1;
        d[197] = s.p();
        d[198] = spreadX0;
        d[199] = spreadZ0;
    }

    /** Per eye (static deep id): its facing (rad) and when it may move next (weather clock, s). */
    static final java.util.Map<Integer, double[]> EYES = new java.util.HashMap<>(), EYE_PITCHES = new java.util.HashMap<>();

    /** The eye's facing (or pitch): held for 0.5-1.5 s, then a quick twitch towards the wanted angle (over ~0.12 s). */
    static double saccade(java.util.Map<Integer, double[]> eyes, int id, double want, double clock) {
        double[] e = eyes.computeIfAbsent(id, k -> new double[]{want, clock, want, clock});
        // e: {from, twitch start, to, next decision}
        if (clock >= e[3]) {
            double cur = facing(e, clock);
            double diff = Math.atan2(Math.sin(want - cur), Math.cos(want - cur));
            if (Math.abs(diff) > 0.05) {
                e[0] = cur;
                e[1] = clock;
                e[2] = cur + diff;
            }
            e[3] = clock + 0.5 + Math.abs(Math.sin(clock * 12.9898 + id)) * 1.0;
        }
        if (eyes.size() > 64) eyes.clear();
        return Math.atan2(Math.sin(facing(e, clock)), Math.cos(facing(e, clock)));
    }

    static double facing(double[] e, double clock) {
        double u = Math.min(1, Math.max(0, (clock - e[1]) / 0.12));
        return e[0] + (e[2] - e[0]) * (u * u * (3 - 2 * u));
    }

    /** The shield's radius as drawn: eased towards the field's (the server steps it coarsely; Baughn: a size change
     *  should play over a second or two). Shrinking ~1.5 s, growing slower. */
    static final java.util.Map<Integer, double[]> SHOWN = new java.util.HashMap<>();

    static double shownRadius(Field f) {
        long now = System.nanoTime();
        double[] e = SHOWN.computeIfAbsent(f.id(), k -> new double[]{f.radius(), now});
        double dt = Math.min(0.25, (now - e[1]) / 1e9);
        e[1] = now;
        double tc = f.radius() < e[0] ? 0.45 : 2.0;
        e[0] += (f.radius() - e[0]) * Math.min(1, dt / tc);
        if (Math.abs(f.radius() - e[0]) < 0.01) e[0] = f.radius();
        if (SHOWN.size() > 64) SHOWN.keySet().removeIf(id -> ClientFields.fields().stream().noneMatch(x -> x.id() == id));
        return e[0];
    }

    /** A lanced rift's strength as drawn: eased towards the step it is at, after the step (AdventurAgent: each relax step
     *  popped; the server steps it once per step of the breach or relax, and zones follow at once). Over ~1.5 s. */
    static final java.util.Map<Integer, double[]> SHOWN_STRENGTH = new java.util.HashMap<>();

    static float shownStrength(int id, float want) {
        long now = System.nanoTime();
        double[] e = SHOWN_STRENGTH.computeIfAbsent(id, k -> new double[]{want, now});
        double dt = Math.min(0.25, (now - e[1]) / 1e9);
        e[1] = now;
        e[0] += (want - e[0]) * Math.min(1, dt / 0.5);
        if (Math.abs(want - e[0]) < 0.002) e[0] = want;
        if (SHOWN_STRENGTH.size() > 64) SHOWN_STRENGTH.clear();
        return (float) e[0];
    }

    /** Blocks from the camera to the field's shell (0 inside it): the order fields get the shader's slots in. */
    static double gap(Field f, double x, double y, double z) {
        double dx = x - f.x(), dy = f.column() ? 0 : y - f.y(), dz = z - f.z();
        double reach = f.radius() * Math.max(Math.max(f.stretch().e(), f.stretch().w()), Math.max(f.stretch().s(), f.stretch().n()));
        return Math.max(0, Math.sqrt(dx * dx + dy * dy + dz * dz) - reach);
    }

    static void putStretch(float[] d, int i, Field.Stretch st) {
        int b = FIELD_BASE + FIELD_STRIDE * i + STRETCH_OFF;
        d[b] = (float) st.e();
        d[b + 1] = (float) st.s();
        d[b + 2] = (float) st.w();
        d[b + 3] = (float) st.n();
    }

    /** The stretch as drawn: eased like the radius (a tower rebuilt with a new boom grows that side over ~2 s). */
    static final java.util.Map<Integer, double[]> SHOWN_STRETCH = new java.util.HashMap<>();

    static Field.Stretch shownStretch(Field f) {
        long now = System.nanoTime();
        var t = f.stretch();
        double[] e = SHOWN_STRETCH.computeIfAbsent(f.id(), k -> new double[]{t.e(), t.s(), t.w(), t.n(), now});
        double dt = Math.min(0.25, (now - e[4]) / 1e9);
        e[4] = now;
        double[] want = {t.e(), t.s(), t.w(), t.n()};
        for (int i = 0; i < 4; i++) {
            double tc = want[i] < e[i] ? 0.45 : 2.0;
            e[i] += (want[i] - e[i]) * Math.min(1, dt / tc);
            if (Math.abs(want[i] - e[i]) < 0.001) e[i] = want[i];
        }
        if (SHOWN_STRETCH.size() > 64) SHOWN_STRETCH.keySet().removeIf(id -> ClientFields.fields().stream().noneMatch(x -> x.id() == id));
        return new Field.Stretch(e[0], e[1], e[2], e[3]);
    }

    record Held(Field field, long nanos) {}

    static final java.util.Map<Integer, Held> LAST_COLLAPSING = new java.util.HashMap<>();

    /** The collapse as drawn: eased (the server sends it 5 times a second); 0 stays 0. */
    static final java.util.Map<Integer, double[]> SHOWN_C = new java.util.HashMap<>();

    static double shownCollapse(Field f) {
        if (f.collapse() <= 0) {
            SHOWN_C.remove(f.id());
            return 0;
        }
        long now = System.nanoTime();
        double[] e = SHOWN_C.computeIfAbsent(f.id(), k -> new double[]{f.collapse(), now});
        double dt = Math.min(0.25, (now - e[1]) / 1e9);
        e[1] = now;
        e[0] += (f.collapse() - e[0]) * Math.min(1, dt / 0.2);
        return e[0];
    }

    /** The strain on reality near a rift core, 0..1 (for the HUD's flicker, SuitGauge). */
    public static volatile float lastStrain;

    /** -Dstasisdelvers.debugDeeps=true: log every deep sent to the shader, every frame (for AdventurAgent's tests). */
    static final boolean DEBUG_DEEPS = Boolean.getBoolean("stasisdelvers.debugDeeps");
    static long debugFrame;
    static double smoothClock = Double.NaN;
    static long smoothNanos;

    /**
     * The weather's clock on the client (Deeps.time, s), smoothed: it runs on real time and slews gently towards the
     * game time. The client's game time steps whenever the server's time packet corrects it (and the client's tick
     * rate changes in fields), and the whole mist jumped with it (AdventurAgent). More than 5 s off: snap.
     */
    static double weatherClock(Minecraft mc) {
        double target = (mc.level.getGameTime() + mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)) / 20.0;
        long now = System.nanoTime();
        double dt = Math.min(0.25, (now - smoothNanos) / 1e9);
        smoothNanos = now;
        if (Double.isNaN(smoothClock) || Math.abs(target - smoothClock) > 5) smoothClock = target;
        else {
            smoothClock += dt;
            smoothClock += (target - smoothClock) * Math.min(1, dt * 0.5);
        }
        return smoothClock;
    }

    /** The surface (top of motion-blocking blocks, not leaves) at a column, or the fallback where it isn't loaded. */
    static double surface(Minecraft mc, double x, double z, double fallback) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        long key = (long) bx << 32 | (bz & 0xFFFFFFFFL);
        if (mc.level.hasChunkAt(new net.minecraft.core.BlockPos(bx, 0, bz))) {
            int h = mc.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            // an empty or not yet filled chunk reads as the bottom of the world: not a surface
            if (h > mc.level.getMinY()) {
                if (SURFACES.size() > 50_000) SURFACES.clear();
                SURFACES.put(key, h);
                return h;
            }
        }
        // a column we saw before keeps its height while its chunk is away (a deep's tint and mist blinked off when
        // its centre column read as unloaded for a moment: AdventurAgent)
        Integer seen = SURFACES.get(key);
        return seen != null ? seen : fallback;
    }

    static final java.util.Map<Long, Integer> SURFACES = new java.util.HashMap<>();

    /**
     * The ground grid of a deep (cached by key): G x G surface heights covering the square centre +- reach (unloaded
     * columns take the fallback). A drifting deep's grid lies on a fixed world lattice (MOVING_STEP), so as the deep
     * moves the samples stay put and the mist's ground doesn't jump (Baughn saw it snap a few times a second when the
     * grid moved with the deep); it's remade when the deep crosses a lattice line. A static one is remade while it
     * has unloaded columns.
     */
    static Grid grid(Minecraft mc, int key, double cx, double cz, double reach, float fallback, boolean moving) {
        long now = mc.level.getGameTime();
        double step = moving ? MOVING_STEP : 2 * reach / (G - 1);
        double ox = moving ? Math.floor((cx - reach) / step) * step : cx - reach;
        double oz = moving ? Math.floor((cz - reach) / step) * step : cz - reach;
        Grid g = grids.get(key);
        if (g != null && g.ox() == ox && g.oz() == oz && g.step() == step && (g.complete() || moving && now - g.made() < GRID_TICKS)) {
            // (a complete grid's clock is only for the eviction of unused grids; an incomplete one is redone after GRID_TICKS)
            if (g.complete()) grids.put(key, g = new Grid(g.ox(), g.oz(), g.step(), g.h(), g.min(), g.max(), true, now));
            return g;
        }
        float[] h = new float[G * G];
        float min = Float.MAX_VALUE, max = -Float.MAX_VALUE;
        boolean complete = true;
        for (int j = 0; j < G; j++)
            for (int i = 0; i < G; i++) {
                double y = surface(mc, ox + i * step, oz + j * step, Double.NaN);
                if (Double.isNaN(y)) {
                    complete = false;
                    y = fallback;
                }
                h[j * G + i] = (float) y;
                min = Math.min(min, (float) y);
                max = Math.max(max, (float) y);
            }
        g = new Grid(ox, oz, step, h, min, max, complete, now);
        grids.put(key, g);
        return g;
    }

    static void packGrid(float[] d, int base, Grid g, double fy) {
        float[] h = g.h();
        for (int i = 0; i < G * G; i++) d[base + i] = (float) (h[i] - fy);
    }
}
