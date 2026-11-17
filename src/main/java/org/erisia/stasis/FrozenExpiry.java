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
 *   <li>A projectile: after {@link #PROJECTILE} ticks frozen, 20 times the thrown sword's own life. A trident stays
 *       (a player's, and vanilla never despawns those either).</li>
 * </ul>
 * The count is in the entity's saved data, so it carries over restarts and unloads; only frozen, loaded ticks count.
 */
public final class FrozenExpiry {
    private FrozenExpiry() {
    }

    public static final int ITEM_FACTOR = 20;
    public static final int PROJECTILE = 20 * 100;
    static final String KEY = "stasisdelvers:frozen_ticks";

    /** StasisEvents.entityTick (server), each tick it's frozen. */
    static void frozenTick(Entity e) {
        int limit;
        if (e instanceof ItemEntity item) {
            if (item.getAge() == -32768) return;
            limit = ITEM_FACTOR * Math.max(0, item.lifespan - item.getAge());   // (lifespan: NeoForge's, from the stack)
        } else if (e instanceof Projectile && !(e instanceof ThrownTrident)) {
            limit = PROJECTILE;
        } else return;
        var tag = e.getPersistentData();
        int n = tag.getIntOr(KEY, 0) + 1;
        if (n >= limit) e.discard();
        else tag.putInt(KEY, n);
    }

    /** Frozen ticks counted so far (tests). */
    public static int count(Entity e) {
        return e.getPersistentData().getIntOr(KEY, 0);
    }
}
