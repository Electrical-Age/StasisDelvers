package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jspecify.annotations.Nullable;

/**
 * The chronal damper (λ-Nero: "an inversion of the temporal accelerator"; Baughn chose a riftstone room, 2026-12-05):
 * set into a wall of a sealed riftstone room like the chronal accelerator, it slows the room's time or stops it, in
 * running land, in a tower's field and in levels that never stop (Rooms caps Stasis.rateAt there). Settings (STEP):
 * 0 off (1x), 1 0.5x, 2 0.25x, 3 0.1x, 4 stopped. An open riftstone door lets the room out, as for the accelerator
 * (Baughn: close the door, or build an airlock).
 */
public class ChronalDamperBlock extends RoomMachineBlock {
    public static final IntegerProperty STEP = IntegerProperty.create("step", 0, 4);
    private static final double[] RATES = {1, 0.5, 0.25, 0.1, 0};

    public ChronalDamperBlock(Properties p) {
        super(p, "Chronal damper", RATES, 1, 4);   // (lowest 1: 0 is plain time, no room)
    }

    @Override
    public IntegerProperty stepProperty() {
        return STEP;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ChronalDamperBlockEntity(pos, state);
    }
}
