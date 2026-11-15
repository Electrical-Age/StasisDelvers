package org.erisia.stasis;

import net.minecraft.server.level.ServerLevel;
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

    /** The player's gloves: the off hand, else the Curios hands slot; EMPTY if none. */
    static ItemStack gloves(ServerPlayer p) {
        ItemStack off = p.getOffhandItem();
        if (off.getItem() instanceof GripGlovesItem) return off;
        return CuriosCompat.gloves(p);
    }

    /** Is this entity held running by its rider's gloves? (Stasis.isFrozen: asked only once the entity would be frozen.) */
    static boolean holds(Entity e) {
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
            double supply = 0;
            for (Suits.Cell c : carried) supply += Math.max(0, Math.min(c.discharge(), c.energy()));
            double take = Math.min(want, supply);
            if (take > 1e-6) {
                Suits.takeCarried(carried, take);
                e += take;
            }
        }
        Entity v = p.getVehicle();
        if (v != null && !(v instanceof net.minecraft.world.entity.player.Player) && v.getFirstPassenger() == p
            && v.level() instanceof ServerLevel level && wouldFreeze(level, v) && e > 0 && Suits.protectsWithoutDraw(p))
            e -= (v instanceof LivingEntity ? GripGlovesItem.LIVING_W : GripGlovesItem.THING_W) * Math.max(1, factor);
        item.setEnergy(g, e);
    }

    /** Stasis.isFrozen without the gloves' own exception: would this mount stand still without them? */
    static boolean wouldFreeze(ServerLevel level, Entity v) {
        if (!Stasis.stops(level) || v.typeHolder().is(Stasis.UNBOUND) || Possession.running(v) || PossessedStatue.running(v)) return false;
        if (Stasis.isRunning(level, v.blockPosition()) || Launches.easing(v, level.getGameTime())) return false;
        return !QuernVehicles.carried(level, v);
    }
}
