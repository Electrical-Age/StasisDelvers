package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A chronal accelerator's room (λ-Nero, variant B; notes/timestop/ACCEL-DESIGN.md): it runs the room at its setting,
 * 1x .. 10x, in stopped land too, for W_PER_BLOCK x volume x rate² (RoomMachineBlockEntity has the fill and the store).
 */
public class ChronalAcceleratorBlockEntity extends RoomMachineBlockEntity {
    public ChronalAcceleratorBlockEntity(BlockPos pos, BlockState state) {
        super(StasisRegistry.CHRONAL_ACCELERATOR_ENTITY.get(), pos, state);
    }

    @Override
    double drawFactor(double rate) {
        return rate * rate;
    }
}
