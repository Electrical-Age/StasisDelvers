package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A chronal damper's room (λ-Nero's inversion of the accelerator; Baughn 2026-12-05): time in the room runs at its
 * setting, 0.5x .. 0.1x or stopped, wherever it is (running land, a tower's field, the Nether). Holding time still costs
 * what speeding it up would (Baughn: "0.6 to 0.1 is the same as 0.6 to 1, and 0.1 to 0 doubles it again"): 0.1x pays an
 * accelerator's 1x, W_PER_BLOCK a block, stopped twice that, and the steps between by log(1/rate).
 */
public class ChronalDamperBlockEntity extends RoomMachineBlockEntity {
    public ChronalDamperBlockEntity(BlockPos pos, BlockState state) {
        super(StasisRegistry.CHRONAL_DAMPER_ENTITY.get(), pos, state);
    }

    @Override
    double drawFactor(double rate) {
        return drawFactorFor(rate);
    }

    /** 0 at 1x, 1 at 0.1x (log10(1 / rate)), 2 stopped. */
    static double drawFactorFor(double rate) {
        if (rate <= 0) return 2;
        return Math.max(0, Math.min(1, Math.log10(1 / rate)));
    }
}
