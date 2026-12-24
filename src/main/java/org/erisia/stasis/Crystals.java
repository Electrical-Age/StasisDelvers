package org.erisia.stasis;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Rift crystal growth (rift stage 2, notes/rifts/STAGE2-PLAN.md C). Nothing ticks in stopped land, so buds grow
 * analytically: a bud grows only while its strata pocket is in mist, violet or rift (Pockets.exposure, closed form)
 * and no field covers it. Every bud (a face of a budding block) has an accumulator: exposure seconds E and the time
 * it was last brought up to date. Loaded strata chunks are swept on load and every 30 s; the closed form bridges the
 * time a chunk was unloaded (no tower can run there then). A chunk's first sweep stamps its generated buds with their
 * stage's worth of exposure, so worldgen's mix stays. A bud that went missing (mined, blown up) starts over from 0.
 * Stages: small after 1 stageTime of exposure, then medium, large, cluster (config crystalStageSeconds).
 */
public final class Crystals {
    private Crystals() {
    }

    /** Share of a budding block's open faces that can grow a bud (worldgen buds 60% of cavity cells). */
    public static volatile float FACE_SHARE = 0.6f;   // (GameTests set it to 1, so the test's faces all count)

    static List<Block> stages() {
        return List.of(StasisRegistry.RIFT_CRYSTAL_SMALL.get(), StasisRegistry.RIFT_CRYSTAL_MEDIUM.get(),
            StasisRegistry.RIFT_CRYSTAL_LARGE.get(), StasisRegistry.RIFT_CRYSTAL_CLUSTER.get());
    }

    /** The stage (0-3) of a bud block facing dir, or -1 if the block isn't one. */
    static int stageOf(BlockState st, Direction dir) {
        List<Block> s = stages();
        for (int i = 0; i < 4; i++)
            if (st.is(s.get(i))) return st.getValue(AmethystClusterBlock.FACING) == dir ? i : -2;
        return -1;
    }

    /** The stage an exposure gives: -1 (nothing yet), 0 small ... 3 cluster. */
    public static int stageFor(double e) {
        return (int) Math.min(3, Math.floor(e / StasisConfig.crystalStageSeconds) - 1);
    }

    // ---- per-level data

    static final class Bud {
        byte dir;
        double t, e;
        byte stage;

        Bud(int dir, double t, double e, int stage) {
            this.dir = (byte) dir;
            this.t = t;
            this.e = e;
            this.stage = (byte) stage;
        }
    }

