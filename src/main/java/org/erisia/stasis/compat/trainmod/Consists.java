package org.erisia.stasis.compat.trainmod;

import net.minecraft.world.entity.Entity;
import org.ja4.trainmod.api.RailcarType;

import java.util.List;

/** trainmod's public API (loaded only for its cars: Trains.isCar). */
final class Consists {
    private Consists() {
    }

    /** The coupled cars of car's consist, front to rear, car included; empty if it can't be read (a member missing). */
    static List<Entity> members(Entity car) {
        return RailcarType.consist(car).map(c -> c.members().stream().map(RailcarType.ConsistMember::entity).toList())
            .orElse(List.of());
    }

    /** Is the whole consist standing still (trainmod's own test for loaders)? */
    static boolean standing(Entity car) {
        return RailcarType.stationaryForTransfer(car);
    }
}
