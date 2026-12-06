package org.erisia.stasis;

import net.minecraft.network.protocol.game.ClientboundTickingStatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.TickRateManager;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Players in a slow field run slow, and in an acceleration field fast, up to FAST_CAP (unless they wear a whole time
 * suit: Baughn 2026-10-17; or a chronal anchor in a fast field: λ-Nero): their client is sent the field's tick rate (vanilla's ticking-state packet, 20 x
 * rate), so movement, animations, mining and eating all slow down together on their screen, and the server counts the
 * player's own countdowns (mining progress, item use, attack cooldown) only in the ticks that rate runs in (miningClock
 * and attackClock here, LivingEntityMixin), so it agrees with the client. Folded in from ErisiAgent's tickzone
 * 0.2.0 "client" mode.
 * <p>
 * A freeze (Freezing.rate) is a slow field of the player's own: the slower of it and the field wins.
 * The player's rate is Stasis.rateAt at their feet block (the whole-block rule Freezing uses). Stopped land counts as
 * full speed: suited players there act at 20 TPS as before (Freezing, Mining Fatigue), so walking from a slow field into
 * stopped land speeds a suited player back up. Re-sent every second while slow, because vanilla broadcasts the global
 * state to everyone on any /tick change (and on respawn); the global state goes back once on leaving.
 */
public final class PlayerRates {
    private PlayerRates() {
    }

    private record Sent(float rate, boolean frozen) {
    }

    private static final Map<UUID, Sent> SENT = new HashMap<>();
    private static int counter;

    /** The fastest a player runs in an acceleration field (λ-Nero: cap players at 3x; blocks and mobs get the full rate). */
    public static final double FAST_CAP = 3.0;

