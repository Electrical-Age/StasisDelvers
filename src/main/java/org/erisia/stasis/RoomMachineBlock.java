package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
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

    /** The rate each setting stands for, by step. */
    private final double[] rates;
    private final int lowestStep;
    private final String title;

    /** rates: by step, 0 .. the last of stepProperty. */
    protected RoomMachineBlock(Properties p, String title, double[] rates, int lowestStep, int defaultStep) {
        super(p);
        this.title = title;
        this.rates = rates;
        this.lowestStep = lowestStep;
        registerDefaultState(stateDefinition.any().setValue(stepProperty(), defaultStep).setValue(LIT, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(stepProperty(), LIT);
    }

    /** The setting's property (0 .. maxStep): a static, as Block's constructor asks for it before any field is set. */
    public abstract IntegerProperty stepProperty();

    public int maxStep() {
        return rates.length - 1;
    }

    /** The lowest setting that still holds a room (the power fallback stops there). */
    public int lowestStep() {
        return lowestStep;
    }

    /** The rate a setting stands for. */
    public double rate(int step) {
        return rates[step];
    }

    /** The machine's name in its click message. */
    public String title() {
        return title;
    }

    /** A rate as the click shows it: "2.5×", "0.25×", "stopped". */
    public static String rateText(double rate) {
        if (rate <= 0) return "stopped";
        return (rate < 1 ? String.format("%.2f", rate).replaceAll("0$", "") : String.format("%.1f", rate)) + "×";
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide()) return null;
        return (l, p, s, be) -> {
            if (be instanceof RoomMachineBlockEntity a && l instanceof ServerLevel sl) a.serverTick(sl);
        };
    }
}
