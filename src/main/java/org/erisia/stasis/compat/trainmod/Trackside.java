package org.erisia.stasis.compat.trainmod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.erisia.stasis.Stasis;
import org.erisia.stasis.StasisDelvers;
import org.ja4.trainmod.api.AutomaticPointThrowEvent;
import org.ja4.trainmod.api.TracksideEquipment;

import java.util.Optional;

/**
 * trainmod's trackside equipment in stopped land: only Rift types work there (Baughn and jrddunbr 2026-12-29, Discord
 * 1587440853989855353). The types are data (data/stasisdelvers/trainmod/*_type, each crafted from its plain kit and a
 * rift crystal); the tag `#stasisdelvers:rift` of each of trainmod's three type registries says which run.
 *
 * <p>Signals and stands work by block ticks (UnboundTicks), detectors by a block entity ticker (Stasis.exemptBlockEntity).
 * Turnouts have no type: their ticks run everywhere (`#stasisdelvers:unbound_ticks`; all they do is follow redstone and
 * the dispatcher) and {@link #points} refuses the throw where time is stopped unless a Rift stand works the points.
 *
 * <p>Uses trainmod's API: loaded only when trainmod is there (the callers go by its block tags).
 */
public final class Trackside {
    private Trackside() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(Trackside::points);
        NeoForge.EVENT_BUS.addListener(Trackside::click);
    }

    public static boolean riftSignal(ServerLevel level, BlockPos pos) {
        return rift(TracksideEquipment.SIGNAL, level, TracksideEquipment.SIGNAL.type(level, pos));
    }

    public static boolean riftMotor(ServerLevel level, BlockPos pos) {
        return rift(TracksideEquipment.SWITCH_MOTOR, level, TracksideEquipment.SWITCH_MOTOR.type(level, pos));
    }

    public static boolean riftDetector(ServerLevel level, BlockPos pos) {
        return rift(TracksideEquipment.DEFECT_DETECTOR, level, TracksideEquipment.DEFECT_DETECTOR.type(level, pos));
    }

    /** Is this type of equipment in its registry's `#stasisdelvers:rift`? (No type, or one whose pack is gone: no.) */
    private static boolean rift(TracksideEquipment equipment, ServerLevel level, Optional<Identifier> type) {
        if (type.isEmpty()) return false;
        var tag = TagKey.create(equipment.registryKey(), Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "rift"));
        return level.registryAccess().lookupOrThrow(equipment.registryKey())
            .get(ResourceKey.create(equipment.registryKey(), type.get())).filter(h -> h.is(tag)).isPresent();
    }

    /**
     * An automatic throw (redstone, dispatch, an interlock) where the points stand in stopped land: only by a Rift stand.
     * The dispatcher then keeps the train waiting. By the moment's rate (isRunning), as block ticks are judged.
     */
    static void points(AutomaticPointThrowEvent e) {
        if (!Stasis.isRunning(e.level(), e.turnout()) && !rift(TracksideEquipment.SWITCH_MOTOR, e.level(), e.motorType()))
            e.setCanceled(true);
    }

    /**
     * A plain stand clicked in stopped land: the throw waits for time, and nothing on the stand shows it, so say it. Only
     * for the click that queues one (a second click takes it back; sneaking or holding a CTC terminal opens a screen).
     */
    static void click(PlayerInteractEvent.RightClickBlock e) {
        if (e.getHand() != InteractionHand.MAIN_HAND || !(e.getLevel() instanceof ServerLevel level) || e.getEntity().isSecondaryUseActive()) return;
        BlockPos pos = e.getPos();
        if (TracksideEquipment.SWITCH_MOTOR.type(level, pos).isEmpty() || Stasis.isRunning(level, pos) || riftMotor(level, pos)) return;
        for (InteractionHand hand : InteractionHand.values())
            if (e.getEntity().getItemInHand(hand).typeHolder().is(Identifier.fromNamespaceAndPath("trainmod", "ctc_config_terminal"))) return;
        if (!pending(level.getBlockState(pos))) e.getEntity().sendOverlayMessage(Component.translatable("message.stasisdelvers.stand_waits"));
    }

    /** Does this stand have a throw waiting (trainmod's own block state property; its API has no word for it)? */
    public static boolean pending(BlockState stand) {
        return stand.getProperties().stream().anyMatch(p -> p.getName().equals("pending") && Boolean.TRUE.equals(stand.getValue(p)));
    }
}
