package org.erisia.stasis;

import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.VehicleModule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jspecify.annotations.Nullable;

/**
 * The stasis rig (Baughn 2026-12-30, Discord 1587829371153027164): a module for EA's quad bike, cables laid round it. Parked in
 * stopped or slow land it puts up a small field, 5 blocks out and 2 up and down; on the move it only keeps the bike itself
 * running, with no need of Grip Gloves (its riders need suits as ever). Both take electricity from the bike's engine:
 * without fuel, or switched off, the bike stands still with the land.
 * <p>
 * Its state is the module's data on the bike: where it parked (x, y, z) and for how long. Its field is leased to the bike
 * (FieldData.lease), so it is gone soon after the bike stops ticking, for whatever reason. It isn't bound to the bike
 * (FieldData.bind): it never moves, and goes as soon as the bike has.
 */
public class StasisRigItem extends Item implements VehicleModule {
    /** The field: its reach up and down, how much further it goes along the ground, and its centre's height over the bottom of the block the wheels are in (so the ground under that stays stopped, and who stands beside the bike is in it on a path or a slab too). */
    public static final double RADIUS = 2, STRETCH = 2.5, HEIGHT = 1;
    /** The field with a trailer hitched to the bike: it covers a full load too, at any angle to the bike and on raised legs. Its reach up and down (its lowest layer is the same), along the ground, and how far from the bike to the trailer its middle is. */
    public static final double TRAILER_RADIUS = 4, TRAILER_REACH = 7.5, TRAILER_BACK = 0.3;
    /** Its draw with that up. */
    public static final double TRAILER_FIELD_W = 250;
    /** Its draw with the field up, and holding the bike without one (as a Grip Glove's THING_W; times the weather's factor). */
    public static final double FIELD_W = 100, HOLD_W = 20;
    /** How far it may shift before that counts as moving (blocks). */
    static final double SHIFT = 0.5;
    /** How long its field outlives its last tick (the bike's: they are rarer in slow time). */
    static final int LEASE = 100;
    /** With less fuel left than this (s), those in the field are warned, every WARN_EVERY ticks. */
    static final float LOW_FUEL_S = 60;
    static final int WARN_EVERY = 100;

    public StasisRigItem(Properties p) {
        super(p);
    }

    @Override
    public Place place() {
        return Place.FRAME;
    }

    @Override
    public boolean switchable() {
        return true;
    }

    /** Does a stasis rig keep this entity running in stopped land: a quad bike with one switched on, whose engine can run? Its draw is taken in its tick. */
    static boolean holds(Entity e) {
        return e instanceof QuadBike q && q.module(Place.FRAME).getItem() instanceof StasisRigItem && q.switchedOn(Place.FRAME) && q.hasUsableFuel();
    }

    @Override
    public double watts(QuadBike bike, ItemStack self, CompoundTag data) {
        if (!(bike.level() instanceof ServerLevel level) || !bike.switchedOn(Place.FRAME)) return 0;
        if (settled(bike, data) && wanted(level, bike)) return bike.trailer() != null ? TRAILER_FIELD_W : FIELD_W;
        // (rateAt, with eddies: the rate that would freeze it, Stasis.frozenByPlace)
        return Stasis.isRunning(level, bike.blockPosition()) ? 0 : HOLD_W * Freezing.holdDrain(level, bike);
    }

    @Override
    public boolean tick(QuadBike bike, ItemStack self, CompoundTag data, boolean powered) {
        if (!(bike.level() instanceof ServerLevel level)) return false;
        if (away(bike, data)) {
            takeDown(level, bike);
            here(bike, data);
            data.putInt("stood", 0);
        } else if (bike.parked() && !settled(bike, data)) {
            int stood = data.getIntOr("stood", 0);
            if (stood == 0) here(bike, data);   // (where it came to rest, not where it last counted as moving)
            data.putInt("stood", stood + 1);
        }
        boolean up = powered && bike.switchedOn(Place.FRAME) && bike.hasUsableFuel() && settled(bike, data) && wanted(level, bike);
        if (up) {
            boolean load = bike.trailer() != null;
            double x = data.getDoubleOr("x", 0), z = data.getDoubleOr("z", 0), r = load ? TRAILER_RADIUS : RADIUS, s = load ? TRAILER_REACH / r : STRETCH;
            if (load) {
                x += TRAILER_BACK * (bike.trailer().getX() - x);
                z += TRAILER_BACK * (bike.trailer().getZ() - z);
            }
            Field f = FieldData.get(level).leased(bike.getUUID());
            if (f != null && (f.radius() != r || Math.hypot(f.x() - x, f.z() - z) > SHIFT)) takeDown(level, bike);   // (a trailer hitched up, or let go)
            FieldData.get(level).lease(level, bike.getUUID(), LEASE, x, Math.floor(data.getDoubleOr("y", 0)) + r - RADIUS + HEIGHT, z,
                r, new Field.Stretch(s, s, s, s), StasisConfig.towerFieldRate());
            f = FieldData.get(level).leased(bike.getUUID());
            if (f != null && lowFuel(bike) && bike.tickCount % WARN_EVERY == 0) warn(level, f);
        } else takeDown(level, bike);
        return up;
    }

