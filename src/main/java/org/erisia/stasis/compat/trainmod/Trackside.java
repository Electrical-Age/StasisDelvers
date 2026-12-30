package org.erisia.stasis.compat.trainmod;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import org.erisia.stasis.StasisDelvers;
import org.ja4.trainmod.api.TracksideEquipment;

/**
 * trainmod's signals and defect detectors in stopped land: only Rift types work there (Baughn and jrddunbr 2026-12-29,
 * Discord 1587440853989855353). The types are data (data/stasisdelvers/trainmod/*_type, each crafted from its plain kit
 * and a rift crystal); the tag `#stasisdelvers:rift` of trainmod's registry of each says which run. Signals work by block
 * ticks (UnboundTicks), detectors by a block entity ticker (Stasis.exemptBlockEntity). Switch stands and turnouts all
 * work there (Baughn 2026-12-30, "for now", 1587708061970079805): `#stasisdelvers:unbound_ticks`.
 *
 * <p>Uses trainmod's API: loaded only when trainmod is there (UnboundTicks goes by its block tags).
 */
public final class Trackside {
    private Trackside() {
    }

    /** Is the signal at pos (any part of its mast) of a Rift type? */
    public static boolean riftSignal(ServerLevel level, BlockPos pos) {
        return rift(TracksideEquipment.SIGNAL, level, pos);
    }

    public static boolean riftDetector(ServerLevel level, BlockPos pos) {
        return rift(TracksideEquipment.DEFECT_DETECTOR, level, pos);
    }

    /** (One whose type's pack is gone: no.) */
    private static boolean rift(TracksideEquipment equipment, ServerLevel level, BlockPos pos) {
        var key = equipment.registryKey();
        TagKey<TracksideEquipment.Definition> tag = TagKey.create(key, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "rift"));
        return equipment.type(level, pos)
            .flatMap(id -> level.registryAccess().lookupOrThrow(key).get(ResourceKey.create(key, id))).filter(h -> h.is(tag)).isPresent();
    }
}
