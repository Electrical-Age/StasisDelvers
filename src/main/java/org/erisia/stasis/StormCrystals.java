package org.erisia.stasis;

import com.mojang.serialization.Codec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Storm crystals (Baughn, rift stage 3 D): while a storm runs, rift crystal clusters form on open ground under its
 * rifts, at most one per 32 x 32 cell, never in running land, and gather just outside a field's edge where the storm
 * presses on it (edges); all evaporate when it ends. A high-risk harvest: out there a storm rift freezes
 * anyone who isn't inside a field. Every 5 s, around each player (128 blocks), cells whose spot lies in storm rift get
 * their cluster; all of them are recorded (saved) and removed once the storm is over, also in chunks loaded later.
 */
public final class StormCrystals {
    private StormCrystals() {
    }

    static final int CELL = 32, REACH = 128;
    static final float CHANCE = 0.5f;
    /** How far a formation's crystals lie from its spot, each way. */
    static final int SPREAD = 2;

    public static final class Data extends SavedData {
        static final Codec<Data> CODEC = Codec.LONG.listOf().xmap(Data::new, d -> new ArrayList<>(d.placed));
        static final SavedDataType<Data> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "storm_crystals"), Data::new, CODEC);

        final Set<Long> placed = new HashSet<>();

        public Data() {
        }

        private Data(List<Long> l) {
            placed.addAll(l);
        }

        static Data get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(TYPE);
        }
    }

    /** The cell's crystal spot (x, z), or null if the cell has none. */
    static int[] spot(int seed, int cx, int cz) {
        if (Noise.hash32(cx, cz, 91, seed) >= CHANCE) return null;
        return new int[]{cx * CELL + 2 + (int) (Noise.hash32(cx, cz, 92, seed) * (CELL - 4)), cz * CELL + 2 + (int) (Noise.hash32(cx, cz, 93, seed) * (CELL - 4))};
    }

    static void tick(ServerTickEvent.Post e) {
        if (e.getServer().getTickCount() % 100 != 0) return;
        for (ServerLevel level : e.getServer().getAllLevels()) {
            if (!Stasis.stops(level)) continue;
            int seed = Deeps.seed(level);
            if (seed == 0) continue;
            double i = Storms.intensity(level);
            Data d = Data.get(level);
            if (i <= 0) {
                if (!d.placed.isEmpty()) evaporate(level, d);
                continue;
            }
            edges(level, d, seed);
            for (var p : level.players()) {
                int pcx = Math.floorDiv(p.getBlockX(), CELL), pcz = Math.floorDiv(p.getBlockZ(), CELL);
                for (int cx = pcx - REACH / CELL; cx <= pcx + REACH / CELL; cx++)
                    for (int cz = pcz - REACH / CELL; cz <= pcz + REACH / CELL; cz++) formation(level, d, seed, cx, cz);
            }
        }
    }

    /** The cell's crystals, if its spot lies in storm rift and open ground, and they aren't there yet. */
    static void formation(ServerLevel level, Data d, int seed, int cx, int cz) {
        int[] s = spot(seed, cx, cz);
        // (only with every chunk its blocks and their neighbours can lie in loaded: Crystals.sidesLoaded, at the corners of
        // the formation's square; else later, whole)
        if (s == null) return;
        for (int ox : new int[]{-SPREAD, SPREAD})
            for (int oz : new int[]{-SPREAD, SPREAD}) if (!Crystals.sidesLoaded(level, new BlockPos(s[0] + ox, 0, s[1] + oz))) return;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, s[0], s[1]);
        BlockPos at = new BlockPos(s[0], y, s[1]);
        if (d.placed.contains(at.asLong()) || !level.getBlockState(at).isAir()
            || !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) return;
        if (Storms.at(level, at.getX(), at.getY(), at.getZ()) != 2) return;
        if (Stasis.isRunning(level, at)) return;   // (none inside a field: they pile up at its edge, edges())
        // a little formation, not a lone cluster (one was hard to see from more than ~4 blocks:
        // AdventurAgent): 3-6 clusters and big buds within 2 blocks
        Block cluster = StasisRegistry.RIFT_CRYSTAL_CLUSTER.get();
        int n = 3 + (int) (Noise.hash32(cx, cz, 94, seed) * 4), side = 2 * SPREAD + 1;
        for (int k = 0; k < n; k++) {
            int ox = k == 0 ? 0 : (int) (Noise.hash32(cx, cz, 95 + k, seed) * side) - SPREAD, oz = k == 0 ? 0 : (int) (Noise.hash32(cx, cz, 105 + k, seed) * side) - SPREAD;
            int px = s[0] + ox, pz = s[1] + oz;
            BlockPos q = new BlockPos(px, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz), pz);
            if (d.placed.contains(q.asLong()) || !level.getBlockState(q).isAir()
                || !level.getBlockState(q.below()).isFaceSturdy(level, q.below(), Direction.UP)) continue;
            Block b = k % 3 == 2 ? StasisRegistry.RIFT_CRYSTAL_LARGE.get() : cluster;
            level.setBlock(q, b.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP), Block.UPDATE_CLIENTS);
            d.placed.add(q.asLong());
        }
        d.setDirty();
    }

    /** Edge points tried per field: one every ARC blocks round it, at most MAX_EDGE. */
    static final double ARC = 3;
    static final int MAX_EDGE = 128;

    /**
     * A storm presses on a field's shell (λ-Nero 2026-11-09: "rift crystals can appear on the edge of the shell, like snow
     * building up at a closed door"): round each running field near a player, on the ground just outside its edge,
     * clusters form where the storm's rift is, patchy (half the spots), and go with the others when the storm ends.
     */
    static void edges(ServerLevel level, Data d, int seed) {
        edges(level, d, seed, -1);
    }

    /** ... round one field only (id), or all (-1). */
    static void edges(ServerLevel level, Data d, int seed, int only) {
        Block cluster = StasisRegistry.RIFT_CRYSTAL_CLUSTER.get();
        for (Field f : FieldData.get(level).fields()) {
            if (f.collapse() > 0 || only >= 0 && f.id() != only) continue;
            boolean near = false;
            for (var p : level.players())
                if (Math.abs(p.getX() - f.x()) < REACH + f.reach() && Math.abs(p.getZ() - f.z()) < REACH + f.reach()) near = true;
            if (!near) continue;
            int n = (int) Math.min(MAX_EDGE, Math.max(8, Math.ceil(2 * Math.PI * f.reach() / ARC)));
            for (int i = 0; i < n; i++) {
                double a = 2 * Math.PI * i / n, cx = Math.cos(a), cz = Math.sin(a);
                if (!inside(level, f, f.x(), f.z())) break;   // (a field off the ground: no edge on it)
                double lo = 0, hi = f.reach() + 2;
                if (inside(level, f, f.x() + cx * hi, f.z() + cz * hi)) continue;
                for (int k = 0; k < 8; k++) {
                    double mid = (lo + hi) / 2;
                    if (inside(level, f, f.x() + cx * mid, f.z() + cz * mid)) lo = mid;
                    else hi = mid;
                }
                int x = (int) Math.floor(f.x() + cx * (hi + 0.5)), z = (int) Math.floor(f.z() + cz * (hi + 0.5));
                if (Noise.hash32(x, z, 97, seed) >= 0.5 || !Crystals.sidesLoaded(level, new BlockPos(x, 0, z))) continue;
                BlockPos q = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
                if (d.placed.contains(q.asLong()) || Stasis.isRunning(level, q) || !level.getBlockState(q).isAir()
                    || !level.getBlockState(q.below()).isFaceSturdy(level, q.below(), Direction.UP)) continue;
                if (Storms.at(level, q.getX(), q.getY(), q.getZ()) != 2) continue;
                Block b = Noise.hash32(x, z, 98, seed) < 0.3 ? StasisRegistry.RIFT_CRYSTAL_LARGE.get() : cluster;
                level.setBlock(q, b.defaultBlockState().setValue(AmethystClusterBlock.FACING, Direction.UP), Block.UPDATE_CLIENTS);
                d.placed.add(q.asLong());
                d.setDirty();
            }
        }
    }

    /** Is the ground at (x, z) inside the field (its top block, as the crystals would stand on it)? */
    static boolean inside(ServerLevel level, Field f, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (!Crystals.loaded(level, new BlockPos(bx, 0, bz))) return false;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        return f.containsBlock(bx, y, bz);
    }

    /** The storm is over: every recorded crystal still there goes, once its chunk and those beside it are loaded; until then it
     *  stays recorded (saved), and is tried again every 5 s. */
    static void evaporate(ServerLevel level, Data d) {
        var it = d.placed.iterator();
        while (it.hasNext()) {
            BlockPos at = BlockPos.of(it.next());
            if (!Crystals.sidesLoaded(level, at)) continue;
            if (level.getBlockState(at).is(StasisRegistry.RIFT_CRYSTAL_CLUSTER.get()) || level.getBlockState(at).is(StasisRegistry.RIFT_CRYSTAL_LARGE.get()))
                level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            it.remove();
            d.setDirty();
        }
    }

    /** Public for tests: evaporate now if no storm runs. */
    public static void testSweep(ServerLevel level) {
        if (Storms.intensity(level) <= 0) evaporate(level, Data.get(level));
    }

    /** Tests: one edge pass round one field with this deep seed (others' test areas stay untouched); the crystals placed so far. */
    public static java.util.Set<Long> testEdges(ServerLevel level, int seed, int field) {
        Data d = Data.get(level);
        edges(level, d, seed, field);
        return d.placed;
    }

    /** Tests: record the crystal at pos as a storm's; is one recorded there? */
    public static void testRecord(ServerLevel level, BlockPos pos) {
        Data.get(level).placed.add(pos.asLong());
    }

    public static boolean testRecorded(ServerLevel level, BlockPos pos) {
        return Data.get(level).placed.contains(pos.asLong());
    }

    /** Tests: a cell's spot with this deep seed (or null), and its formation now. */
    public static int[] testSpot(int seed, int cx, int cz) {
        return spot(seed, cx, cz);
    }

    public static void testFormation(ServerLevel level, int seed, int cx, int cz) {
        formation(level, Data.get(level), seed, cx, cz);
    }

    public static int testCount(ServerLevel level) {
        return Data.get(level).placed.size();
    }
}
