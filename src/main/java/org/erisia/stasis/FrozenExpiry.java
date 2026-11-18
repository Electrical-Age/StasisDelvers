package org.erisia.stasis;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;

/**
 * Dropped items and projectiles frozen in stopped land still go in the end (Baughn, msg 1572230687669620831; ErisiAgent
 * 1572230749514637529: ~270 of Occultism's dragon familiar's thrown swords hung frozen in the overworld for good, as
 * they only discard themselves after 100 ticks of their own).
 * <ul>
 *   <li>An item: after 20 times what was left of its lifespan, counted in ticks it spent frozen (vanilla's 6000 ticks
 *       is 100 minutes frozen). One that never despawns (age -32768, as /give's or a creative drop's) stays.</li>
 *   <li>A projectile: {@link #PROJECTILE} ticks of game time after it was first seen frozen, 20 times the thrown sword's
 *       own life. A trident stays (a player's, and vanilla never despawns those either).</li>
 * </ul>
 * An item's count is of ticks it spent frozen, in its saved data, so it carries over restarts and unloads; it doesn't
 * go while nobody is near. A projectile's is game time, checked as it ticks and when its chunk loads (join): chunks
 * beyond simulation distance hold their entities without ticking them, so a count of ticks never ran out there
 * (ErisiAgent 1572597379624992830: 263 swords left, in chunks loaded only for view).
 */
public final class FrozenExpiry {
    private FrozenExpiry() {
    }

    public static final int ITEM_FACTOR = 20;
    public static final int PROJECTILE = 20 * 100;
    static final String KEY = "stasisdelvers:frozen_ticks", SINCE = "stasisdelvers:frozen_since";

    /** StasisEvents.entityTick (server), each tick it's frozen. */
    static void frozenTick(Entity e) {
        int limit;
        if (e instanceof ItemEntity item) {
            if (item.getAge() == -32768) return;
            limit = ITEM_FACTOR * Math.max(0, item.lifespan - item.getAge());   // (lifespan: NeoForge's, from the stack)
        } else {
            if (expired(e)) e.discard();
            return;
        }
        var tag = e.getPersistentData();
        int n = tag.getIntOr(KEY, 0) + 1;
        if (n >= limit) e.discard();
        else tag.putInt(KEY, n);
    }

    static boolean timesOut(Entity e) {
        return e instanceof Projectile && !(e instanceof ThrownTrident);
    }

    /**
     * A frozen projectile: stamps when it was first seen frozen (one counted in ticks by an earlier version is taken as
     * frozen that long ago), and says whether its time is up. False for anything else.
     */
    static boolean expired(Entity e) {
        if (!timesOut(e)) return false;
        long now = e.level().getGameTime();
        var tag = e.getPersistentData();
        long since = tag.getLongOr(SINCE, Long.MIN_VALUE);
        if (since == Long.MIN_VALUE) {
            since = now - tag.getIntOr(KEY, 0);
            tag.putLong(SINCE, since);
            tag.remove(KEY);
        }
        return now - since >= PROJECTILE;
    }

    /** EntityJoinLevelEvent (server): a frozen projectile whose time ran out while it sat unticked doesn't come back. */
    static void join(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !timesOut(e.getEntity()) || !Stasis.isFrozen(e.getEntity())) return;
        if (expired(e.getEntity())) e.setCanceled(true);
    }

    /** Frozen ticks counted so far (tests): an item's count, a projectile's game time since it was first seen frozen. */
    public static int count(Entity e) {
        var tag = e.getPersistentData();
        long since = tag.getLongOr(SINCE, Long.MIN_VALUE);
        return since == Long.MIN_VALUE ? tag.getIntOr(KEY, 0) : (int) (e.level().getGameTime() - since);
    }
}