    /**
     * The player's tick rate: their field's rate (0, 1] in a slow field, up to FAST_CAP in an acceleration field
     * (Stasis.speedAt), 1 elsewhere (stopped land too). A whole time suit or a chronal anchor keeps its wearer at 1x in
     * an acceleration field (λ-Nero); in a slow field, so does any suit that works in stopped land (Nero 2026-11-08: one
     * charged chest piece); a thawing player stays at their freeze's rate until it's gone (Argon).
     */
    public static double rate(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level)) return 1.0;
        if (Exempt.is(p)) return 1.0;   // (/stasis exempt: the mechanic leaves them alone)
        // freezing is a slow field of the player's own (λ-Nero), the slower of the two wins
        double freeze = Freezing.rate(p);
        if (fullSuit(p)) return freeze;   // (Baughn: the suit keeps its wearer at full speed in a slow field)
        if (p.getVehicle() instanceof QuernVehicle) return freeze;   // (λ-Nero 2026-11-09: a quern boat's rider sails at full speed in its field)
        if (org.erisia.stasis.compat.trainmod.Trains.carries(p)) return freeze;   // (a field wagon's train runs its own time: Baughn)
        double r = Stasis.rateAt(level, p.blockPosition());
        if (r >= 1.0 && freeze >= 1.0 && !anchored(p)) {
            double s = Stasis.speedAt(level, p.blockPosition());
            if (s > 1.0) return Math.min(FAST_CAP, s);
        }
        // a suit that would keep its wearer going in stopped land (a charged chest piece, or a rift pendant, every worn
        // piece charged) keeps them at full speed in a slow field too, drawing nothing there (Nero 2026-11-08: the chest
        // piece was enough in stopped land but a slow field wanted the whole suit)
        if (r < 1.0 && Suits.protectsWithoutDraw(p)) return freeze;
        return Math.min(freeze, r <= 0.0 || r >= 1.0 ? 1.0 : r);
    }

    /** A chronal anchor worn (Curios charm slot) or held in the off hand. */
    static boolean anchored(ServerPlayer p) {
        return p.getOffhandItem().is(StasisRegistry.CHRONAL_ANCHOR.get()) || CuriosCompat.anchor(p);
    }

    /** How many of the player's own ticks this game tick holds: 0 or 1 at a slow rate, more when fast. */
    public static int ticksThisTurn(ServerPlayer p) {
        double r = rate(p);
        if (r > 1.0) return Stasis.ticksThisTurn(r, p.level().getGameTime());
        return r >= 1.0 || Stasis.runs(r, p.level().getGameTime()) ? 1 : 0;
    }

    /** A whole time suit worn (any charge: inside a field it draws nothing). */
    static boolean fullSuit(ServerPlayer p) {
        for (var slot : Suits.ARMOR) if (!(p.getItemBySlot(slot).getItem() instanceof TimeSuit)) return false;
        return true;
    }

    /** Does the player's own clock run in this game tick? */
    public static boolean ticksNow(ServerPlayer p) {
        double r = rate(p);
        return r >= 1.0 || Stasis.runs(r, p.level().getGameTime());
    }

    /**
     * Block breaking is checked against ServerPlayerGameMode.gameTicks, which ServerPlayer.tick advances first thing.
     * In a tick the player's rate skips, take that tick back beforehand, so the destroy clock (and the crack stage it
     * sends) counts only the ticks the player's slowed client mines in (tickzone's fix). This is EntityTickEvent.Pre at
     * LOWEST, not PlayerTickEvent.Pre: ServerPlayer.tick runs from the level's entity tick (right after this event),
     * while PlayerTickEvent fires later, from the connection tick; and when a frozen player's tick is cancelled
     * (StasisEvents.entityTick) this doesn't run, so the clock never drifts.
     */
    static void miningClock(EntityTickEvent.Pre e) {
        if (e.getEntity() instanceof ServerPlayer p && ticksThisTurn(p) == 0) p.gameMode.gameTicks--;   // (fast: the break-speed attribute)
    }

    /** Player.tick adds one to the attack cooldown after this event: no net tick in a skipped one. */
    static void attackClock(PlayerTickEvent.Pre e) {
        if (e.getEntity() instanceof ServerPlayer p && ticksThisTurn(p) == 0) p.attackStrengthTicker--;   // (fast: the attack-speed attribute)
    }

    static void tick(ServerTickEvent.Post e) {
        tick(e.getServer());
    }

    static void tick(MinecraftServer server) {
        boolean refresh = ++counter % 20 == 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) update(server, p, refresh);
    }

    /** Send the player their rate if it changed (or, while slow, on every refresh). Public for tests. */
    public static void update(MinecraftServer server, ServerPlayer p, boolean refresh) {
        TickRateManager global = server.tickRateManager();
        double r = rate(p);
        fast(p, r);
        // (a fast player's client stays at 20 TPS: vanilla never ticks a client faster than that, and the speed comes
        // from attributes, fast() below)
        if (r > 1.0) r = 1.0;
        Sent want = new Sent(r >= 1.0 ? global.tickrate() : (float) Math.max(1.0, global.tickrate() * r), global.isFrozen());
        Sent had = SENT.get(p.getUUID());
        if (had == null && r >= 1.0) return;   // never slowed: vanilla's state is what the client has
        if (want.equals(had) && !(refresh && r < 1.0)) return;
        if (r >= 1.0) SENT.remove(p.getUUID());
        else SENT.put(p.getUUID(), want);
        if (p.connection != null) p.connection.send(new ClientboundTickingStatePacket(want.rate(), want.frozen()));
    }

    static final net.minecraft.resources.Identifier FAST = net.minecraft.resources.Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "accelerated");

    /**
     * A player in an acceleration field moves, mines and swings r times as fast (attribute modifiers, r - 1 on top):
     * the client can't run faster than 20 TPS (vanilla clamps it), and attributes keep client and server in step.
     * Eating and drinking count r times on the server (LivingEntityMixin). Removed at 1x.
     */
    static void fast(ServerPlayer p, double r) {
        double extra = r > 1.0 ? r - 1.0 : 0;
        for (var attr : java.util.List.of(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,
            net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_BREAK_SPEED, net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED)) {
            var inst = p.getAttribute(attr);
            if (inst == null) continue;
            var have = inst.getModifier(FAST);
            if (extra == 0) {
                if (have != null) inst.removeModifier(FAST);
            } else if (have == null || have.amount() != extra)
                inst.addOrUpdateTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(FAST, extra,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    /** For tests: the tick rate last sent to this player, or 0 if they have the server's. */
    public static float sent(ServerPlayer p) {
        Sent s = SENT.get(p.getUUID());
        return s == null ? 0f : s.rate();
    }

    static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        SENT.remove(e.getEntity().getUUID());
    }
}
