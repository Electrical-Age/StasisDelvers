package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import org.jspecify.annotations.Nullable;

/**
 * A machine set into a wall of a sealed riftstone room that sets the room's time (RoomMachineBlockEntity): the chronal
 * accelerator (faster) and the chronal damper (slower or stopped). Each has a setting (its STEP) moved by its lever
 * (AcceleratorLevers) and is LIT while it holds its room.
 */
public abstract class RoomMachineBlock extends Block implements EntityBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    protected RoomMachineBlock(Properties p) {
        super(p);
    }

    /** The setting's property (0 .. maxStep). */
    public abstract IntegerProperty stepProperty();

    public abstract int maxStep();

    /** The lowest setting that still holds a room (the power fallback stops there). */
    public abstract int lowestStep();

    /** The rate a setting stands for. */
    public abstract double rate(int step);

    /** The machine's name in its click message. */
    public abstract String title();

    /** A rate as the click shows it: "2.5x", "0.25x", "stopped". */
    public static String rateText(double rate) {
        if (rate <= 0) return "stopped";
        return (rate < 1 ? String.format("%.2f", rate).replaceAll("0$", "") : String.format("%.1f", rate)) + "x";
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide()) return null;
        return (l, p, s, be) -> {
            if (be instanceof RoomMachineBlockEntity a && l instanceof ServerLevel sl) a.serverTick(sl);
        };
    }
}
