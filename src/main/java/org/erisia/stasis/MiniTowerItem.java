package org.erisia.stasis;

import mods.eln.quadbike.QuadBike;
import mods.eln.quadbike.VehicleModule;
import net.minecraft.core.BlockPos;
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
 * The mini tower (Baughn 2026-12-30, Discord 1587829371153027164): a module for EA's quad bike, cables laid round it. Parked in
 * stopped or slow land it puts up a small field, 5 blocks out and 2 up and down; on the move it only keeps the bike itself
 * running, with no need of Grip Gloves (its riders need suits as ever). Both take electricity from the bike's engine:
 * without fuel, or switched off, the bike stands still with the land.
 * <p>
 * Its state is the module's data on the bike: where it parked (x, y, z), for how long, and its field's id and level. The
 * field isn't bound to the bike (FieldData.bind): it never moves, and goes as soon as the bike has.
 */
public class MiniTowerItem extends Item implements VehicleModule {
    /** The field: its reach up and down, how much further it goes along the ground, and its centre's height over the wheels (the ground under them stays stopped). */
    public static final double RADIUS = 2, STRETCH = 2.5, HEIGHT = 1;
    /** Its draw with the field up, and holding the bike without one (as a Grip Glove's THING_W; times the weather's factor). */
    public static final double FIELD_W = 100, HOLD_W = 20;
    /** How long it stands before the field comes up (ticks), and how far it may shift before that counts as moving (blocks). */
    public static final int SETTLE = 60;
    static final double SHIFT = 0.5;

    public MiniTowerItem(Properties p) {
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

    /** Does a mini tower keep this entity running in stopped land: a quad bike with one switched on, whose engine can run? Its draw is taken in its tick. */
    static boolean holds(Entity e) {
        return e instanceof QuadBike q && q.module(Place.FRAME).getItem() instanceof MiniTowerItem && q.switchedOn(Place.FRAME) && q.hasUsableFuel();
    }

    @Override
    public double watts(QuadBike bike, ItemStack self, CompoundTag data) {
        if (!(bike.level() instanceof ServerLevel level) || !bike.switchedOn(Place.FRAME)) return 0;
        if (settled(bike, data) && wanted(level, bike, data)) return FIELD_W;
        return Stasis.isRunning(level, bike.blockPosition()) ? 0 : HOLD_W * Freezing.holdDrain(level, bike);
    }

    @Override
    public boolean tick(QuadBike bike, ItemStack self, CompoundTag data, boolean powered) {
        if (!(bike.level() instanceof ServerLevel level)) return false;
        if (away(bike, data)) {
            takeDown(level, data);
            data.putDouble("x", bike.getX());
            data.putDouble("y", bike.getY());
            data.putDouble("z", bike.getZ());
            data.putInt("stood", 0);
        } else if (bike.parked() && !settled(bike, data)) data.putInt("stood", data.getIntOr("stood", 0) + 1);
        boolean up = powered && bike.switchedOn(Place.FRAME) && bike.hasUsableFuel() && settled(bike, data) && wanted(level, bike, data);
        if (!up) takeDown(level, data);
        else if (field(level, data) == null) {
            FieldData fd = FieldData.get(level);
            Field f = fd.add(level, data.getDoubleOr("x", 0), data.getDoubleOr("y", 0) + HEIGHT, data.getDoubleOr("z", 0), RADIUS, false, StasisConfig.towerFieldRate());
            fd.update(level, f.id(), x -> x.withStretch(new Field.Stretch(STRETCH, STRETCH, STRETCH, STRETCH)));
            data.putInt("field", f.id());
            data.putString("level", level.dimension().identifier().toString());
        }
        return up;
    }

    @Override
    public void removed(QuadBike bike, ItemStack self, CompoundTag data) {
        if (bike.level() instanceof ServerLevel level) takeDown(level, data);
    }

    @Override
    public @Nullable Component status(QuadBike bike, ItemStack self, CompoundTag data) {
        if (!(bike.level() instanceof ServerLevel level)) return null;
        String s = !bike.switchedOn(Place.FRAME) ? "off"
            : !bike.hasUsableFuel() ? "no_power"
            : field(level, data) != null ? "field"
            : inRift(level, bike) ? "rift"
            : !wanted(level, bike, data) ? "running"
            : bike.parked() ? "settling" : "holding";
        return Component.translatable("message.stasisdelvers.mini_tower." + s);
    }

    /** Has the bike moved off from where it last stood (or never stood yet)? */
    private static boolean away(QuadBike bike, CompoundTag data) {
        return !data.contains("x") || bike.position().distanceToSqr(data.getDoubleOr("x", 0), data.getDoubleOr("y", 0), data.getDoubleOr("z", 0)) > SHIFT * SHIFT;
    }

    private static boolean settled(QuadBike bike, CompoundTag data) {
        return data.getIntOr("stood", 0) >= SETTLE && !away(bike, data);
    }

    /** Would time run slower here than its field without it (as QuernCore.wanted), and can a field work here at all? */
    private static boolean wanted(ServerLevel level, QuadBike bike, CompoundTag data) {
        BlockPos p = bike.blockPosition();
        Field f = field(level, data);
        return Stasis.rateAtSteadyWithout(level, p.getX(), p.getY(), p.getZ(), f == null ? Stasis.NO_FIELD : f.id()) < StasisConfig.towerFieldRate() && !inRift(level, bike);
    }

    /** In a rift, where no field holds. */
    private static boolean inRift(ServerLevel level, QuadBike bike) {
        return StaticDeeps.inRift(level, bike.getBlockX(), bike.getBlockY(), bike.getBlockZ());
    }

    /** Its field, or null. (Checked to be its own: a bike saved with another level's id, or a later one than the level's fields after a crash, mustn't take a stranger's.) */
    static @Nullable Field field(ServerLevel level, CompoundTag data) {
        int id = data.getIntOr("field", Stasis.NO_FIELD);
        if (id == Stasis.NO_FIELD || !data.getStringOr("level", "").equals(level.dimension().identifier().toString())) return null;
        return FieldData.get(level).get(id).filter(f -> f.radius() == RADIUS && f.x() == data.getDoubleOr("x", 0) && f.z() == data.getDoubleOr("z", 0)).orElse(null);
    }

    private static void takeDown(ServerLevel level, CompoundTag data) {
        Field f = field(level, data);
        data.remove("field");
        if (f != null) FieldData.get(level).remove(level, f.id());
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, java.util.function.Consumer<Component> out, TooltipFlag flag) {
        out.accept(Component.translatable("item.stasisdelvers.mini_tower.tooltip").withStyle(net.minecraft.ChatFormatting.GRAY));
        out.accept(Component.translatable("item.stasisdelvers.mini_tower.tooltip2").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
