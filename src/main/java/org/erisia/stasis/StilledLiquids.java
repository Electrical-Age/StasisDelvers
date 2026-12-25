package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Stilled liquids (Baughn): in stopped land water and lava are solid, and a shovel (or the EA drill) takes a block of
 * one as "stilled water" or "stilled lava"; a bucket can't (buckets are for liquids). Placed where time runs, it turns
 * back into its liquid in a moment; in stopped land it stays a solid block until a field arrives. Stilled lava stacks
 * only to 4 (it's very portable heat). Only source blocks and falling columns give one (no flowing-edge farming).
 * Other mods' liquids are solid and dug away too, but give nothing.
 */
public final class StilledLiquids {
    private StilledLiquids() {
    }

    /**
     * Does this entity sail through stopped water as through running water? Boats do (Baughn, #160: boats sail stopped
     * water): stopped water stays solid to everyone else, but a boat must be placeable on it (BoatItem's free-space test
     * met a solid block: nothing happened, AdventurAgent 2026-11-22) and float in it. An unheld boat in stopped land is
     * frozen anyway; one held by a gloved rider (Grip) sails. Lava stays solid to boats. Both sides (LiquidBlockMixin,
     * FluidCellCollisionMixin), so the client's prediction agrees.
     */
    public static boolean sails(net.minecraft.world.entity.Entity e, BlockState s) {
        return e instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat && s.getFluidState().is(net.minecraft.tags.FluidTags.WATER);
    }

    /** A stilled liquid block: solid while time is stopped here; it thaws back into its liquid where time runs. */
    public static final class StilledBlock extends Block {
        final boolean lava;

        public StilledBlock(BlockBehaviour.Properties p, boolean lava) {
            super(p);
            this.lava = lava;
        }

        @Override
        protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
            // (scheduled ticks don't run in stopped land: there it waits for a field)
            if (!level.isClientSide()) level.scheduleTick(pos, this, 30);
        }

        @Override
        protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            if (!Stasis.isRunning(level, pos)) return;
            level.setBlockAndUpdate(pos, (lava ? Blocks.LAVA : Blocks.WATER).defaultBlockState());
        }

        @Override
        protected boolean isRandomlyTicking(BlockState state) {
            return true;
        }

        @Override
        protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
            tick(state, level, pos, random);
        }
    }

    public static boolean isTool(ItemStack st) {
        if (st.is(ItemTags.SHOVELS)) return true;
        return st.getItem() instanceof mods.eln.generic.IDescriptorItem di
            && di.getEaDescriptor() instanceof mods.eln.item.electricalitem.ElectricalPickaxe;
    }

    /** Right-click with a shovel at a stopped liquid: take a stilled block of it. */
    static void use(PlayerInteractEvent.RightClickItem e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(p.level() instanceof ServerLevel level) || !isTool(e.getItemStack())) return;
        var hit = Item.getPlayerPOVHitResult(level, p, ClipContext.Fluid.ANY);
        if (hit.getType() != HitResult.Type.BLOCK) return;
        if (take(p, level, hit.getBlockPos(), e.getItemStack(), e.getHand())) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /**
     * ... or with the shovel on the liquid as a block: stopped liquids are solid, so the client sends a click on a block
     * and RightClickItem never fires (λ-Nero: the shovel didn't work).
     */
    static void useOnBlock(PlayerInteractEvent.RightClickBlock e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !(p.level() instanceof ServerLevel level) || !isTool(e.getItemStack())) return;
        BlockPos at = e.getPos();
        if (!isLiquidCell(level.getBlockState(at))) {   // (lava isn't solid: the click went through it)
            var hit = Item.getPlayerPOVHitResult(level, p, ClipContext.Fluid.ANY);
            if (hit.getType() == HitResult.Type.BLOCK) at = hit.getBlockPos();
        }
        if (take(p, level, at, e.getItemStack(), e.getHand())) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /**
     * ... or by digging at it (left-click), which players try first (Baughn: the spawn ocean couldn't be dug). The
     * client's crosshair ignores fluids, so the client looks for stopped liquid itself and asks (StasisNet.DigStilled);
     * the server looks again along the player's view, within reach.
     */
    public static void dig(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level)) return;
        // (a backpack's tool swapper never sees this dig: Stasis takes the shovel out for it; nero 2026-11-10)
        if (!isTool(p.getMainHandItem()) && net.neoforged.fml.ModList.get().isLoaded("sophisticatedbackpacks")) {
            var hit = Item.getPlayerPOVHitResult(level, p, ClipContext.Fluid.ANY);
            if (hit.getType() != HitResult.Type.BLOCK || !isStoppedLiquid(level, hit.getBlockPos())) return;
            org.erisia.stasis.compat.backpacks.BackpackShovel.swapIn(p, StilledLiquids::isTool);
        }
        ItemStack tool = p.getMainHandItem();
        if (!isTool(tool)) return;
        var hit = Item.getPlayerPOVHitResult(level, p, ClipContext.Fluid.ANY);
        if (hit.getType() == HitResult.Type.BLOCK) take(p, level, hit.getBlockPos(), tool, net.minecraft.world.InteractionHand.MAIN_HAND);
    }

    /** Client: is the player digging (left-click) at a stopped liquid with a shovel? Then ask the server and swing. */
    public static boolean clientDig(net.minecraft.world.entity.player.Player p) {
        if (!isTool(p.getMainHandItem())) return false;
        return stoppedLiquidInView(p);
    }

    /**
     * Client: digging (a click, not held) at a stopped liquid without a shovel, with Sophisticated Backpacks loaded? The
     * server may swap one in from a backpack's tool swapper (BackpackShovel). The click isn't taken from vanilla.
     */
    public static boolean clientDigForBackpack(net.minecraft.world.entity.player.Player p) {
        return !isTool(p.getMainHandItem()) && !p.isCreative() && net.neoforged.fml.ModList.get().isLoaded("sophisticatedbackpacks")
            && stoppedLiquidInView(p);
    }

    static boolean stoppedLiquidInView(net.minecraft.world.entity.player.Player p) {
        var hit = Item.getPlayerPOVHitResult(p.level(), p, ClipContext.Fluid.ANY);
        return hit.getType() == HitResult.Type.BLOCK && isStoppedLiquid(p.level(), hit.getBlockPos());
    }

    static boolean isStoppedLiquid(Level level, BlockPos at) {
        return isLiquidCell(level.getBlockState(at)) && !Stasis.isRunning(level, at);
    }

    /**
     * A cell that is only liquid: water, lava or another mod's (source, falling or flowing) and bubble columns (nero 2026-11-10: they
     * were solid but couldn't be dug). Plants in water (kelp, seagrass) break as plants; waterlogged blocks and EA
     * reservoir cells aren't liquid cells.
     */
    public static boolean isLiquidCell(BlockState st) {
        return (st.getBlock() instanceof LiquidBlock || st.getBlock() instanceof net.minecraft.world.level.block.BubbleColumnBlock)
            && !st.getFluidState().isEmpty();
    }

    /** Is there a stilled block of this liquid: water and lava, not Electrical Age's crude, fuels and latex. */
    public static boolean stills(net.minecraft.world.level.material.FluidState f) {
        return f.is(net.minecraft.tags.FluidTags.LAVA) || f.is(net.minecraft.tags.FluidTags.WATER);
    }

    /** What Jade says of a stopped liquid (a lang key): a shovel digs it, or only clears it away. */
    public static String hint(BlockState st) {
        return stills(st.getFluidState()) ? "jade.stasisdelvers.stilled_liquid" : "jade.stasisdelvers.stopped_liquid";
    }

    public static boolean take(ServerPlayer p, ServerLevel level, BlockPos pos, ItemStack tool, net.minecraft.world.InteractionHand hand) {
        BlockState st = level.getBlockState(pos);
        if (!isLiquidCell(st) || Stasis.isRunning(level, pos)) return false;
        var fs = st.getFluidState();
        boolean lava = fs.is(net.minecraft.tags.FluidTags.LAVA);
        if (!level.mayInteract(p, pos)) return false;
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        // Every stopped liquid cell is solid, so every one can be dug (nero 2026-11-10: a flowing edge walled players in),
        // but only sources, falling columns and bubble columns give a block (no flowing-edge farming).
        boolean whole = fs.isSource() || (st.getBlock() instanceof LiquidBlock && st.getValue(LiquidBlock.LEVEL) >= 8);
        ItemStack got = whole && stills(fs) ? new ItemStack(lava ? StasisRegistry.STILLED_LAVA.get() : StasisRegistry.STILLED_WATER.get()) : ItemStack.EMPTY;
        if (!got.isEmpty() && !p.getInventory().add(got))
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, p.getX(), p.getY(), p.getZ(), got));
        tool.hurtAndBreak(1, p, hand);
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_BREAK, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, lava ? 0.6f : 1.3f);
        return true;
    }

    /**
     * In stopped land water and lava are solid, but the crosshair passes through them, so a block couldn't be placed
     * against them (λ-Nero: players got stuck in holes dug into stilled water). A block item used at a stopped liquid
     * goes into the space in front of the face aimed at, as against any block.
     */
    static void placeAgainst(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickItem e) {
        var p = e.getEntity();
        ItemStack stack = e.getItemStack();
        if (!(stack.getItem() instanceof net.minecraft.world.item.BlockItem bi)) return;
        var hit = Item.getPlayerPOVHitResult(p.level(), p, ClipContext.Fluid.ANY);
        if (hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos at = hit.getBlockPos();
        if (!isStoppedLiquid(p.level(), at)) return;
        if (p.distanceToSqr(hit.getLocation()) > p.blockInteractionRange() * p.blockInteractionRange()) return;
        e.setCanceled(true);
        if (p.level().isClientSide()) {
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            return;
        }
        var front = new net.minecraft.world.phys.BlockHitResult(hit.getLocation(), hit.getDirection(), at.relative(hit.getDirection()), false);
        var r = bi.place(new net.minecraft.world.item.context.BlockPlaceContext(p, e.getHand(), stack, front));
        e.setCancellationResult(r);
    }
}
