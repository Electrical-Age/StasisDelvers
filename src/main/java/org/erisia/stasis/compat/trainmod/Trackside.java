package org.erisia.stasis.compat.trainmod;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import org.erisia.stasis.StasisDelvers;
import org.ja4.trainmod.api.TracksideEquipment;

/**
 * trainmod's signals in stopped land: only Rift types work there (Baughn and jrddunbr 2026-12-29, Discord
 * 1587440853989855353). The types are data (data/stasisdelvers/trainmod/signal_type, each crafted from its plain kit and
 * a rift crystal); the tag `#stasisdelvers:rift` of trainmod's signal type registry says which run. Switch stands and
 * turnouts all work there (Baughn 2026-12-30, "for now", 1587708061970079805): `#stasisdelvers:unbound_ticks`.
 *
 * <p>Uses trainmod's API: loaded only when trainmod is there (UnboundTicks goes by its block tag).
 */
public final class Trackside {
    private Trackside() {
    }

    private static final TagKey<TracksideEquipment.Definition> RIFT =
        TagKey.create(TracksideEquipment.SIGNAL.registryKey(), Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "rift"));

    /** Is the signal at pos (any part of its mast) of a Rift type? (One whose pack is gone: no.) */
    public static boolean riftSignal(ServerLevel level, BlockPos pos) {
        var key = TracksideEquipment.SIGNAL.registryKey();
        return TracksideEquipment.SIGNAL.type(level, pos)
            .flatMap(id -> level.registryAccess().lookupOrThrow(key).get(ResourceKey.create(key, id))).filter(h -> h.is(RIFT)).isPresent();
    }
}
