package org.erisia.stasis;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Thrown things carry their thrower's time for a moment (Baughn 2026-11-10): an item a player drops or throws (Q or the
 * mouse), and a projectile a player shoots or throws, start at the player's rate (PlayerRates.rate: a suited player in
 * stopped land or a slow field runs at 1) and ease linearly to the place's rate over EASE ticks. A suited player's
 * arrow in stopped land flies on for a quarter second, slowing to a halt, instead of stopping at the bow. Only easing
 * down: where the place is as fast or faster, it has the place's rate from the start.
 */
public final class Launches {
    private Launches() {
    }

    /** A quarter second. */
    public static final int EASE = 5;

    public record Launch(long tick, float rate) {
        public static final Launch NONE = new Launch(Long.MIN_VALUE, 0f);
        public static final StreamCodec<RegistryFriendlyByteBuf, Launch> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, Launch::tick, ByteBufCodecs.FLOAT, Launch::rate, Launch::new);
    }

    /** EntityJoinLevelEvent (server): a freshly thrown item or projectile of a player's takes the player's rate. */
    static void join(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
        Entity en = e.getEntity();
        if (e.getLevel().isClientSide() || e.loadedFromDisk() || en.tickCount > 0) return;
        Entity owner = en instanceof net.minecraft.world.entity.item.ItemEntity item ? item.getOwner()
            : en instanceof net.minecraft.world.entity.projectile.Projectile pr ? pr.getOwner() : null;
        if (!(owner instanceof ServerPlayer p)) return;
        double rate = PlayerRates.rate(p);
        if (rate > Stasis.rateAt(en.level(), en.blockPosition())) en.setData(StasisRegistry.LAUNCH.get(), new Launch(e.getLevel().getGameTime(), (float) rate));
    }

    /** The entity's rate where the place's is {@code place}: eased from its thrower's while the launch lasts. */
    public static double rate(Entity en, double place, long now) {
        if (!en.hasData(StasisRegistry.LAUNCH.get())) return place;
        Launch l = en.getData(StasisRegistry.LAUNCH.get());
        long age = now - l.tick();
        if (age < 0 || age >= EASE || l.rate() <= place) return place;
        return l.rate() + (place - l.rate()) * age / (double) EASE;
    }

    /** Is the entity still easing out of a launch (so not frozen yet, even in stopped land)? */
    public static boolean easing(Entity en, long now) {
        if (!en.hasData(StasisRegistry.LAUNCH.get())) return false;
        long age = now - en.getData(StasisRegistry.LAUNCH.get()).tick();
        return age >= 0 && age < EASE;
    }
}
