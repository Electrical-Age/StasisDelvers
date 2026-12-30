package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.erisia.stasis.compat.trainmod.Trackside;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blocks whose scheduled ticks run in stopped land too: every block of `#stasisdelvers:unbound_ticks` (data), and
 * jrddunbr's trainmod signals and switch stands of a Rift type (compat/trainmod/Trackside: the plain ones wait like any
 * other block; Baughn and jrddunbr 2026-12-29, Discord 1587440853989855353).
 *
 * <p>Only the tick is exempt, not the place: other blocks in the same column stay held (ServerLevelMixin judges each
 * block). The column gate lets a column through while an unbound tick waits in it: each is noted as it is scheduled (or
 * as its chunk starts ticking, with the ticks saved in it) and struck off as it comes up. An open column re-checks every
 * held tick in it each tick, so it closes with its last unbound one.
 */
public final class UnboundTicks {
    private UnboundTicks() {
    }

    public static final TagKey<Block> TAG = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "unbound_ticks"));

    /** trainmod's equipment blocks (its own tags: empty without it, so nothing here then loads its classes). */
    private static final TagKey<Block> SIGNALS = trainmod("signals"), SWITCH_MOTORS = trainmod("switch_motors"), DETECTORS = trainmod("defect_detectors");

    private static TagKey<Block> trainmod(String name) {
        return TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("trainmod", name));
    }

    private record Waiting(long pos, Block block) {
    }

    /** The unbound ticks waiting in each column (chunk key), per level; dropped as chunks and levels unload. */
    private static final Map<Level, Map<Long, Set<Waiting>>> COLUMNS = new ConcurrentHashMap<>();

    /** Does a scheduled tick of this type (a Block or a Fluid) at pos run in stopped land? The chunk must be loaded. */
    public static boolean runs(ServerLevel level, BlockPos pos, Object type) {
        if (!(type instanceof Block b)) return false;
        BlockState s = b.defaultBlockState();
        return s.is(TAG) || s.is(SIGNALS) && Trackside.riftSignal(level, pos) || s.is(SWITCH_MOTORS) && Trackside.riftMotor(level, pos);
    }

    /** Is this block entity's block a detector that runs in stopped land (Stasis.exemptBlockEntity: it ticks as one)? */
    static boolean detector(ServerLevel level, BlockPos pos, BlockState state) {
        return state.is(DETECTORS) && Trackside.riftDetector(level, pos);
    }

    /** An unbound tick was scheduled at pos: its column may tick. */
    public static void note(Level level, BlockPos pos, Block type) {
        COLUMNS.computeIfAbsent(level, l -> new ConcurrentHashMap<>())
            .computeIfAbsent(ChunkPos.pack(pos), k -> ConcurrentHashMap.newKeySet()).add(new Waiting(pos.asLong(), type));
    }

    /** A block tick came up at pos (it runs now, or is held and scheduled again): it no longer keeps the column open. */
    public static void cameUp(Level level, BlockPos pos, Block type) {
        Map<Long, Set<Waiting>> columns = COLUMNS.get(level);
        if (columns == null) return;
        long key = ChunkPos.pack(pos);
        Set<Waiting> waiting = columns.get(key);
        if (waiting != null && waiting.remove(new Waiting(pos.asLong(), type)) && waiting.isEmpty()) columns.remove(key);
    }

    /** Does an unbound tick wait in this column (ServerLevelMixin's column gate lets it through)? */
    public static boolean column(Level level, long chunkKey) {
        Map<Long, Set<Waiting>> columns = COLUMNS.get(level);
        return columns != null && columns.containsKey(chunkKey);
    }

    /**
     * A chunk starts ticking (ServerLevel.startTickingChunk): its saved ticks are now in its queue, without having been
     * scheduled (createTick). Not at the chunk's load event: the ticks aren't unpacked then, and asking the level about
     * a block in a chunk that is still loading may wait for it.
     */
    public static void startTicking(ServerLevel level, LevelChunk chunk) {
        if (chunk.getBlockTicks() instanceof LevelChunkTicks<Block> ticks)
            ticks.getAll().filter(t -> runs(level, t.pos(), t.type())).forEach(t -> note(level, t.pos(), t.type()));
    }

    static void chunkUnload(ChunkEvent.Unload e) {
        if (!(e.getLevel() instanceof Level level)) return;
        Map<Long, Set<Waiting>> columns = COLUMNS.get(level);
        if (columns != null) columns.remove(e.getChunk().getPos().pack());
    }

    static void levelUnload(LevelAccessor level) {
        COLUMNS.remove(level);
    }
}
