package org.erisia.stasis;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * Grip Gloves (todo #160): the one entity a suited, gloved player rides is not frozen in stopped land. Only that entity:
 * its other passengers stay frozen (and are carried), the land and the water stay stopped. Flying mounts are not
 * refused (Baughn: "if the player gets stranded, that's their own business").
 */
public final class Grip {
    private Grip() {}

    /**
     * The player's gloves: the first pair with charge, in the off hand, the main hand or the Curios hands slots; else the
     * first pair found (to be topped up); EMPTY if none. (AdventurAgent 2026-11-22: an empty pair in the off hand stopped
     * the mount while full pairs were worn in Curios; the first pair found was the one asked.)
     */
    static ItemStack gloves(ServerPlayer p) {
        ItemStack first = ItemStack.EMPTY;
        for (ItemStack s : new ItemStack[]{p.getOffhandItem(), p.getMainHandItem()}) {
            if (!(s.getItem() instanceof GripGlovesItem g)) continue;
            if (g.getEnergy(s) > 0) return s;
            if (first.isEmpty()) first = s;
        }
        ItemStack worn = CuriosCompat.gloves(p, s -> ((GripGlovesItem) s.getItem()).getEnergy(s) > 0);
        if (!worn.isEmpty()) return worn;
        return first.isEmpty() ? CuriosCompat.gloves(p, s -> true) : first;
    }

    /** Can gloves hold this mount at all? Not a train car: locomotives are too large for Grip Gloves, and only a field
     *  wagon holds a train (Baughn 2026-12-06, compat/trainmod/Trains). */
    public static boolean holdable(Entity e) {
        return !org.erisia.stasis.compat.trainmod.Trains.isCar(e);
    }

    /** Is this entity held running by its rider's gloves? (Stasis.isFrozen: asked only once the entity would be frozen.) */
    static boolean holds(Entity e) {
        if (!holdable(e)) return false;
        if (!e.isVehicle() || !(e.getFirstPassenger() instanceof ServerPlayer p) || p.isSpectator()) return false;
        ItemStack g = gloves(p);
        return !g.isEmpty() && ((GripGlovesItem) g.getItem()).getEnergy(g) > 0 && Suits.protectsWithoutDraw(p);
    }

    /**
     * Once a second (Freezing.tick's count), after Suits.tick (so the suit is fed first): the gloves top up from carried batteries and the
     * battery belt (Suits.carried), then pay for the second if they held a mount in stopped land: THING_W or LIVING_W
     * x the suit's drain factor. At zero the mount freezes where it is (holds); the rider's suit is a separate store.
     */
    static void tick(ServerPlayer p, int factor) {
        if (p.isSpectator()) return;
        ItemStack g = gloves(p);
        if (g.isEmpty()) return;
        GripGlovesItem item = (GripGlovesItem) g.getItem();
        double e = item.getEnergy(g);
        double want = Math.min(GripGlovesItem.STORE_J - e, GripGlovesItem.CHARGE_W);
        if (want > 1e-6) {
            var carried = Suits.carried(p);
            double take = Math.min(want, Suits.supply(carried));
            if (take > 1e-6) {
                Suits.takeCarried(carried, take);
                e += take;
            }
        }
        Entity v = p.getVehicle();
        if (v != null && !(v instanceof net.minecraft.world.entity.player.Player) && holdable(v) && v.getFirstPassenger() == p
            && Stasis.frozenUnheld(v) && e > 0 && Suits.protectsWithoutDraw(p))
            e -= (v instanceof LivingEntity ? GripGlovesItem.LIVING_W : GripGlovesItem.THING_W) * Math.max(1, factor);
        item.setEnergy(g, e);
    }

    /**
     * Does the server refuse a rider's client moving this vehicle to `to` (FrozenVehicleMoveMixin)? Only a frozen one
     * (Stasis.isFrozen: no gloves holding it), and only a real move: a rider's client sends its vehicle's position every
     * tick, and a frozen one's stays put, so those need no answer.
     */
    public static boolean refusesMove(Entity vehicle, net.minecraft.world.phys.Vec3 to) {
        return vehicle.position().distanceToSqr(to) > 1e-8 && Stasis.isFrozen(vehicle);
    }
}