    public static final class Data extends SavedData {
        record Entry(long pos, byte dir, double t, double e, byte stage) {
            static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("pos").forGetter(Entry::pos),
                Codec.BYTE.fieldOf("dir").forGetter(Entry::dir),
                Codec.DOUBLE.fieldOf("t").forGetter(Entry::t),
                Codec.DOUBLE.fieldOf("e").forGetter(Entry::e),
                Codec.BYTE.fieldOf("stage").forGetter(Entry::stage)
            ).apply(i, Entry::new));
        }

        static final Codec<Data> CODEC = RecordCodecBuilder.create(i -> i.group(
            Entry.CODEC.listOf().fieldOf("buds").forGetter(Data::entries),
            Codec.LONG.listOf().fieldOf("swept").forGetter(d -> new ArrayList<>(d.swept)),
            Codec.LONG.listOf().optionalFieldOf("sides", List.of()).forGetter(d -> new ArrayList<>(d.sides))
        ).apply(i, Data::new));

        static final SavedDataType<Data> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "rift_crystals"), Data::new, CODEC);

        /** chunk -> bud position -> bud */
        final Map<Long, Map<Long, Bud>> buds = new HashMap<>();
        /** chunks whose generated buds have been stamped, on the faces inside the chunk */
        final Set<Long> swept = new HashSet<>();
        /** ... on the faces that lie in the four chunks beside it too (absent in older saves: looked at once more) */
        final Set<Long> sides = new HashSet<>();

        public Data() {
        }

        private Data(List<Entry> entries, List<Long> swept, List<Long> sides) {
            for (Entry e : entries)
                buds.computeIfAbsent(ChunkPos.pack(BlockPos.of(e.pos())), k -> new HashMap<>()).put(e.pos(), new Bud(e.dir(), e.t(), e.e(), e.stage()));
            this.swept.addAll(swept);
            this.sides.addAll(sides);
        }

        List<Entry> entries() {
            List<Entry> l = new ArrayList<>();
            buds.values().forEach(m -> m.forEach((k, b) -> l.add(new Entry(k, b.dir, b.t, b.e, b.stage))));
            return l;
        }

        public static Data get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(TYPE);
        }
    }

    // ---- sweeping

    private static final Map<ServerLevel, Set<Long>> LOADED = new WeakHashMap<>();
    private static final Map<ServerLevel, List<Long>> PENDING = new WeakHashMap<>();

    /** Can any strata reach into chunk (cx, cz)? */
    static boolean strataChunk(int seed, int cx, int cz) {
        float x = cx * 16 + 8, z = cz * 16 + 8;
        for (StaticDeeps.Deep d : StaticDeeps.near(x, 100, z, 300, seed)) {
            if (StaticDeeps.isGate(d)) continue;
            double r = Strata.bounds(d).radius() + 12;
            if ((x - d.x()) * (x - d.x()) + (z - d.z()) * (z - d.z()) <= r * r) return true;
        }
        return false;
    }

    static void chunkLoad(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !Stasis.stops(level)) return;
        synchronized (PENDING) {
            PENDING.computeIfAbsent(level, l -> new ArrayList<>()).add(e.getChunk().getPos().pack());
        }
    }

    static void chunkUnload(ChunkEvent.Unload e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        synchronized (PENDING) {
            Set<Long> s = LOADED.get(level);
            if (s != null) s.remove(e.getChunk().getPos().pack());
        }
    }

    static void tick(ServerTickEvent.Post e) {
        boolean all = e.getServer().getTickCount() % 600 == 0;
        for (ServerLevel level : e.getServer().getAllLevels()) {
            if (!Stasis.stops(level)) continue;
            int seed = Deeps.seed(level);
            if (seed == 0) continue;
            List<Long> loads;
            Set<Long> loaded;
            synchronized (PENDING) {
                loads = PENDING.remove(level);
                loaded = LOADED.computeIfAbsent(level, l -> new HashSet<>());
                if (loads != null)
                    for (long k : loads)
                        if (strataChunk(seed, ChunkPos.unpack(k).x(), ChunkPos.unpack(k).z())) loaded.add(k);
            }
            List<Long> todo = all ? new ArrayList<>(loaded) : loads;
            if (todo == null) continue;
            for (long k : todo)
                if (loaded.contains(k)) sweep(level, ChunkPos.unpack(k));
        }
    }

    /** Bring chunk cp's buds up to date (public for tests and /stasis). */
    public static void sweep(ServerLevel level, ChunkPos cp) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x(), cp.z());
        if (chunk == null) return;
        Data data = Data.get(level);
        long key = cp.pack();
        double t = Deeps.realTime(level);
        if (data.swept.add(key)) {
            stamp(level, chunk, data, t, false);
            data.setDirty();
        }
        // (the faces lying next door, once, when all four chunks beside are loaded: at the rim of the loaded land they wait)
        if (!data.sides.contains(key) && loadedRound(level, cp)) {
            data.sides.add(key);
            stamp(level, chunk, data, t, true);
            data.setDirty();
        }
        Map<Long, Bud> buds = data.buds.computeIfAbsent(key, k -> new HashMap<>());
        if (buds.isEmpty()) {
            data.buds.remove(key);
            return;
        }
        Block budding = StasisRegistry.BUDDING_RIFT_CRYSTAL.get();
        List<Block> stages = stages();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        var it = buds.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            BlockPos pos = BlockPos.of(en.getKey());
            Bud b = en.getValue();
            Direction dir = Direction.from3DDataValue(b.dir);
            m.setWithOffset(pos, dir.getOpposite());
            if (!loaded(level, m)) continue;   // (its budding block's chunk isn't loaded: later)
            if (!level.getBlockState(m).is(budding)) {
                it.remove();   // the budding block is gone
                data.setDirty();
                continue;
            }
            BlockState here = level.getBlockState(pos);
            int now = stageOf(here, dir);
            if (b.stage >= 0 && now != b.stage) {   // mined or blown away: start over
                b.e = 0;
                b.stage = -1;
            }
            boolean open = here.isAir() || now >= 0;
            if (open && !Stasis.isRunning(level, pos)) {
                int id = Pockets.strataIdAnyHeight(level, pos.getX(), pos.getY(), pos.getZ());
                if (id >= 0) {
                    int px = Math.floorDiv(pos.getX(), Pockets.POCKET), py = Math.floorDiv(pos.getY(), Pockets.POCKET), pz = Math.floorDiv(pos.getZ(), Pockets.POCKET);
                    b.e += Pockets.exposure(id, px, py, pz, b.t, t);
                }
            }
            b.t = t;
            int want = stageFor(b.e);
            BlockState grown = want >= 0 ? stages.get(want).defaultBlockState().setValue(AmethystClusterBlock.FACING, dir) : null;
            // (never on air: its budding block was checked above, and the bud must stand on it; ErisiAgent saw floaters)
            // (beside a chunk that isn't loaded it waits, its exposure kept, for a sweep that finds it loaded: the write's
            // shape updates read that neighbour, which would load its chunk, generating it if need be; UPDATE_KNOWN_SHAPE
            // instead would leave every neighbour, an observer say, unaware of the bud for good)
            if (open && want > b.stage && grown.canSurvive(level, pos) && sidesLoaded(level, pos)) {
                level.setBlock(pos, grown, Block.UPDATE_CLIENTS);
                b.stage = (byte) want;
            }
            data.setDirty();
        }
    }

    /** Is pos's chunk loaded in full now? Asks without loading or waiting: hasChunkAt is true as soon as a chunk is wanted,
     *  and reading a block of one still being generated holds the server until it is done. */
    static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    /** Are the chunks of pos and the blocks round it loaded in full now? A block set there without UPDATE_KNOWN_SHAPE reads
     *  all of them. */
    static boolean sidesLoaded(ServerLevel level, BlockPos pos) {
        for (Direction d : Direction.Plane.HORIZONTAL) if (!loaded(level, pos.relative(d))) return false;
        return true;
    }

    /** Are the four chunks beside cp loaded in full now? */
    private static boolean loadedRound(ServerLevel level, ChunkPos cp) {
        for (Direction d : Direction.Plane.HORIZONTAL)
            if (level.getChunkSource().getChunkNow(cp.x() + d.getStepX(), cp.z() + d.getStepZ()) == null) return false;
        return true;
    }

    /** For /stasis crystal: the budding block at p, each registered bud on it and what its growth sees now. */
    static String explain(ServerLevel level, BlockPos p) {
        if (!level.getBlockState(p).is(StasisRegistry.BUDDING_RIFT_CRYSTAL.get())) return p.toShortString() + ": not a budding rift crystal";
        Data data = Data.get(level);
        double t = Deeps.realTime(level);
        StringBuilder sb = new StringBuilder(p.toShortString() + ": chunk swept " + data.swept.contains(ChunkPos.containing(p).pack()) + "; ");
        for (Direction dir : Direction.values()) {
            BlockPos q = p.relative(dir);
            var m = data.buds.get(ChunkPos.containing(q).pack());
            Bud b = m == null ? null : m.get(q.asLong());
            if (b == null || b.dir != dir.get3DDataValue()) {
                sb.append(dir.getName()).append(": no bud; ");
                continue;
            }
            BlockState here = level.getBlockState(q);
            int id = Pockets.strataIdAnyHeight(level, q.getX(), q.getY(), q.getZ());
            double hour = id < 0 ? 0 : Pockets.exposure(id, Math.floorDiv(q.getX(), Pockets.POCKET), Math.floorDiv(q.getY(), Pockets.POCKET),
                Math.floorDiv(q.getZ(), Pockets.POCKET), t - 3600, t);
            sb.append(String.format("%s: stage %d, exposure %.0f s (next stage at %d), last %.0f s ago, open %s, stopped %s, strata %d, exposure in the last hour %.0f s; ",
                dir.getName(), b.stage, b.e, (b.stage + 2) * StasisConfig.crystalStageSeconds, t - b.t, here.isAir() || stageOf(here, dir) >= 0,
                !Stasis.isRunning(level, q), id, hour));
        }
        return sb.toString();
    }

    /** Tests: forget that chunk cp was stamped, and its buds. */
    public static void testForget(ServerLevel level, ChunkPos cp) {
        Data d = Data.get(level);
        d.swept.remove(cp.pack());
        d.sides.remove(cp.pack());
        d.buds.remove(cp.pack());
    }

    /** Tests: the bud at pos (exposure seconds, or NaN), and moving its last update back by dt seconds. */
    public static double testExposure(ServerLevel level, BlockPos pos, double dt) {
        var m = Data.get(level).buds.get(ChunkPos.containing(pos).pack());
        Bud b = m == null ? null : m.get(pos.asLong());
        if (b == null) return Double.NaN;
        b.t -= dt;
        return b.e;
    }

    /** Tests: register a bud with no exposure at pos, growing toward dir. */
    public static void testRegister(ServerLevel level, BlockPos pos, Direction dir) {
        Data.get(level).buds.computeIfAbsent(ChunkPos.containing(pos).pack(), k -> new HashMap<>())
            .put(pos.asLong(), new Bud(dir.get3DDataValue(), Deeps.realTime(level), 0, -1));
    }

    /** A chunk's first sweep: every budding block's open faces (a hashed 60%) and generated buds get an entry: the faces in
     *  the chunk itself, or (sides) those in the chunks beside it, which must be loaded. */
    private static void stamp(ServerLevel level, LevelChunk chunk, Data data, double t, boolean sides) {
        Block budding = StasisRegistry.BUDDING_RIFT_CRYSTAL.get();
        LevelChunkSection[] sections = chunk.getSections();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int si = 0; si < sections.length; si++) {
            LevelChunkSection s = sections[si];
            if (s.hasOnlyAir() || !s.maybeHas(st -> st.is(budding))) continue;
            int y0 = level.getSectionYFromSectionIndex(si) << 4;
            for (int ly = 0; ly < 16; ly++)
                for (int lz = 0; lz < 16; lz++)
                    for (int lx = 0; lx < 16; lx++) {
                        if (sides && lx > 0 && lx < 15 && lz > 0 && lz < 15 || !s.getBlockState(lx, ly, lz).is(budding)) continue;
                        BlockPos bp = new BlockPos(x0 + lx, y0 + ly, z0 + lz);
                        for (Direction dir : Direction.values()) {
                            m.setWithOffset(bp, dir);
                            if ((m.getX() >> 4 != chunk.getPos().x() || m.getZ() >> 4 != chunk.getPos().z()) != sides) continue;
                            BlockState n = level.getBlockState(m);
                            int st = stageOf(n, dir);
                            long k = m.asLong();
                            // (keyed by the bud's own chunk: it may lie next door)
                            Map<Long, Bud> buds = data.buds.computeIfAbsent(ChunkPos.containing(m).pack(), q -> new HashMap<>());
                            if (buds.containsKey(k)) continue;
                            if (st >= 0) buds.put(k, new Bud(dir.get3DDataValue(), t, (st + 1) * StasisConfig.crystalStageSeconds, st));
                            else if (n.isAir() && Noise.hash32(m.getX(), m.getY(), m.getZ(), dir.get3DDataValue() ^ 0xB0D) < FACE_SHARE)
                                buds.put(k, new Bud(dir.get3DDataValue(), t, 0, -1));
                        }
                    }
        }
    }

    // ---- the charged-shard loot condition

    /** True when the block being broken sits in a violet strata pocket in stopped land (Baughn's tier 2). */
    public record PocketViolet() implements LootItemCondition {
        public static final MapCodec<PocketViolet> CODEC = MapCodec.unit(new PocketViolet());

        @Override
        public MapCodec<PocketViolet> codec() {
            return CODEC;
        }

        @Override
        public boolean test(LootContext ctx) {
            var o = ctx.getOptional(LootContextParams.ORIGIN);
            if (o == null) return false;
            BlockPos pos = BlockPos.containing(o);
            ServerLevel level = ctx.getLevel();
            if (Stasis.isRunning(level, pos)) return false;
            // (as growth: any height, a crystal dug out to the sky is still in its pocket)
            Pockets.Weather w = Pockets.TEST.isEmpty() ? null : Pockets.at(level, pos.getX(), pos.getY(), pos.getZ());
            if (w == null) {
                int id = Pockets.strataIdAnyHeight(level, pos.getX(), pos.getY(), pos.getZ());
                if (id >= 0) w = Pockets.weather(id, Math.floorDiv(pos.getX(), Pockets.POCKET), Math.floorDiv(pos.getY(), Pockets.POCKET),
                    Math.floorDiv(pos.getZ(), Pockets.POCKET), Deeps.realTime(level));
            }
            return w != null && w.state() == Pockets.State.VIOLET;
        }
    }
}