    @Override
    public void removed(QuadBike bike, ItemStack self, CompoundTag data) {
        if (bike.level() instanceof ServerLevel level) takeDown(level, bike);
    }

    @Override
    public @Nullable Component status(QuadBike bike, ItemStack self, CompoundTag data) {
        if (!(bike.level() instanceof ServerLevel level)) return null;
        String s = !bike.switchedOn(Place.FRAME) ? "off"
            : !bike.hasUsableFuel() ? "no_power"
            : FieldData.get(level).leased(bike.getUUID()) != null ? lowFuel(bike) ? "low_fuel" : "field"
            : inRift(level, bike) ? "rift"
            : !wanted(level, bike) ? "running"
            : bike.parked() ? "settling" : "holding";
        return Component.translatable("message.stasisdelvers.stasis_rig." + s);
    }

    private static void here(QuadBike bike, CompoundTag data) {
        data.putDouble("x", bike.getX());
        data.putDouble("y", bike.getY());
        data.putDouble("z", bike.getZ());
    }

    /** Has the bike moved off from where it last stood (or never stood yet)? Up or down into another block counts: its field is laid by that. */
    private static boolean away(QuadBike bike, CompoundTag data) {
        double y = data.getDoubleOr("y", Double.NaN);
        return Math.floor(y) != bike.getBlockY() || bike.position().distanceToSqr(data.getDoubleOr("x", 0), y, data.getDoubleOr("z", 0)) > SHIFT * SHIFT;
    }

    /** Has it stood long enough for its field? As long as it takes to freeze: or someone without a suit could cross the grey from stop to stop. */
    private static boolean settled(QuadBike bike, CompoundTag data) {
        return data.getIntOr("stood", 0) >= StasisConfig.freezeTicks() && !away(bike, data);
    }

    /** Would time run slower here than its field without it (as QuernCore.wanted), and can a field work here at all? */
    private static boolean wanted(ServerLevel level, QuadBike bike) {
        Field f = FieldData.get(level).leased(bike.getUUID());
        return Stasis.rateAtSteadyWithout(level, bike.getBlockX(), bike.getBlockY(), bike.getBlockZ(), f == null ? Stasis.NO_FIELD : f.id()) < StasisConfig.towerFieldRate()
            && !inRift(level, bike);
    }

    /** In a rift, where no field holds. */
    private static boolean inRift(ServerLevel level, QuadBike bike) {
        return StaticDeeps.inRift(level, bike.getBlockX(), bike.getBlockY(), bike.getBlockZ());
    }

    /** The field goes, without a grace period (FieldData.endLease): the switch, driving off or dumping the fuel would give a new one every few seconds. */
    private static void takeDown(ServerLevel level, QuadBike bike) {
        FieldData.get(level).endLease(level, bike.getUUID());
    }

    /** Is the engine about to run dry? (0: it only just started, so how fast it burns isn't known yet.) */
    private static boolean lowFuel(QuadBike bike) {
        return bike.secondsLeft() > 0 && bike.secondsLeft() < LOW_FUEL_S;
    }

    /** Its field gives no grace period, so those in it are told in good time. */
    private static void warn(ServerLevel level, Field f) {
        for (var p : level.players()) if (f.containsBlock(p.getBlockX(), p.getBlockY(), p.getBlockZ()))
            p.sendOverlayMessage(Component.translatable("message.stasisdelvers.stasis_rig.warning").withStyle(net.minecraft.ChatFormatting.RED));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, java.util.function.Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.translatable("item.stasisdelvers.quad_bike_stasis_rig.tooltip").withStyle(net.minecraft.ChatFormatting.GRAY));
        out.accept(Component.translatable("item.stasisdelvers.quad_bike_stasis_rig.tooltip2").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
