package org.erisia.stasis;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SpeleothemThickness;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * Worldgen around static deeps (Baughn: organic, with block-level dislocations players can fall into, stalagmites and
 * other decoration). Runs once per new chunk (placed feature with no placement; biome modifier for the overworld) and
 * only touches its own chunk's columns:
 * <ul>
 * <li>the rift is hollow: a cavern of the deep's organic shape you can fall into;</li>
 * <li>a shattered shell around it (blackstone, crying obsidian, tuff);</li>
 * <li>crevasses: winding cracks from the surface down to the rift through the outer zone, and a sinkhole above the
 * centre when the rift is near the surface;</li>
 * <li>stalagmites and stalactites (pointed dripstone) in the outer zone's open spaces;</li>
 * <li>dislocations: small chunks of ground lifted a few blocks out of place.</li>
 * </ul>
 * Chunks generated before this exist keep their terrain (Baughn: tested in new chunks; the world is reset before the
 * playtest).
 */
public record DeepFeature() implements Feature {
    public static final MapCodec<DeepFeature> CODEC = MapCodec.unit(DeepFeature::new);

    @Override
    public MapCodec<DeepFeature> codec() {
        return CODEC;
    }

    @Override
    public boolean place(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin) {
        var sl = level.getLevel();
        if (!Stasis.stops(sl)) return false;
        int seed = FieldData.peekDeepSeed(sl);
        if (seed == 0) return false;
        int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
        boolean any = false;
        int minY = level.getMinY(), maxY = level.getMaxY();
        java.util.List<StaticDeeps.Deep> deeps = deepsAt(seed, x0, z0, minY, maxY);
        long t0 = System.nanoTime();
        Supported w = new Supported((p, st) -> level.setBlock(p, st, 2));
        for (StaticDeeps.Deep d : deeps) any |= carve(level, w, Heightmap.Types.WORLD_SURFACE_WG, d, x0, z0, minY, maxY);
        for (StaticDeeps.Deep d : deeps) any |= strata(level, w, Heightmap.Types.WORLD_SURFACE_WG, d, x0, z0, minY, maxY);
        if (StasisConfig.timeScars) for (StaticDeeps.Deep d : deeps) any |= TimeScars.place(level, d, x0, z0, minY, maxY);
        if (StasisConfig.ruins) for (StaticDeeps.Deep d : deeps) any |= Ruins.place(level, d, x0, z0);
        w.dropUnsupported(level, x0, z0);   // (last: scars and ruins may have taken a crystal's rock)
        if (any) {
            // vents, spires and sinkholes change the top: the chunk's heightmaps (rain, spawning, sky light, later
            // features) must follow, as for EA's oil outcrops (2caba052)
            Heightmap.primeHeightmaps(level.getChunk(x0 >> 4, z0 >> 4), java.util.EnumSet.of(Heightmap.Types.MOTION_BLOCKING,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Heightmap.Types.WORLD_SURFACE, Heightmap.Types.OCEAN_FLOOR,
                Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
            Stats.record(System.nanoTime() - t0);
        }
        return any;
    }

    /** Where a deep's blocks go: worldgen writes with flag 2; hard mode's rewrite of live chunks (HardRifts) with its own. */
    @FunctionalInterface
    public interface Writer {
        void set(BlockPos p, BlockState st);
    }

    /**
     * The static deeps whose worldgen place writes into the chunk with corner (x0, z0), for deep seed seed: the one
     * test, shared by place and RegenRifts' plan (Baughn: regenerate only the chunks with rifts in them).
     */
    static java.util.List<StaticDeeps.Deep> deepsAt(int seed, int x0, int z0, int minY, int maxY) {
        java.util.List<StaticDeeps.Deep> deeps = new java.util.ArrayList<>();
        for (int j = Math.floorDiv(minY, StaticDeeps.CY) - 1; j <= Math.floorDiv(maxY, StaticDeeps.CY) + 1; j++)
            for (int i = Math.floorDiv(x0 + 8, StaticDeeps.CX) - 1; i <= Math.floorDiv(x0 + 8, StaticDeeps.CX) + 1; i++)
                for (int k = Math.floorDiv(z0 + 8, StaticDeeps.CZ) - 1; k <= Math.floorDiv(z0 + 8, StaticDeeps.CZ) + 1; k++) {
                    StaticDeeps.Deep d = StaticDeeps.cell(i, j, k, seed);
                    if (d != null && reaches(d, x0, z0, true)) deeps.add(d);
                }
        return deeps;
    }

    /** Can deep d's worldgen reach into the chunk with corner (x0, z0)? withStrata: the strata's reach too. */
    public static boolean reaches(StaticDeeps.Deep d, int x0, int z0, boolean withStrata) {
        double reach = d.radius() * 1.5 + 24;
        if (withStrata) reach = Math.max(reach, Strata.bounds(d).radius() + 2);
        double dx = Math.max(0, Math.max(x0 - d.x(), d.x() - (x0 + 16))), dz = Math.max(0, Math.max(z0 - d.z(), d.z() - (z0 + 16)));
        return dx * dx + dz * dz <= reach * reach;
    }

    /**
     * Write one deep into one existing chunk (corner x0, z0) as {@link #place} would have at worldgen: carve (with the
     * destination's scatter in the shell), then the strata if withStrata. Outside worldgen (HardRifts: gate rifts torn
     * into strongholds at hard mode) the surface is the live WORLD_SURFACE heightmap (the same not-air rule as the
     * worldgen one, which a full chunk no longer keeps). Pure per (deep, position): only the chunk's own columns are
     * written, so chunks may be done in any order.
     */
    public static boolean apply(WorldGenLevel level, Writer out, Heightmap.Types surface, StaticDeeps.Deep d, int x0, int z0, boolean withStrata) {
        int minY = level.getMinY(), maxY = level.getMaxY();
        Supported w = new Supported(out);
        boolean any = carve(level, w, surface, d, x0, z0, minY, maxY);
        if (withStrata) any |= strata(level, w, surface, d, x0, z0, minY, maxY);
        w.dropUnsupported(level, x0, z0);
        return any;
    }

    /**
     * A writer that remembers the rift crystals it wrote, so that none is left without its rock (ErisiAgent, live: rift
     * crystal clusters floating in the air over a sky rift). Worldgen writes don't update shapes, so a crystal whose
     * support never came, or went later in the chunk's generation, would hang there until a neighbour changed.
     */
    static final class Supported implements Writer {
        private final Writer w;
        private final java.util.List<BlockPos> crystals = new java.util.ArrayList<>();

        Supported(Writer w) {
            this.w = w;
        }

        @Override
        public void set(BlockPos p, BlockState st) {
            if (st.getBlock() instanceof net.minecraft.world.level.block.AmethystClusterBlock) crystals.add(p.immutable());
            w.set(p, st);
        }

        /** Take away each crystal written here that has no sturdy rock on its attached face now. Its rock must be in
         *  this chunk too (the chunk's own columns only: another chunk may not be generated yet). */
        void dropUnsupported(WorldGenLevel level, int x0, int z0) {
            for (BlockPos p : crystals) {
                BlockState st = level.getBlockState(p);
                if (!(st.getBlock() instanceof net.minecraft.world.level.block.AmethystClusterBlock)) continue;
                BlockPos rock = p.relative(st.getValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING).getOpposite());
                boolean inChunk = (rock.getX() & ~15) == x0 && (rock.getZ() & ~15) == z0;
                if (!inChunk || !st.canSurvive(level, p)) w.set(p, Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static boolean carve(WorldGenLevel level, Writer w, Heightmap.Types surfaceType, StaticDeeps.Deep d, int x0, int z0, int minY, int maxY) {
        int yLo = Math.max(minY + 1, (int) (d.y() - d.radius() * 1.3 - 12)), yHi = Math.min(maxY - 1, (int) (d.y() + d.radius() * 1.3 + 12));
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        int id = d.id();
        boolean changed = false;
        for (int x = x0; x < x0 + 16; x++)
            for (int z = z0; z < z0 + 16; z++) {
                int surface = level.getHeight(surfaceType, x, z);
                // crevasse: a winding crack (a ridge of 2D noise) through the outer zone, open from the surface down
                float ridge = Math.abs(Noise.value32(x / 22f, 3.5f, z / 22f, id ^ 0xC4E) - 0.5f);
                boolean crack = ridge < 0.025f;
                // sinkhole: above the centre, if the rift comes within ~40 blocks of the surface
                double hdx = x + 0.5 - d.x(), hdz = z + 0.5 - d.z();
                boolean sink = Math.sqrt(hdx * hdx + hdz * hdz) < d.radius() * 0.22 * (0.8 + 0.4 * Noise.value32(x / 6f, 1.5f, z / 6f, id))
                    && surface - (d.y() + d.radius() * 0.35) < 40;
                int top = Math.min(yHi, surface + 1);
                int riftTop = Integer.MIN_VALUE;
                for (int y = yLo; y <= top; y++) {
                    float s = StaticDeeps.shape(d, x + 0.5f, y + 0.5f, z + 0.5f);
                    if (s > 1.15f) continue;
                    p.set(x, y, z);
                    BlockState st = level.getBlockState(p);
                    if (s < StaticDeeps.HOLLOW) {           // the hollow rift
                        if (!st.isAir()) {
                            w.set(p, air);
                            changed = true;
                        }
                        riftTop = y;
                        continue;
                    }
                    if (s < 0.42f && !st.isAir() && st.getFluidState().isEmpty()) {   // shattered shell
                        float h = Noise.hash32(x, y, z, id);
                        BlockState shell = h < 0.08f ? Blocks.CRYING_OBSIDIAN.defaultBlockState()
                            : h < 0.45f ? Blocks.BLACKSTONE.defaultBlockState() : h < 0.6f ? Blocks.TUFF.defaultBlockState() : null;
                        BlockState ore = ore(x, y, z, id ^ 0x0BE);
                        if (ore != null) shell = ore;
                        else {
                            BlockState sc = Gates.scatter(d, x, y, z);   // the destination's plain blocks
                            if (sc != null) shell = sc;
                        }
                        if (shell != null) {
                            w.set(p, shell);
                            changed = true;
                        }
                        continue;
                    }
                    if (s <= 1.0f && !st.isAir() && Noise.hash32(x, y, z, id ^ 0xD15) < 0.012f) {   // a lifted dislocation
                        BlockPos up = p.above(2 + (int) (Noise.hash32(x, y, z, id ^ 0xD16) * 4));
                        if (level.getBlockState(up).isAir() && up.getY() < maxY) {
                            w.set(up, st);
                            w.set(p, air);
                            changed = true;
                        }
                    }
                }
                // a rift in open air (Baughn chose floating islands): shattered shell drifts round it as floating shards
                if (StasisConfig.skyIslands)
                    for (int y = Math.max(yLo, surface + 8); y <= yHi; y++) {
                        float s = StaticDeeps.shape(d, x + 0.5f, y + 0.5f, z + 0.5f);
                        if (s < 0.36f || s > 0.75f) continue;
                        if (Noise.fbm32(x / 7f, y / 5f, z / 7f, id ^ 0xF10) < 0.66f) continue;
                        p.set(x, y, z);
                        if (!level.getBlockState(p).isAir()) continue;
                        float h = Noise.hash32(x, y, z, id ^ 0xF11);
                        w.set(p, (h < 0.1f ? Blocks.CRYING_OBSIDIAN : h < 0.55f ? Blocks.BLACKSTONE : h < 0.75f ? Blocks.TUFF
                            : StasisRegistry.RIFTSTONE.get()).defaultBlockState());
                        changed = true;
                    }
                // cracks and the sinkhole: from the surface down into the rift (only in the outer zone's columns)
                if ((crack || sink) && riftTop != Integer.MIN_VALUE) {
                    for (int y = riftTop; y <= surface; y++) {
                        p.set(x, y, z);
                        float s = StaticDeeps.shape(d, x + 0.5f, y + 0.5f, z + 0.5f);
                        if (s > 1.0f && !sink) break;
                        if (!level.getBlockState(p).isAir()) {
                            w.set(p, air);
                            changed = true;
                        }
                    }
                }
                // stalagmites and stalactites in the outer zone's open spaces
                for (int y = yLo + 1; y < top - 1; y++) {
                    if (Noise.hash32(x, y, z, id ^ 0x57A) >= 0.08f) continue;
                    float s = StaticDeeps.shape(d, x + 0.5f, y + 0.5f, z + 0.5f);
                    if (s < 0.45f || s > 1.0f) continue;
                    p.set(x, y, z);
                    if (!level.getBlockState(p).isAir()) continue;
                    boolean floor = level.getBlockState(p.below()).isSolidRender(), ceil = level.getBlockState(p.above()).isSolidRender();
                    if (!floor && !ceil) continue;
                    Direction dir = floor ? Direction.UP : Direction.DOWN;
                    int len = 1 + (int) (Noise.hash32(x, y, z, id ^ 0x57B) * 4);
                    changed |= speleothem(level, w, d, p.immutable(), dir, len);
                }
            }
        return changed;
    }

    /**
     * How messy a sky rift is, 0..1 (Baughn liked the first version's floating slabs, broken towers and long frozen
     * columns: "reintroduce the bug, intentionally"). Config skyMessyChance of sky rifts get some, interpolated:
     * 0 = tidy islands round the core, 1 = the old wide slabs and pillars.
     */
    public static float messiness(StaticDeeps.Deep d) {
        float h = Noise.hash32(d.id(), 0, 501, 0x3E55);
        double c = StasisConfig.skyMessyChance;
        if (h >= c || c <= 0) return 0;
        return (float) Math.min(1, 0.25 + 0.75 * (h / c));   // spread over the lucky ones: 0.25..1
    }

    /** A sky island block at (x, y, z), aboveGround blocks over the surface: tidy and messy, blended. */
    static boolean island(StaticDeeps.Deep d, int x, int y, int z, int aboveGround) {
        int id = d.id();
        float tidy = Noise.fbm32(x / 7f, y / 5f, z / 7f, id ^ 0x15A) - islandThreshold(d, x, z, aboveGround);
        float m = messiness(d);
        if (m <= 0) return tidy > 0;
        float messy = Noise.fbm32(x / 11f, y / 6f, z / 11f, id ^ 0x15A) - 0.5f;   // (the first version: flat 0.5, down to the ground)
        return tidy * (1 - m) + messy * m > 0;
    }

    /** Sky islands' noise threshold: islands cluster round the rift and thin out with distance and near the ground. */
    static float islandThreshold(StaticDeeps.Deep d, int x, int z, int aboveGround) {
        double dist = Math.hypot(x + 0.5 - d.x(), z + 0.5 - d.z()) / d.radius();
        return 0.56f + 0.2f * (float) Math.max(0, Math.min(1, (dist - 0.8) / 0.9)) + 0.25f * Math.max(0, 1 - (aboveGround - 6) / 14f);
    }

    /** Rock the strata may replace: overworld stone, dirt, gravel (never fluids, bedrock, the rift's own shell or air). */
    static boolean replaceable(BlockState st) {
        return st.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || st.is(net.minecraft.tags.BlockTags.DIRT) || st.is(Blocks.GRAVEL)
            || st.is(Blocks.SAND) || st.is(Blocks.CLAY) || st.is(Blocks.CALCITE) || st.is(Blocks.SMOOTH_BASALT)
            || st.is(Blocks.SANDSTONE) || st.is(Blocks.TERRACOTTA) || st.is(net.minecraft.tags.BlockTags.TERRACOTTA);
    }

    /** May a cavity be carved here: rock we replace or air, and no fluid next to it (it would flow during the new-chunk grace). */
    static boolean carvable(WorldGenLevel level, BlockPos.MutableBlockPos p, BlockState st) {
        if (!st.isAir() && !replaceable(st)) return false;
        for (Direction dir : Direction.values()) {
            BlockPos n = p.relative(dir);
            if (!level.getFluidState(n).isEmpty()) return false;
        }
        return true;
    }

    /** Is the wall block w a budding rift crystal: strata rock next to a cavity, at a hashed chance (pure: the same
     * answer from every chunk). */
    static boolean budding(StaticDeeps.Deep d, int x, int y, int z) {
        if (Noise.hash32(x, y, z, d.id() ^ 0xB0D) >= 0.05f) return false;
        int k = Strata.at(d, x, y, z);
        if (k != Strata.BODY && k != Strata.VEIN) return false;
        for (Direction dir : Direction.values())
            if (Strata.at(d, x + dir.getStepX(), y + dir.getStepY(), z + dir.getStepZ()) == Strata.CAVITY) return true;
        return false;
    }

    /** A splash spire whose foot is at most this far above the ground is rooted down into it; higher, it hangs. */
    public static final int SPIRE_ROOT = 20;

    /** A hanging spire's radius, as a share of a standing one's at height t: a point at the foot, full from 40 % up
     *  (λ-Nero: thin at the top and the bottom when airborne; the top already narrows). */
    static double hangingTaper(double t) {
        return 0.15 + 0.85 * Math.pow(Math.min(1, t / 0.4), 0.8);
    }

    /** How far over the water a rift's rubble may float and still hang down into it (blocks). */
    static final int DRIP_REACH = 20;

    /**
     * Over water, the rift's rock that floats low over the sea hangs down into it (Baughn 2026-11-08: the central rubble
     * island floated 8 blocks over the sea with a flat underside; "the spires continue down into the water, narrowing as
     * they go ... allowed to stop before hitting rock"): from the underside of the lowest rift rock within DRIP_REACH of
     * the surface, a column goes down as far as the rock above it is thick (times 1.1-2.2, by column), through air and
     * water, so the thick middle reaches deepest and the edges stop short: points that narrow downward.
     */
    static boolean drip(WorldGenLevel level, Writer w, StaticDeeps.Deep d, int x, int z, int surface, int yHi, BlockState rock) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(x, surface, z);
        int yb = Integer.MIN_VALUE;
        for (int y = surface + 1; y <= Math.min(yHi, surface + DRIP_REACH); y++) {
            p.setY(y);
            BlockState st = level.getBlockState(p);
            if (st.isAir()) continue;
            if (st.is(StasisRegistry.RIFTSTONE.get()) || st.is(StasisRegistry.RIFTSTONE_VEIN.get()) || st.is(StasisRegistry.BUDDING_RIFT_CRYSTAL.get())) yb = y;
            break;
        }
        if (yb == Integer.MIN_VALUE) return false;
        int t = 0;
        for (int y = yb; y <= yHi && t < 24; y++, t++) {
            p.setY(y);
            if (level.getBlockState(p).isAir()) break;
        }
        int len = (int) Math.round(t * (1.1 + 1.1 * Noise.hash32(x, z, d.id(), 0xD21)));
        boolean changed = false;
        for (int y = yb - 1; y >= yb - len && y > level.getMinY(); y--) {
            p.setY(y);
            BlockState st = level.getBlockState(p);
            boolean water = st.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && (st.canBeReplaced() || st.is(Blocks.WATER));
            if (!st.isAir() && !water) break;   // (it stops at the floor, or anything solid)
            w.set(p, rock);
            changed = true;
        }
        return changed;
    }

    private static boolean strata(WorldGenLevel level, Writer w, Heightmap.Types surfaceType, StaticDeeps.Deep d, int x0, int z0, int minY, int maxY) {
        Strata.Bounds b = Strata.bounds(d);
        int yLo = Math.max(minY + 1, b.minY()), yHi = Math.min(maxY - 1, b.maxY());
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState(), rock = StasisRegistry.RIFTSTONE.get().defaultBlockState();
        BlockState vein = StasisRegistry.RIFTSTONE_VEIN.get().defaultBlockState(), bud = StasisRegistry.BUDDING_RIFT_CRYSTAL.get().defaultBlockState();
        int id = d.id();
        boolean changed = false;
        java.util.List<BlockPos> cavities = new java.util.ArrayList<>();
        for (int x = x0; x < x0 + 16; x++)
            for (int z = z0; z < z0 + 16; z++) {
                if (Math.hypot(x + 0.5 - d.x(), z + 0.5 - d.z()) > b.radius()) continue;
                int surface = level.getHeight(surfaceType, x, z);
                // the solid ground under any water (the sea floor)
                int floor = Math.min(surface, level.getHeight(surfaceType == Heightmap.Types.WORLD_SURFACE_WG ? Heightmap.Types.OCEAN_FLOOR_WG
                    : Heightmap.Types.OCEAN_FLOOR, x, z));
                // a splash crown whose foot is above this column's ground (λ-Nero: a sky rift's spires stood on the
                // saucer's rim, 140 blocks over the land): just above it (or the water), the spire is rooted down into the
                // ground, through any water to the sea floor (λ-Nero 2026-11-08: an ocean rift's spires stopped at the
                // water); higher up, it hangs in the air thin at both ends
                int footY = (int) Math.ceil(Strata.spireFoot(d) - 0.5), gap = footY - surface;
                boolean rooted = false, hanging = false;
                if (footY > floor) {
                    double[] f = Strata.spire(d, x, footY, z);
                    boolean under = f != null && f[1] < 1;
                    rooted = under && gap <= SPIRE_ROOT;
                    hanging = gap > SPIRE_ROOT;
                }
                // over water the root narrows as it goes down and may end short of the floor (Baughn 2026-11-08: "the spires
                // continue down into the water, narrowing as they go ... allowed to stop before hitting rock"): a column
                // of the spire at q (its distance from the axis over the radius) goes (1 - q) of rootDepth under the surface
                double rootQ = 1;
                if (rooted) {
                    double[] f = Strata.spire(d, x, footY, z);
                    rootQ = f == null ? 1 : f[1];
                }
                double rootDepth = 6 + 0.3 * d.radius() + 6 * Noise.hash32(x >> 2, z >> 2, id, 0x0D0);
                double sinkDepth = 10 + 0.3 * d.radius();
                if (rooted)
                    for (int y = Math.max(minY + 1, floor - 3); y < footY && y <= yHi; y++) {   // (down to the sea floor, under the strata's bounds)
                        if (floor < surface && y < surface && surface - y > rootDepth * (1 - rootQ)) continue;
                        p.set(x, y, z);
                        BlockState st = level.getBlockState(p);
                        boolean water = st.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && (st.canBeReplaced() || st.is(net.minecraft.world.level.block.Blocks.WATER));
                        if ((st.isAir() || st.canBeReplaced() || replaceable(st)) && st.getFluidState().isEmpty() || water) {
                            w.set(p, rock);
                            changed = true;
                        }
                    }
                for (int y = yLo; y <= yHi; y++) {
                    int k = Strata.at(d, x, y, z);
                    if (k == Strata.OUT) continue;
                    if (k == Strata.SPIRE && hanging) {
                        double[] sp = Strata.spire(d, x, y, z);
                        if (sp == null || sp[1] >= hangingTaper(sp[0])) continue;
                    }
                    // under the sea a spire narrows as it goes down, to a point at sinkDepth under the surface, whatever its
                    // own foot (Baughn 2026-11-08: they continue down into the water, narrowing; AdventurAgent: they grew
                    // wider under the water and ended flat at their foot)
                    if (k == Strata.SPIRE && floor < surface && y < surface) {
                        double[] sp = Strata.spire(d, x, y, z);
                        if (sp == null || sp[1] >= 1 - (surface - y) / sinkDepth) continue;
                    }
                    p.set(x, y, z);
                    BlockState st = level.getBlockState(p);
                    switch (k) {
                        case Strata.BODY, Strata.VEIN, Strata.SPIRE -> {
                            // in open air above the ground (a sky rift's strata), the layer floats as broken islands
                            // (thinning out towards the ground: a dark overhang down to it shaded the land, AdventurAgent)
                            // (smaller and sparser further out: the staircase's slabs roofed the land with flat 100-block
                            // layers, AdventurAgent; the islands cluster round the core)
                            boolean island = StasisConfig.skyIslands && y > surface + (messiness(d) > 0.5f ? 2 : 6) && st.isAir()
                                && island(d, x, y, z, y - surface);
                            // (a rooted spire stands up through water too: an ocean rift's stopped at it, λ-Nero)
                            boolean wet = st.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && (st.canBeReplaced() || st.is(net.minecraft.world.level.block.Blocks.WATER));
                            boolean ok = island || replaceable(st) || k == Strata.SPIRE && ((st.isAir() || st.canBeReplaced()) && st.getFluidState().isEmpty() || rooted && wet);
                            if (!ok) continue;
                            BlockState put = budding(d, x, y, z) ? bud : k == Strata.VEIN ? vein : rock;
                            // islands' tops grow crystals (cavities above ground are open sky: budding() rarely fires)
                            if (island && put != bud && Noise.hash32(x, y, z, id ^ 0x15B) < 0.06f && level.getBlockState(p.above()).isAir()
                                && !island(d, x, y + 1, z, y + 1 - surface) && ((p.getY() + 1) < maxY)) {
                                w.set(p, bud);
                                float hb = Noise.hash32(x, y, z, id ^ 0x15C);
                                var cb = hb < 0.35f ? StasisRegistry.RIFT_CRYSTAL_SMALL : hb < 0.6f ? StasisRegistry.RIFT_CRYSTAL_MEDIUM
                                    : hb < 0.85f ? StasisRegistry.RIFT_CRYSTAL_LARGE : StasisRegistry.RIFT_CRYSTAL_CLUSTER;
                                w.set(p.above(), cb.get().defaultBlockState());
                                changed = true;
                                continue;
                            }
                            if (put == rock) {
                                BlockState ore = ore(x, y, z, id ^ 0x5A0);
                                if (ore != null) put = ore;
                                else {
                                    BlockState sc = Gates.scatter(d, x, y, z);
                                    if (sc != null) put = sc;
                                }
                            }
                            w.set(p, put);
                            changed = true;
                        }
                        case Strata.CAVITY, Strata.VENT -> {
                            if (y > surface + 1) {   // above ground it's open already (islands' crystals grow into it)
                                if (k == Strata.CAVITY && st.isAir()) cavities.add(p.immutable());
                                continue;
                            }
                            if (!st.isAir() && carvable(level, p, st)) {
                                w.set(p, air);
                                changed = true;
                            }
                            if (k == Strata.CAVITY && level.getBlockState(p).isAir()) cavities.add(p.immutable());
                        }
                        default -> {
                        }
                    }
                }
                if (floor < surface && StasisConfig.skyIslands) changed |= drip(level, w, d, x, z, surface, yHi, rock);
            }
        // crystal buds in the cavities, on faces of budding walls that are there. budding() only says where a budding
        // block belongs; the columns above wrote one only where rock may go: not into open sky off the islands (ErisiAgent:
        // clusters floating over a sky rift at y ~200, on air), not into the carved hollow or a fluid. And only walls in
        // this chunk: a neighbouring chunk's rock may not be generated yet (chunk-order independence)
        for (BlockPos c : cavities) {
            if (Noise.hash32(c.getX(), c.getY(), c.getZ(), id ^ 0xB0E) >= 0.6f) continue;
            for (Direction dir : Direction.values()) {
                BlockPos wall = c.relative(dir);
                if ((wall.getX() & ~15) != x0 || (wall.getZ() & ~15) != z0) continue;
                if (!budding(d, wall.getX(), wall.getY(), wall.getZ()) || !level.getBlockState(wall).is(bud.getBlock())) continue;
                float h = Noise.hash32(c.getX(), c.getY(), c.getZ(), id ^ 0xB0F);
                var block = h < 0.35f ? StasisRegistry.RIFT_CRYSTAL_SMALL : h < 0.6f ? StasisRegistry.RIFT_CRYSTAL_MEDIUM
                    : h < 0.85f ? StasisRegistry.RIFT_CRYSTAL_LARGE : StasisRegistry.RIFT_CRYSTAL_CLUSTER;
                w.set(c, block.get().defaultBlockState().setValue(net.minecraft.world.level.block.AmethystClusterBlock.FACING, dir.getOpposite()));
                changed = true;
                break;
            }
        }
        return changed;
    }

    /** The overworld ores (NeoForge's c:ores_in_ground/stone and /deepslate tags; pack ores included), with weights:
     * the rare ones rarer, each as its riftstone ore (RiftOres; λ-Nero: ore in riftstone, not stone ore set into it), or
     * as itself when it has none. The draw is over the sources, so a material with both a stone and a deepslate ore
     * keeps its double share. Built once the tags are loaded. */
    private static volatile java.util.List<BlockState> ORES;
    private static volatile float[] ORE_CUM;

    /** Vein cells: each holds at most one vein, centred in its middle half, reaching at most half a cell into its neighbours. */
    static final int VEIN_CELL = 7;

    /**
     * Ore at a block, in veins (Baughn: veins, and 6-8 times as much as the old scatter of single blocks): every
     * VEIN_CELL cube may hold a vein, a short capsule along a random direction with its material drawn by weight; rare
     * ores make smaller veins. A vein fills ~3/4 of its capsule. The cells hold veins with the chance that makes ore
     * riftOreShare of the rock on average. Deterministic per block, so any order of writing gives the same veins.
     */
    static BlockState ore(int x, int y, int z, int seed) {
        if (!StasisConfig.riftOres || StasisConfig.riftOreShare <= 0) return null;
        java.util.List<BlockState> ores = ORES;
        if (ores == null || ores.isEmpty()) {   // (empty: resolved before the tags were bound; try again)
            java.util.List<BlockState> l = new java.util.ArrayList<>();
            java.util.List<Float> w = new java.util.ArrayList<>();
            for (String tag : java.util.List.of("ores_in_ground/stone", "ores_in_ground/deepslate"))
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getTagOrEmpty(net.minecraft.tags.TagKey.create(
                    net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath("c", tag))).forEach(h -> {
                    String n = h.value().getDescriptionId();
                    BlockState v = RiftOres.variantOf(h.value());
                    l.add(v != null ? v : h.value().defaultBlockState());
                    // (Baughn: no diamonds to be seen at 0.15, as rare ores also make smaller veins; tungsten at 1, as it has
                    // one source where gold has two: AdventurAgent saw it at a quarter of gold at 0.5)
                    w.add(n.contains("diamond") || n.contains("emerald") ? 0.3f
                        : n.contains("gold") || n.contains("lapis") || n.contains("redstone") || n.contains("cinnabar") ? 0.5f : 1f);
                });
            float[] cum = new float[w.size()];
            float t = 0;
            for (int i = 0; i < cum.length; i++) cum[i] = t += w.get(i);
            ORE_CUM = cum;
            ORES = ores = l;
        }
        if (ores.isEmpty()) return null;
        float[] cum = ORE_CUM;
        int cx = Math.floorDiv(x, VEIN_CELL), cy = Math.floorDiv(y, VEIN_CELL), cz = Math.floorDiv(z, VEIN_CELL);
        // the nearer neighbour on each axis (a vein reaches at most half a cell out of its own)
        int nx = Math.floorMod(x, VEIN_CELL) * 2 < VEIN_CELL ? -1 : 1, ny = Math.floorMod(y, VEIN_CELL) * 2 < VEIN_CELL ? -1 : 1,
            nz = Math.floorMod(z, VEIN_CELL) * 2 < VEIN_CELL ? -1 : 1;
        for (int i = 0; i < 8; i++) {
            int gx = cx + ((i & 1) != 0 ? nx : 0), gy = cy + ((i & 2) != 0 ? ny : 0), gz = cz + ((i & 4) != 0 ? nz : 0);
            float u = Noise.hash32(gx, gy, gz, seed ^ 0x0F) * cum[cum.length - 1];
            int m = 0;
            while (m < cum.length - 1 && u >= cum[m]) m++;
            float weight = cum[m] - (m == 0 ? 0 : cum[m - 1]);
            // rare ores (weight < 1) make smaller veins: radius 1-1.6, length 1-4 blocks for the common ones (~10-35 blocks)
            float r = (1f + 0.6f * Noise.hash32(gx, gy, gz, seed ^ 0x51)) * (0.7f + 0.3f * weight);
            float len = (1f + 3f * Noise.hash32(gx, gy, gz, seed ^ 0x52)) * weight;
            if (Noise.hash32(gx, gy, gz, seed ^ 0x53) >= veinChance(r, len)) continue;
            float px = (gx + 0.25f + 0.5f * Noise.hash32(gx, gy, gz, seed ^ 0x54)) * VEIN_CELL,
                py = (gy + 0.25f + 0.5f * Noise.hash32(gx, gy, gz, seed ^ 0x55)) * VEIN_CELL,
                pz = (gz + 0.25f + 0.5f * Noise.hash32(gx, gy, gz, seed ^ 0x56)) * VEIN_CELL;
            float dx = Noise.hash32(gx, gy, gz, seed ^ 0x57) - 0.5f, dy = (Noise.hash32(gx, gy, gz, seed ^ 0x58) - 0.5f) * 0.6f,
                dz = Noise.hash32(gx, gy, gz, seed ^ 0x59) - 0.5f;
            float dl = (float) Math.sqrt(dx * dx + dy * dy + dz * dz) + 1e-6f;
            dx /= dl;
            dy /= dl;
            dz /= dl;
            // distance from the block's centre to the segment centre +- len/2 along (dx, dy, dz)
            float qx = x + 0.5f - px, qy = y + 0.5f - py, qz = z + 0.5f - pz;
            float along = Math.max(-len / 2, Math.min(len / 2, qx * dx + qy * dy + qz * dz));
            float ex = qx - along * dx, ey = qy - along * dy, ez = qz - along * dz;
            if (ex * ex + ey * ey + ez * ez > r * r) continue;
            if (Noise.hash32(x, y, z, seed ^ 0x5B) >= VEIN_FILL) continue;
            return ores.get(m);
        }
        return null;
    }

    static final float VEIN_FILL = 0.75f;

    /** Small veins (chance capped at 1) and a capsule's few blocks centred outside it fall short of its volume: measured
     *  0.0336 for 0.042 (riftstone_ore_scatter), so this much more. */
    static final double VEIN_MAKEUP = 1.25;

    /** The chance a cell holds a vein of this size, for riftOreShare of the rock on average (capped at 1). */
    static float veinChance(float r, float len) {
        double vol = Math.PI * r * r * len + 4.0 / 3 * Math.PI * r * r * r;
        return (float) Math.min(1.0, VEIN_MAKEUP * StasisConfig.riftOreShare * VEIN_CELL * VEIN_CELL * VEIN_CELL / (vol * VEIN_FILL));
    }

    public static BlockState oreForTest(int x, int y, int z, int seed) {
        return ore(x, y, z, seed);
    }

    /** Worldgen time of chunks the rift features touched (/stasis strata stats). */
    public static final class Stats {
        public static final java.util.concurrent.atomic.AtomicLong CHUNKS = new java.util.concurrent.atomic.AtomicLong(), NANOS = new java.util.concurrent.atomic.AtomicLong(),
            MAX = new java.util.concurrent.atomic.AtomicLong();

        static void record(long ns) {
            CHUNKS.incrementAndGet();
            NANOS.addAndGet(ns);
            MAX.accumulateAndGet(ns, Math::max);
        }
    }

    /**
     * A pointed dripstone column of up to len blocks growing in dir (base, middle, frustum, tip), stopping at a block or
     * at the hollow's edge (StaticDeeps.HOLLOW, as in carve). Without that edge a column begun just outside the hollow
     * grew into it: about 1 gate room in 4 had pointed dripstone inside the rift's open core, and worldgen rifts the same
     * (spread_hard_mode_gate_rooms caught 1-4 such blocks and failed on 5 %). Still open (rare, older than this): where two
     * static deeps overlap, only d's hollow is checked, so a column from one can still reach into the other's hollow.
     */
    private static boolean speleothem(WorldGenLevel level, Writer w, StaticDeeps.Deep d, BlockPos start, Direction dir, int len) {
        int n = 0;
        while (n < len) {
            BlockPos q = start.relative(dir, n);
            if (!level.getBlockState(q).isAir() || StaticDeeps.shape(d, q.getX() + 0.5f, q.getY() + 0.5f, q.getZ() + 0.5f) < StaticDeeps.HOLLOW) break;
            n++;
        }
        if (n == 0) return false;
        for (int i = 0; i < n; i++) {
            SpeleothemThickness t = i == n - 1 ? SpeleothemThickness.TIP : i == n - 2 ? SpeleothemThickness.FRUSTUM
                : i == 0 && n > 3 ? SpeleothemThickness.BASE : SpeleothemThickness.MIDDLE;
            w.set(start.relative(dir, i), Blocks.POINTED_DRIPSTONE.defaultBlockState()
                .setValue(PointedDripstoneBlock.TIP_DIRECTION, dir).setValue(PointedDripstoneBlock.THICKNESS, t));
        }
        return true;
    }
}
