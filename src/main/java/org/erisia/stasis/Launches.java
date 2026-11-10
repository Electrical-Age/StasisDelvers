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

    /**
     * The client's own start of each launch it has seen: its game clock can differ from the server's by a few ticks,
     * and the attachment arrives just after the entity, so it counts the ease from when it first saw the launch
     * (AdventurAgent 2026-11-10: with the server's tick, thrown things ran at 1x on the client and snapped back).
     */
    private static final java.util.Map<Entity, Long> CLIENT_START = new java.util.WeakHashMap<>();

    /** Ticks since the launch on this side, or -1 if the entity has none. */
    static long age(Entity en, long now) {
        if (!en.hasData(StasisRegistry.LAUNCH.get())) return -1;
        Launch l = en.getData(StasisRegistry.LAUNCH.get());
        if (l.tick() == Long.MIN_VALUE) return -1;
        if (!en.level().isClientSide()) return now - l.tick();
        Long start = CLIENT_START.get(en);
        if (start == null) {
            if (CLIENT_START.size() > 4096) CLIENT_START.clear();
            CLIENT_START.put(en, start = now);
        }
        return now - start;
    }

    /** Is the entity still easing out of a launch (so not frozen yet, even in stopped land)? */
    public static boolean easing(Entity en, long now) {
        long age = age(en, now);
        return age >= 0 && age < EASE;
    }

    /**
     * While easing where the place runs slower than the thrower did: does the entity tick now? The rate goes linearly
     * from the thrower's to the place's over EASE ticks, and the entity ticks whenever the running sum of those rates
     * passes a whole number: the same ticks on both sides, counted from each side's start (.8, .6, .4, .2, 0 into
     * stopped land: ticks 1 and 3). Never at age 0, so it doesn't matter whether a side's first chance is in the tick
     * it was thrown or the next, nor whether the client saw it a tick late. Null when the launch doesn't apply (over,
     * or the place is as fast).
     */
    public static Boolean ticksNow(Entity en, double place, long now) {
        long age = age(en, now);
        if (age < 0 || age >= EASE) return null;
        double from = en.getData(StasisRegistry.LAUNCH.get()).rate();
        if (from <= place) return null;
        double before = 0, sum = 0;
        for (int i = 0; i <= age; i++) {
            before = sum;
            sum += from + (place - from) * (i + 1) / (double) EASE;
        }
        return Math.floor(sum + 1e-9) > Math.floor(before + 1e-9);
    }
}
