package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jspecify.annotations.Nullable;

/**
 * The chronal accelerator (λ-Nero, variant B): a machine set into a wall of a sealed riftstone room. It finds the room
 * (RoomMachineBlockEntity: a flood fill from its sides), takes FE from outside (an EA exporter against it) and makes the
 * room run, in stopped land too, at its setting, 1x .. 10x (STEP 0..18), set by its lever (AcceleratorLevers); every
 * click says how the room stands.
 */
public class ChronalAcceleratorBlock extends RoomMachineBlock {
    public static final IntegerProperty STEP = IntegerProperty.create("step", 0, 18);

    public ChronalAcceleratorBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(STEP, 2).setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(STEP, LIT);
    }

    /** The rate a setting stands for: 1 + step / 2. */
    public static double rateOf(int step) {
        return 1 + step * 0.5;
    }

    @Override
    public double rate(int step) {
        return rateOf(step);
    }

    @Override
    public IntegerProperty stepProperty() {
        return STEP;
    }

    @Override
    public int maxStep() {
        return 18;
    }

    @Override
    public int lowestStep() {
        return 0;   // (1x still runs a room in stopped land)
    }

    @Override
    public String title() {
        return "Chronal accelerator";
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ChronalAcceleratorBlockEntity(pos, state);
    }
}
