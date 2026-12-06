package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Blocks whose scheduled ticks run in stopped land too: `#stasisdelvers:unbound_ticks` (data). For railway signal
 * lamps (jrddunbr's trainmod: the lamp shows the dispatcher's aspect from a self-rescheduling block tick, while the
 * aspect itself lives in level data and works anywhere; a held tick left a stale lamp in the grey). Baughn 2026-12-06,
 * board #89: signal lamps run in stopped time by a data tag, and their recipe takes a rift crystal for it.
 *
 * <p>Only the tick is exempt, not the place: other blocks in the same column stay held (ServerLevelMixin judges each
 * block). The column gate lets through columns holding a tagged block, noted when one schedules a tick or its chunk
 * loads with one (its block entity: the signals are entity blocks).
 */
public final class UnboundTicks {
    private UnboundTicks() {
    }

    public static final TagKey<Block> TAG = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "unbound_ticks"));

    /** Columns (chunk keys) holding a tagged block, per level; cleared as chunks and levels unload. */
    private static final Map<Level, Set<Long>> COLUMNS = new ConcurrentHashMap<>();

    /** Is this scheduled tick's type (a Block or a Fluid) exempt? */
    public static boolean is(Object type) {
        return type instanceof Block b && b.defaultBlockState().is(TAG);
    }

    /** A tagged block at pos schedules a tick: its column may tick. */
    public static void note(Level level, BlockPos pos) {
        COLUMNS.computeIfAbsent(level, l -> ConcurrentHashMap.newKeySet()).add(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** A tagged block's tick found it gone: its column closes (any other lamp there notes it again with its next tick:
     *  lamps reschedule themselves). An open column re-checks every held tick in it each tick, so it shouldn't linger. */
    public static void forget(Level level, BlockPos pos) {
        Set<Long> s = COLUMNS.get(level);
        if (s != null) s.remove(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** Does this column hold a tagged block (ServerLevelMixin's column gate lets it through)? */
    public static boolean column(Level level, long chunkKey) {
        Set<Long> s = COLUMNS.get(level);
        return s != null && s.contains(chunkKey);
    }

    static void chunkLoad(ChunkEvent.Load e) {
        if (!(e.getLevel() instanceof Level level) || level.isClientSide()) return;
        for (var be : e.getChunk().getBlockEntitiesPos()) {
            if (e.getChunk().getBlockState(be).is(TAG)) {
                note(level, be);
                return;
            }
        }
    }

    static void chunkUnload(ChunkEvent.Unload e) {
        if (!(e.getLevel() instanceof Level level)) return;
        Set<Long> s = COLUMNS.get(level);
        if (s != null) s.remove(e.getChunk().getPos().pack());
    }

    static void levelUnload(LevelAccessor level) {
        COLUMNS.remove(level);
    }
}
