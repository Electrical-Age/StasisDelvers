package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A survey pole: the player's 1-wide sketch of the tower. Vertical poles stacked on the base are the mast, horizontal
 * ones the booms. It behaves like scaffolding (Baughn, msg 1559520240113680406): you walk on its top, climb the mast
 * from inside, and a pole used on a pole extends the line (PoleItem). After the raise, the mast column becomes the
 * tower's ladder well.
 */
public class TowerPoleBlock extends Block {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;

    /** SURVEY: a plain pole. Once its tower is built (TowerStructure): LADDER, the box ladder in the tower's well (the
     *  mast up to the ladder top); HIDDEN, not drawn (the generated tower is drawn in its place). */
    public enum Part implements net.minecraft.util.StringRepresentable {
        SURVEY, LADDER, HIDDEN;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    static final VoxelShape Y_SHAPE = Block.box(5, 0, 5, 11, 16, 11);
    static final VoxelShape X_SHAPE = Block.box(0, 5, 5, 16, 11, 11);
    static final VoxelShape Z_SHAPE = Block.box(5, 5, 0, 11, 11, 16);
    /** What you stand on: a thin deck at the top, like scaffolding's. */
    static final VoxelShape DECK = Block.box(0, 14, 0, 16, 16, 16);

    public TowerPoleBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Y).setValue(PART, Part.SURVEY));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, PART);
    }

    public static boolean isMast(BlockState s) {
        return s.is(StasisRegistry.TOWER_SEGMENT.get()) && s.getValue(AXIS) == Direction.Axis.Y;
    }

    /** Horizontal when placed against the side of another pole (a boom), else vertical. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction face = ctx.getClickedFace();
        BlockState behind = ctx.getLevel().getBlockState(ctx.getClickedPos().relative(face.getOpposite()));
        Direction.Axis axis = face.getAxis().isHorizontal() && (behind.is(this) || TowerBlock.isCoreTop(behind)) ? face.getAxis() : Direction.Axis.Y;
        return defaultBlockState().setValue(AXIS, axis);
    }

    /** A pole in hand replaces the clicked pole, so PoleItem sees the pole itself as the clicked position (as scaffolding does). */
    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
        return ctx.getItemInHand().is(asItem());
    }

    /** The box ladder's outline: its model's extent. */
    static final VoxelShape LADDER_SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    /**
     * The outlines of hidden poles, from the generated tower drawn over them (Baughn: the outline of a hidden pole showed
     * where nothing was drawn). Filled on the client by TowerRenderer when it uploads a tower's mesh (empty where its cell
     * holds no geometry), keyed by position; empty on the server, where the plain pole shape stands in.
     */
    public static final java.util.Map<Long, VoxelShape> DRAWN = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Part part = state.getValue(PART);
        if (part == Part.HIDDEN) {
            VoxelShape drawn = DRAWN.get(pos.asLong());
            if (drawn != null) return drawn;
        } else if (part == Part.LADDER && state.getValue(AXIS) == Direction.Axis.Y) {
            return LADDER_SHAPE;
        }
        return switch (state.getValue(AXIS)) {
            case X -> X_SHAPE;
            case Y -> Y_SHAPE;
            case Z -> Z_SHAPE;
        };
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (ctx.isPlacement()) return Shapes.empty();
        boolean ladder = ladder(state);
        // inside the ladder there is no deck between poles (you slide down, as on a ladder); its top pole keeps one
        if (ctx.isAbove(Shapes.block(), pos, true) && !ctx.isDescending() && !(ladder && ladder(level.getBlockState(pos.above())))) return DECK;
        if (well(state) && ctx instanceof net.minecraft.world.phys.shapes.EntityCollisionContext ec && ec.getEntity() != null) return cage(level, pos, ec.getEntity());
        return Shapes.empty();
    }

    /** A pole of the box ladder (the mast of a raised tower, up to the ladder top). */
    static boolean ladder(BlockState s) {
        return isMast(s) && s.getValue(PART) == Part.LADDER;
    }

    /** A mast pole of a raised tower: the box ladder, or the hidden poles above it inside the drawn tower. */
    static boolean well(BlockState s) {
        return isMast(s) && s.getValue(PART) != Part.SURVEY;
    }

    /** The cage's wall thickness (blocks), at the cell's edge: the opening is as wide as it can be. */
    static final double WALL = 0.25 / 16;
    /** The cage's walls by a mask of Direction.get2DDataValue bits. */
    static final VoxelShape[] CAGES = new VoxelShape[16];
    static {
        VoxelShape[] wall = new VoxelShape[4];
        wall[Direction.NORTH.get2DDataValue()] = Shapes.box(0, 0, 0, 1, 1, WALL);
        wall[Direction.SOUTH.get2DDataValue()] = Shapes.box(0, 0, 1 - WALL, 1, 1, 1);
        wall[Direction.WEST.get2DDataValue()] = Shapes.box(0, 0, 0, WALL, 1, 1);
        wall[Direction.EAST.get2DDataValue()] = Shapes.box(1 - WALL, 0, 0, 1, 1, 1);
        for (int m = 0; m < 16; m++) {
            VoxelShape s = Shapes.empty();
            for (int i = 0; i < 4; i++) if ((m & 1 << i) != 0) s = Shapes.or(s, wall[i]);
            CAGES[m] = s;
        }
    }

    /**
     * The box ladder keeps a climber in until a deck (Baughn, #477): for a player whose box is wholly inside this
     * column's cage, whose feet are in a mast pole above the ladder's foot, and with a ladder pole below in this column,
     * every mast pole of the column the player's box reaches has thin walls at its edges. A side is open where there is a
     * floor to step out onto (the cell beside and below the feet: a solid top, a pole or the core). No walls at the foot
     * (feet in the lowest ladder pole: you walk off the core's top) nor once the feet are above the mast's top pole (you
     * stand on its deck, the top deck). The hidden poles above the ladder top, inside the drawn tower, are caged too:
     * walls only in the ladder poles let a climber at the ladder top walk off its deck (or past the walls' last few
     * pixels below the head) and fall down the outside of the mast (AdventurAgent, client look 2026-11-22). Walking into
     * a wall is what climbs, as on a ladder. Only for someone already inside, so the ladder can be entered from anywhere
     * and nobody outside bumps into it. Not for a flying player.
     */
    static VoxelShape cage(BlockGetter level, BlockPos pos, net.minecraft.world.entity.Entity e) {
        if (!(e instanceof net.minecraft.world.entity.player.Player p) || p.isSpectator() || p.getAbilities().flying) return Shapes.empty();
        net.minecraft.world.phys.AABB b = e.getBoundingBox();
        double eps = 5e-8;   // under the 1e-7 by which the game's collision still sees a wall the box touches
        if (b.minX < pos.getX() + WALL - eps || b.maxX > pos.getX() + 1 - WALL + eps
            || b.minZ < pos.getZ() + WALL - eps || b.maxZ > pos.getZ() + 1 - WALL + eps) return Shapes.empty();
        BlockPos feet = new BlockPos(pos.getX(), net.minecraft.util.Mth.floor(e.getY()), pos.getZ());
        if (!well(level.getBlockState(feet)) || !caged(level, feet.below())) return Shapes.empty();
        int mask = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos f = feet.relative(d).below();
            BlockState fs = level.getBlockState(f);
            boolean floor = fs.is(StasisRegistry.TOWER_SEGMENT.get()) || fs.is(StasisRegistry.TOWER.get()) || fs.isFaceSturdy(level, f, Direction.UP);
            if (!floor) mask |= 1 << d.get2DDataValue();
        }
        return CAGES[mask];
    }

    /** Below caged feet: a mast pole with a ladder pole at or under it (the climb from the core's top up the well). */
    static boolean caged(BlockGetter level, BlockPos below) {
        for (int i = 0; i < 64; i++, below = below.below()) {
            BlockState s = level.getBlockState(below);
            if (ladder(s)) return true;
            if (!well(s)) return false;
        }
        return false;
    }

    static boolean climbable(BlockState state) {
        return state.getValue(AXIS) == Direction.Axis.Y && state.getValue(PART) != Part.HIDDEN;
    }

    @Override
    public boolean isLadder(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
        return climbable(state);
    }

    @Override
    public boolean isScaffolding(BlockState state, LevelReader level, BlockPos pos, LivingEntity entity) {
        // the box ladder is a ladder, not scaffolding: sneaking holds your height in it (#477)
        return climbable(state) && state.getValue(PART) != Part.LADDER;
    }

    @Override
    protected net.minecraft.world.level.block.RenderShape getRenderShape(BlockState state) {
        return state.getValue(PART) == Part.HIDDEN ? net.minecraft.world.level.block.RenderShape.INVISIBLE
            : net.minecraft.world.level.block.RenderShape.MODEL;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        Direction.Axis a = state.getValue(AXIS);
        if (a == Direction.Axis.Y || rotation == Rotation.NONE || rotation == Rotation.CLOCKWISE_180) return state;
        return state.setValue(AXIS, a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X);
    }
}
