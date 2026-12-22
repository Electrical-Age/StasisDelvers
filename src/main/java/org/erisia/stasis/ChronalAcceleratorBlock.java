package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jspecify.annotations.Nullable;

import java.util.stream.IntStream;

/**
 * The chronal accelerator (λ-Nero, variant B): a machine set into a wall of a sealed riftstone room. It finds the room
 * (RoomMachineBlockEntity: a flood fill from its sides), takes FE from outside (an EA exporter against it) and makes the
 * room run, in stopped land too, at its setting, 1x .. 10x (STEP 0..18), set by its lever (AcceleratorLevers); every
 * click says how the room stands.
 */
public class ChronalAcceleratorBlock extends RoomMachineBlock {
    public static final IntegerProperty STEP = IntegerProperty.create("step", 0, 18);
    /** 1x .. 10x in steps of a half. */
    private static final double[] RATES = IntStream.rangeClosed(0, 18).mapToDouble(s -> 1 + s * 0.5).toArray();

    public ChronalAcceleratorBlock(Properties p) {
        super(p, "Chronal accelerator", RATES, 0, 2);   // (lowest 0: 1x still runs a room in stopped land)
    }

    @Override
    public IntegerProperty stepProperty() {
        return STEP;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ChronalAcceleratorBlockEntity(pos, state);
    }
}
