package org.erisia.stasis;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Players in stopped land without a working suit start to freeze: a warning that builds up over
 * {@link StasisConfig#freezeTicks} ticks (enough to put a suit on), walking slows, and at the end they become a
 * {@link Statue} holding their things and wake at their bed. Never right after login, respawn or a dimension change
 * (a grace period), and never in creative or spectator mode. Ticks are counted, not wall time, so lag can't skip the
 * warning.
 */
public final class Freezing {
    private Freezing() {
    }

    static final Identifier SLOW = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "freezing");

    /**
     * THE SWITCH, pending Baughn's answer (2026-10-19): in spreading mode a drifting deep stops time on running land
     * it passes over (Stasis.rateAt). true: an unsuited player caught in one gets the Delver hold (frozen in place, no
     * statue, released when the deep has passed, at most HOLD_TICKS), as the deep is passing weather. false: the
     * normal freeze to a statue, as in stilled land.
     */
    public static volatile boolean SPREAD_DEEP_HOLDS = true;

    /** The longest a deep holds a player (a deep crosses in a minute, 3 at worst: Baughn). */
    static final int HOLD_TICKS = 2400;

    private static final class State {
        int ticks;
        int counted;
        long graceUntil;
        /** Held by a deep until this game time (a full freeze in a drifting deep: no statue, Baughn). */
        long heldUntil;
        float sent;
        /** The hold is an unsuited player's in a deep over running spread land (SPREAD_DEEP_HOLDS): no suit messages. */
        boolean quietHold;
        /** The freeze's fractional ticks while a weak suit lets it creep in (a Delver suit or missing pieces in a deep). */
        double creep;
        /** The freeze's progress 0..1 (PlayerRates). */
        float progress;
        /** The suit's drain multiplier last tick (drainFactor; 1 outside stopped land), for the countdown. */
        int drain = 1;
        /** Freeze ticks gained per tick while a weak suit lets it creep in (0: no creep this tick), for the warning. */
        double creepRate;
        /** A working suit held out against a rift this tick (holdRift), and the seconds it had left: the warning and the
         *  death's advancement. */
        boolean overwhelmed, wasOverwhelmed;
        double holdLeft;
        /** The worn suit pieces out of charge last tick (bits head to feet), for the word when one runs flat. */
        int flat;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();

    private static State state(ServerPlayer p) {
        return STATES.computeIfAbsent(p.getUUID(), u -> new State());
    }

    /**
     * The suit's drain multiplier in stopped land: x3 in a static deep's outer zone, x2 in deep stillness (a drifting
     * deep, mist, storm mist), times 1 + each missing piece (in a deep) and 1 + each Static feeding on it. The drain and
     * the countdown both use it (the countdown divided by the base draw alone, so it read 2x to 48x too long exactly
     * where a statue is nearest: review of 2026-11-09).
     */
    /** The stopped-land weather at a place: the static zone (0 none, 1 outer, 2 rift), strata mist, a storm (1 mist,
     *  2 rift) and whether it counts as a deep (drain x2, the Delver hold). */
    record Hazard(int zone, boolean strataMist, int storm, boolean deep) {
    }

    /**
     * The hazard at pos, as a player there meets it (Freezing.tick; a field wagon's train pays the same: holdDrain).
     * In a deep (Deeps): suits drain twice as fast. An open lance gate holds its rift small and its disc is a door; a
     * return rift is a door home (Lance, spared): no statue there, nor the eye's touch (the outer zone's rules instead).
     * Strata weather (Pockets): a rift pocket is a rift; mist and its violet warning count as the static outer zone (x2
     * drain, and a Delver-only freeze ends as a statue: a mist spell lasts too long to hold someone). The worse of the
     * static zone and the pocket wins. Storms (stage 3): a storm rift is a rift, storm mist a drifting deep.
     */
    static Hazard hazard(ServerLevel level, net.minecraft.core.BlockPos pos, boolean stopped, boolean eddy, java.util.function.BooleanSupplier spared) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        int zone = stopped ? StaticDeeps.zone(level, x, y, z) : 0;
        if (zone == 2 && spared.getAsBoolean()) zone = 1;
        boolean strataMist = false;
        if (stopped && zone < 2) {
            Pockets.Weather w = Pockets.at(level, x, y, z);
            if (w != null && w.state() == Pockets.State.RIFT) zone = 2;
            else if (w != null && w.state() != Pockets.State.CLEAR && zone == 0) strataMist = true;
        }
        int storm = stopped && zone < 2 ? Storms.at(level, x, y, z) : 0;
        if (storm == 2) zone = 2;
        boolean deep = stopped && !eddy && (zone > 0 || strataMist || storm == 1 || Deeps.at(level, x, y, z) > Deeps.THRESHOLD);
        return new Hazard(zone, strataMist, storm, deep);
    }

    /** Mist, a deep, a rift or its outer zone, or a storm at pos (where a partial suit isn't enough). The land there must be stopped: not checked. */
    static boolean inDeepWeather(ServerLevel level, net.minecraft.core.BlockPos pos) {
        return hazard(level, pos, true, false, () -> false).deep();
    }

    /**
     * The factor on what holding this vehicle in stopped land draws: a train car, for its field wagon, or a quad bike, for
     * its mini tower (Baughn 2026-12-06: running through a hazard drains it faster, as a suit there drains: the static zone x3, a deep, mist or storm x2, each Static within reach adding the draw again). 1 where
     * time runs or it meets no hazard. Judged once a second (the hazard lookups are too dear for every car every tick).
     */
    public static int holdDrain(ServerLevel level, net.minecraft.world.entity.Entity vehicle) {
        long now = level.getGameTime();
        long[] d = HOLD_DRAIN.get(vehicle);
        if (d == null || now - d[1] >= 20 || now < d[1]) {
            d = new long[]{holdDrainUncached(level, vehicle), now};
            HOLD_DRAIN.put(vehicle, d);
        }
        return (int) d[0];
    }

    private static final java.util.Map<net.minecraft.world.entity.Entity, long[]> HOLD_DRAIN = new java.util.WeakHashMap<>();

    /** ... judged now. */
    public static int holdDrainUncached(ServerLevel level, net.minecraft.world.entity.Entity car) {
        var pos = car.blockPosition();
        boolean stopped = !Stasis.isRunning(level, pos);
        if (!stopped) return 1;
        Hazard hz = hazard(level, pos, true, Stasis.isRunningSteady(level, pos), () -> false);
        return drainFactor(hz.zone(), hz.deep(), 0, RiftStatic.feeding(level, car));
    }

    static int drainFactor(int zone, boolean deep, int missing, int statics) {
        return (zone == 1 ? 3 : deep ? 2 : 1) * (1 + missing) * (1 + statics);
    }

    /**
     * Seconds of suit charge left at the drain it had last tick (the countdown, bug reports). Before what rift capacitors
     * take of the surcharge: while they last it reads short, never long.
     */
    public static double suitSecondsLeft(ServerPlayer p) {
        State s = STATES.get(p.getUUID());
        return Suits.secondsLeft(p, s == null ? 1 : s.drain);
    }

    /** Can this player stand in stopped land? Creative/spectator, or a charged suit (Suits, T2b). */
    static boolean isProtected(ServerPlayer p) {
        return isProtected(p, 1);
    }

    static boolean isProtected(ServerPlayer p, double drawFactor) {
        return p.isCreative() || p.isSpectator() || Suits.protect(p, drawFactor);
    }

    /** ... with rift capacitors taking the weather's surcharge (Capacitors). */
    static boolean isProtected(ServerPlayer p, double drawFactor, boolean capacitors) {
        if (p.isCreative() || p.isSpectator()) return true;
        if (!Suits.protectsWithoutDraw(p)) return Suits.protect(p, drawFactor);   // (no working suit: spend no capacitor)
        return Suits.protect(p, capacitors ? Capacitors.drawFactor(p, drawFactor) : drawFactor);
    }

    /** The slowest a freeze makes a player (frozen solid, just before the statue or held by passing weather). */
    static final double SLOWEST = 0.1;

    /** The player's freeze as a slow field's rate: 1 - (1 - SLOWEST) x progress (1: not freezing). */
    public static double rate(ServerPlayer p) {
        State s = STATES.get(p.getUUID());
        return s == null ? 1.0 : 1.0 - (1.0 - SLOWEST) * s.progress;
    }

    static void tick(PlayerTickEvent.Post e) {
        if (e.getEntity() instanceof ServerPlayer p) tick(p);
    }

    /** One tick of a player's freezing (public for tests, whose mock players get no tick events). */
    public static void tick(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level)) return;
        // a lance gate's disc or a return rift first: stepping into one is a trip, not the eye's statue (Lance)
        if (Lance.step(p)) return;
        State s = state(p);
        if (Exempt.is(p)) {   // (the mechanic is off for this player, /stasis exempt: no freeze, no fatigue)
            s.ticks = 0;
            s.heldUntil = 0;
            s.progress = 0;
            AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(SLOW);
            if (s.sent != 0f) {
                s.sent = 0f;
                StasisNet.sendFreeze(p, 0f);
            }
            return;
        }
        s.counted++;
        Suits.tick(p);
        // (a field wagon's train carries its riders through stopped land: Baughn 2026-12-06, compat/trainmod)
        boolean stopped = p.isAlive() && !Stasis.isRunning(level, p.blockPosition()) && !org.erisia.stasis.compat.trainmod.Trains.carries(p);
        boolean grace = level.getGameTime() < s.graceUntil;
        boolean suited = false;
        // in an eddy (a pocket drifting through a weak field) an unsuited player is held, never made a statue: the
        // pocket moves on within seconds (Baughn)
        boolean eddy = stopped && Stasis.isRunningSteady(level, p.blockPosition());
        // in a deep (Deeps): suits drain twice as fast; a Delver suit only slows the freeze (a quarter rate), and a
        // full freeze there holds the player for a minute instead of making a statue (the deep is passing weather)
        Hazard hz = hazard(level, p.blockPosition(), stopped, eddy, () -> Lance.spares(level, p));
        int zone = hz.zone(), storm = hz.storm();
        boolean strataMist = hz.strataMist(), deep = hz.deep();
        // only a drifting deep stops this spot: running spread land (Baughn 2026-10-19), passing weather
        boolean spreadDeep = deep && zone == 0 && !strataMist && storm == 0 && Stasis.spreadRuns(level, p.getBlockX(), p.getBlockZ());
        // a hold lasts while the deep is over the player (Baughn: it crosses in a minute at worst), 2 min at most
        boolean held = level.getGameTime() < s.heldUntil && deep;
        if (s.heldUntil != 0 && !held) {   // the hold is over: start fresh
            s.heldUntil = 0;
            s.ticks = 0;
            s.quietHold = false;
        }
        // missing suit pieces (a chest piece is enough in the plain Grey: λ-Nero, Baughn): in a deep each one adds to the
        // drain and lets the freeze creep in a quarter faster
        int missing = deep && !p.isCreative() && !p.isSpectator() ? Math.min(3, Suits.missing(p)) : 0;
        // Static (rift fauna) feeds on suit charge: each one within reach adds the suit's own draw again (at most 3); a rift
        // capacitor takes the surcharge like the weather's. Only in stopped land: a field is safety (λ-Nero)
        int statics = stopped && !p.isCreative() && !p.isSpectator() ? RiftStatic.feeding(level, p) : 0;
        s.drain = stopped ? drainFactor(zone, deep, missing, statics) : 1;
        s.creepRate = 0;
        s.overwhelmed = false;
        // a worn piece running flat out in stopped land: said once in chat (ErisiAgent 1575808839553388637: helmet, legs
        // or boots ran flat with no word, and in a storm the rest of the suit no longer kept the freeze out)
        int flat = Suits.flat(p);
        if (stopped && !p.isCreative() && !p.isSpectator() && (flat & ~s.flat) != 0)
            for (int i = 0; i < 4; i++)
                if ((flat & ~s.flat & 1 << i) != 0) p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "Suit piece out of charge: " + Suits.piece(p, Suits.ARMOR[i]).getHoverName().getString()).withStyle(net.minecraft.ChatFormatting.RED));
        s.flat = flat;
        if (s.counted % 20 == 0) Grip.tick(p, s.drain);   // (Grip Gloves: top up after the suit, pay for a held mount)
        if (zone == 2 && !grace && !p.isCreative() && !p.isSpectator()) {
            // a rift: a working suit holds out for a few seconds, burning charge (nero 1575819813941420035: a rift spell
            // froze a full suit in 2.5 s with no idea why); without one, a statue in about 2.5 s
            if (!holdRift(p, s, missing)) s.ticks += 2;
            // touching the eye at the rift's heart (λ-Nero): a statue at once
            if (touchesCore(level, p)) {
                s.ticks = StasisConfig.freezeTicks;
                s.overwhelmed = false;   // (no hold, no Overwhelmed: the eye takes anyone)
            }
            if (StasisConfig.debugMessages && s.counted % 20 == 0) p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("(debug) rift"));
        } else if (held) {
            s.ticks = StasisConfig.freezeTicks - 1;
            suited = true;
        } else if (stopped && !grace && !(suited = isProtected(p, s.drain, true))) {
            s.ticks = eddy ? Math.min(s.ticks + 1, StasisConfig.freezeTicks - 1) : s.ticks + 1;
            // a drifting deep over running spread land holds an unsuited player instead (the switch above)
            if (spreadDeep && SPREAD_DEEP_HOLDS && s.ticks >= StasisConfig.freezeTicks - 1) {
                s.ticks = StasisConfig.freezeTicks - 1;
                s.heldUntil = level.getGameTime() + HOLD_TICKS;
                s.quietHold = true;
            }
        }
        else if (stopped && !grace && deep && !p.isCreative() && !p.isSpectator() && (Suits.delverOnly(p) || missing > 0)) {
            // the freeze creeps in: a quarter rate for a Delver suit, a quarter per missing piece (the worse wins); a
            // rift capacitor takes it (a raw shard half of it)
            double rate = Math.max(Suits.delverOnly(p) ? 0.25 : 0, missing / 4.0);
            double took = Capacitors.absorb(p, 1 / 20.0);
            if (took < 1) {
                s.creepRate = took > 0 ? rate / 2 : rate;
                creepIn(s, s.creepRate);
            }
            // a static deep is no passing weather: there the Delver suit's freeze ends as a statue, as anywhere
            if (zone == 1 || strataMist) {
                // (falls through to the statue check below)
            } else if (s.ticks >= StasisConfig.freezeTicks - 1) {
                s.heldUntil = level.getGameTime() + HOLD_TICKS;
                if (StasisConfig.debugMessages) p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("(debug) held by a deep while it passes"));
            }
        } else s.ticks = Math.max(0, s.ticks - 3);
        // a suited player digs slowly in stopped land (Mining Fatigue I; the EA mining drill ignores it: onBreakSpeed)
        if (stopped && suited && !p.isCreative() && !p.isSpectator() && Suits.missing(p) > 0) {   // (a full set: none, Baughn)
            var fatigue = p.getEffect(net.minecraft.world.effect.MobEffects.MINING_FATIGUE);
            if (fatigue == null || fatigue.getDuration() < 20)
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MINING_FATIGUE, 40, 0, true, true));
        }
        // (the rift's warning at once, not at the next whole second: the bar showed whatever was there before)
        boolean riftNow = s.overwhelmed && !s.wasOverwhelmed;
        s.wasOverwhelmed = s.overwhelmed;
        if (stopped && !grace && !p.isCreative() && !p.isSpectator() && (s.counted % 20 == 0 || riftNow) && !(held && s.quietHold)) {
            if (s.overwhelmed) {
                int t = (int) Math.ceil(s.holdLeft);
                p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Rift: suit overwhelmed. Get out! " + t + " s")
                    .withStyle(net.minecraft.ChatFormatting.RED));
            } else if (suited && s.creepRate > 0) {
                // a weak suit lets the freeze creep in (nero 1575808065721340005: a partial suit in a storm froze with
                // nothing on screen but the tint): why, and when it ends
                // (or sooner: the suit drains faster with pieces missing, and once it is empty the freeze takes freezeTicks)
                double secs = Math.min(Math.max(0, StasisConfig.freezeTicks - s.ticks) / s.creepRate / 20,
                    suitSecondsLeft(p) + StasisConfig.freezeTicks / 20.0);
                p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(creepWarning(Suits.delverOnly(p), Suits.weakPieces(p), zone == 1 || strataMist, secs))
                    .withStyle(net.minecraft.ChatFormatting.RED));
            } else if (suited) {
                double left = suitSecondsLeft(p);
                if (left < 120) p.sendOverlayMessage(net.minecraft.network.chat.Component.literal(
                    String.format("Suit charge: %d:%02d left", (int) left / 60, (int) left % 60))
                    .withStyle(left < 30 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GOLD));
            } else {
                String why = Suits.problem(p);
                p.sendOverlayMessage(net.minecraft.network.chat.Component.literal((why != null ? why + ". " : "") + "Freezing!")
                    .withStyle(net.minecraft.ChatFormatting.RED));
            }
        }
        // in grace in stopped land: a countdown, so the freeze isn't a surprise
        if (stopped && grace && !p.isCreative() && !p.isSpectator() && s.counted % 20 == 0 && !Suits.protectsWithoutDraw(p)) {
            long left = (s.graceUntil - level.getGameTime() + 19) / 20;
            p.sendOverlayMessage(net.minecraft.network.chat.Component.literal("Time stops here: " + left + " s to safety")
                .withStyle(net.minecraft.ChatFormatting.GOLD));
        }
        int max = StasisConfig.freezeTicks;
        float progress = Math.min(1f, s.ticks / (float) max);
        // the freeze is a slow field of the player's own (λ-Nero: "the same as being in a static slow field, in all
        // ways"): PlayerRates runs their client and their clocks at rateOf(progress); no walking-speed cut any more
        s.progress = progress;
        AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(SLOW);   // (from before: gone)
        if (Math.abs(progress - s.sent) >= 0.01f || (progress == 0f && s.sent != 0f)) {
            s.sent = progress;
            StasisNet.sendFreeze(p, progress);
        }
        if (s.ticks >= max) freeze(level, p, s);
    }

    /**
     * The warning while a weak suit lets the freeze creep in: a Delver suit, or missing or empty pieces; what it ends in
     * (a statue in a static deep or mist, else the hold of passing weather) and in how long (m:ss).
     */
    public static String creepWarning(boolean delverOnly, java.util.List<String> weak, boolean statue, double secs) {
        String why = weak.isEmpty() && delverOnly ? "A Delver suit can't keep this out" : "Suit: " + String.join(", ", weak);
        int t = (int) Math.ceil(secs);
        return String.format("%s. %s in %d:%02d", why, statue ? "Turning to a statue" : "Freezing stiff", t / 60, t % 60);
    }

    /** How long a full working suit holds out in a rift, in freezeTicks (8 s at 100); each missing piece takes a quarter,
     *  a Delver suit half; never shorter than no suit at all (freezeTicks / 2: 2 a tick). */
    static final double RIFT_HOLD = 1.6;
    /** A suit's draw in a rift, times its base draw (a rift capacitor takes the surcharge, as in a deep: Capacitors). */
    static final double RIFT_DRAIN = 8;

    /**
     * A working suit in a rift: the freeze comes on over RIFT_HOLD freeze times (scaled by the pieces worn), the suit paying
     * RIFT_DRAIN times its draw for it. False (nothing taken) if no working suit can pay.
     */
    static boolean holdRift(ServerPlayer p, State s, int missing) {
        double holdTicks = StasisConfig.freezeTicks * RIFT_HOLD * (4 - missing) / 4.0 * (Suits.delverOnly(p) ? 0.5 : 1);
        if (holdTicks <= StasisConfig.freezeTicks / 2.0) return false;   // (no better than none: then it costs nothing either)
        if (!isProtected(p, RIFT_DRAIN, true)) return false;
        double rate = StasisConfig.freezeTicks / holdTicks;
        creepIn(s, rate);
        s.overwhelmed = true;
        s.holdLeft = Math.max(0, StasisConfig.freezeTicks - s.ticks) / rate / 20;
        return true;
    }

    /** The freeze creeps in by `rate` freeze ticks this tick: the fraction carries over in s.creep, whole ticks go to
     *  s.ticks (a weak suit in a deep, a suit holding out in a rift: holdRift). */
    private static void creepIn(State s, double rate) {
        s.creep += rate;
        while (s.creep >= 1) {
            s.creep -= 1;
            s.ticks++;
        }
    }

    /** Suits.weakPieces and Suits.flat, for GameTests (Suits' other members are package-private). */
    public static java.util.List<String> weakPieces(ServerPlayer p) {
        return Suits.weakPieces(p);
    }

    public static int flatPieces(ServerPlayer p) {
        return Suits.flat(p);
    }

    /** The EA mining drill digs at full speed in stopped land: undo Mining Fatigue I's x0.3 there. */
    static void onBreakSpeed(net.neoforged.neoforge.event.entity.player.PlayerEvent.BreakSpeed e) {
        var p = e.getEntity();
        if (!(p.getMainHandItem().getItem() instanceof mods.eln.generic.IDescriptorItem di)
            || !(di.getEaDescriptor() instanceof mods.eln.item.electricalitem.ElectricalPickaxe)) return;
        var fatigue = p.getEffect(net.minecraft.world.effect.MobEffects.MINING_FATIGUE);
        if (fatigue != null && fatigue.getAmplifier() == 0 && !Stasis.isRunning(p.level(), p.blockPosition()))
            e.setNewSpeed(e.getNewSpeed() / 0.3f);
    }

    /** Is the player touching a rift core's eye (its tear, at the warped body's centre; any facing)? */
    static boolean touchesCore(ServerLevel level, ServerPlayer p) {
        int seed = Deeps.seed(level);
        if (seed == 0) return false;
        var box = p.getBoundingBox();
        for (StaticDeeps.Deep d : StaticDeeps.near((float) p.getX(), (float) p.getY(), (float) p.getZ(), 12, seed)) {
            float[] c = StaticDeeps.core(d);
            float w = StaticDeeps.eyeHalfWidth(StaticDeeps.effectiveRadius(seed, d));   // (a lanced rift's eye shrinks with it)
            if (box.intersects(c[0] - w, c[1] - w * 0.7, c[2] - w, c[0] + w, c[1] + w * 0.7, c[2] + w)) return true;
        }
        return false;
    }

    /** GameTests: freeze p where they stand, now. */
    public static void freezeForTest(ServerLevel level, ServerPlayer p) {
        p.connection.markClientLoaded();
        freeze(level, p, new State());
    }

    /** Leave a statue with the player's inventory and experience, and kill the player. */
    static void freeze(ServerLevel level, ServerPlayer p, State s) {
        var source = level.damageSources().source(StasisRegistry.FROZEN_IN_TIME);
        if (p.isInvulnerableTo(level, source)) return;      // e.g. still loading in: don't take the inventory
        // (judged on the gear worn at the freeze: after the statue took the armour, a charged rift pendant stood in for
        // the chest, so a full suit got It's Damp, lashtear 2026-11-27; without one, a partial suit never did)
        DeathAdvancements.freezing(level, p);   // (before the Static near it go)
        if (s.overwhelmed && Suits.missing(p) == 0) DeathAdvancements.award(p, "overwhelmed");   // (a whole working suit, outmatched)
        Statue statue = Statue.of(level, p);
        level.addFreshEntity(statue);
        s.ticks = 0;
        s.progress = 0;
        AttributeInstance speed = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(SLOW);
        StasisDelvers.LOG.info("{} froze in time at {} ({} stacks, {} xp in the statue)", p.getName().getString(),
            p.blockPosition().toShortString(), statue.items().size(), statue.xp());
        FaunaSpawner.froze(level, p);   // (the fauna near a fresh statue go: no camping it)
        Remains.FREEZING.put(p.getUUID(), statue);   // (what the death still drops, accessory slots, joins this statue)
        try {
            p.hurtServer(level, source, Float.MAX_VALUE);
        } finally {
            Remains.FREEZING.remove(p.getUUID());
        }
    }


    /**
     * No death loop (softlock audit 1): an unprotected player whose bed or anchor is in stopped land respawns at world
     * spawn instead (the spawn area runs), else they would freeze again and again at the bed.
     */
    static void respawnPosition(net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        e.setTeleportTransition(safeRespawn(p, e.getTeleportTransition()));
    }

    /**
     * The respawn rule as a function (respawnPosition, and HardMode's teleport out of the End): t, unless it lies in
     * stopped land and the player is unprotected, in which case SafeRespawn's chain (spawn, a working field, any field).
     */
    static net.minecraft.world.level.portal.TeleportTransition safeRespawn(ServerPlayer p, net.minecraft.world.level.portal.TeleportTransition t) {
        return SafeRespawn.choose(p, t);   // (bed, spawn, a working field, any field: Baughn's chain)
    }

    /** The players of a level who stand where time runs (before a field shrinks or goes: see graceIfStopped). */
    static java.util.List<ServerPlayer> running(ServerLevel level) {
        return level.players().stream().filter(p -> Stasis.isRunning(level, p.blockPosition())).toList();
    }

    /**
     * A field shrank or vanished at once (tower broken, mast cut, /stasis field remove|clear): players it left in
     * stopped land get the grace period, not just the 5 s freeze (softlock audit 4). A collapse is gradual and warned.
     */
    static void graceIfStopped(ServerLevel level, java.util.List<ServerPlayer> wereSafe) {
        graceIfStopped(level, wereSafe, "The field around you is gone: time stops here. Get to safety!");
    }

    static void graceIfStopped(ServerLevel level, java.util.List<ServerPlayer> wereSafe, String message) {
        graceIfStopped(level, wereSafe, message, false);
    }

    /** A field wagon let go of its train in stopped land (spent, or the train no longer readable): its riders get the grace period (compat/trainmod). */
    public static void trainLetGo(ServerLevel level, java.util.List<ServerPlayer> riders) {
        graceIfStopped(level, riders, "Your train's Field Wagon has given out: time stops here. Get to safety!");
    }

    /** chat: send the message to chat, not the action bar (where the grace countdown would overwrite it at once). */
    static void graceIfStopped(ServerLevel level, java.util.List<ServerPlayer> wereSafe, String message, boolean chat) {
        for (ServerPlayer p : wereSafe) {
            if (p.isRemoved() || Stasis.isRunning(level, p.blockPosition())) continue;
            State s = state(p);
            s.ticks = 0;
            s.graceUntil = Math.max(s.graceUntil, level.getGameTime() + StasisConfig.graceTicks);
            var m = net.minecraft.network.chat.Component.literal(message);
            if (chat) p.sendSystemMessage(m.withStyle(net.minecraft.ChatFormatting.GOLD));
            else p.sendOverlayMessage(m);
        }
    }

    /** Last login grace per player (game time): a login grace at most once per 30 min, so relogging can't cheese a rift. */
    private static final java.util.Map<UUID, Long> LOGIN_GRACE = new java.util.concurrent.ConcurrentHashMap<>();
    static final long LOGIN_GRACE_EVERY = 36000;

    /** A fresh start in a new place: no freezing for a while (a login: at most once per 30 minutes, Baughn). */
    static void grace(PlayerEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && p.level() instanceof ServerLevel level) {
            State s = state(p);
            long now = level.getGameTime();
            if (e instanceof PlayerEvent.PlayerLoggedInEvent && !Stasis.isRunning(level, p.blockPosition()) && !Suits.protectsWithoutDraw(p)) {
                Long last = LOGIN_GRACE.get(p.getUUID());
                if (last != null && now - last < LOGIN_GRACE_EVERY && now >= last) {
                    long left = (LOGIN_GRACE_EVERY - (now - last) + 1199) / 1200;
                    p.sendSystemMessage(net.minecraft.network.chat.Component.literal("Time stops here, and your login grace is used up: the next in "
                        + left + " min (once every 30 min).").withStyle(net.minecraft.ChatFormatting.RED));
                    StasisNet.sendFields(p);
                    return;
                }
                LOGIN_GRACE.put(p.getUUID(), now);
                p.sendSystemMessage(net.minecraft.network.chat.Component.literal("Time stops here: you have a short grace to reach safety. "
                    + "Login grace is given once every 30 minutes.").withStyle(net.minecraft.ChatFormatting.GOLD));
            }
            s.ticks = 0;
            s.graceUntil = now + StasisConfig.graceTicks;
            StasisNet.sendFields(p);
            String why = SafeRespawn.NOTES.remove(p.getUUID());
            if (why != null) p.sendSystemMessage(net.minecraft.network.chat.Component.literal(why));
        }
    }

    static void logout(PlayerEvent.PlayerLoggedOutEvent e) {
        STATES.remove(e.getEntity().getUUID());
    }

    /** A lance trip's arrival (Lance.send): the grace of a new place, also within one level (a dimension change gives it too). */
    public static void giveGrace(ServerPlayer p) {
        if (!(p.level() instanceof ServerLevel level)) return;
        State s = state(p);
        s.ticks = 0;
        s.graceUntil = Math.max(s.graceUntil, level.getGameTime() + StasisConfig.graceTicks);
    }

    /** For tests: is the player in grace now? */
    public static boolean inGrace(ServerPlayer p) {
        return p.level().getGameTime() < state(p).graceUntil;
    }

    /** For tests: end the player's grace period now. */
    public static void endGrace(ServerPlayer p) {
        state(p).graceUntil = 0;
    }

    /** For tests: how many ticks were counted for this player (do tick events reach it?). */
    public static int counted(ServerPlayer p) {
        return state(p).counted;
    }

    /** For /stasis status: freeze ticks, the limit, and the hold left (ticks; 0 = none). */
    public static String describe(ServerPlayer p) {
        State s = state(p);
        long hold = Math.max(0, s.heldUntil - p.level().getGameTime());
        return "freeze " + s.ticks + "/" + StasisConfig.freezeTicks + (hold > 0 ? ", held by a deep (at most " + hold / 20 + " s more)" : "")
            + (p.level().getGameTime() < s.graceUntil ? ", in grace" : "");
    }

    /** For tests: the player's current freeze ticks. */
    public static int ticks(ServerPlayer p) {
        return state(p).ticks;
    }
}
