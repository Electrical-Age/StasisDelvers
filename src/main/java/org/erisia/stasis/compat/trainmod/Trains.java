package org.erisia.stasis.compat.trainmod;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * jrddunbr's trainmod (optional): a train in stopped land is one body. trainmod moves a whole consist from one car's
 * tick (its "movement owner"), and Stasis judges each entity by its own block, so before this a train was exactly as
 * frozen as whichever car happened to lead: it stopped at the border pulling and kept going pushing, and a field over
 * the other cars did nothing. Now every car of a consist is frozen if any car of it would be (by its own place), unless
 * something holds the consist (a field wagon, HOLDS); then none is, and it runs 1x (Baughn 2026-12-06, board #89: the field wagon is
 * the only way a train runs through stopped time; locomotives are too large for Grip Gloves, Grip.holds).
 *
 * <p>Nothing here touches trainmod's classes unless an entity is one of its cars ({@link #isCar}): the consist is read
 * through trainmod's public API in {@link Consists}, a class loaded only then.
 */
public final class Trains {
    private Trains() {
    }

    /** trainmod's one vehicle class (built-in and add-on railcars alike), by name: no class load without trainmod. */
    private static final String CAR = "org.ja4.trainmod.TrainVehicle";

    /** Is this one of trainmod's railcars? */
    public static boolean isCar(Entity e) {
        return e.getClass().getName().equals(CAR);
    }

    /** What a consist is doing this tick: running as the land lets it, held by a field wagon, or frozen. */
    public enum State { RUNS, HELD, FROZEN }

    /**
     * Something that holds a train through stopped or slow time (the field wagon). Asked at most once a tick per
     * consist, and only when some car of it stands in stopped or slow land; it pays for the tick when it holds.
     */
    public interface Hold {
        boolean hold(ServerLevel level, List<Entity> members);
    }

    /** The holds (the field wagon registers one when trainmod is loaded). */
    public static final List<Hold> HOLDS = new CopyOnWriteArrayList<>();

    /** Each consist is judged once a tick, for all its cars (a 24-car train would read its consist 24 times). */
    private static final Map<Entity, State> JUDGED = new IdentityHashMap<>();
    private static long judgedAt = Long.MIN_VALUE;
    private static Level judgedIn;

    /**
     * This car's consist this tick (Stasis.frozenUnheld for a railcar: FROZEN). Where every car runs at full rate: RUNS.
     * Where some car would freeze by its own place (byPlace) or stands in a slow field: HELD if a hold holds the train
     * (it then runs 1x everywhere: Baughn, "it's running its own field"), else FROZEN if some car would freeze, else
     * RUNS (each car slowed by its own place, as before). A car whose consist can't be read (a coupled car missing,
     * unloaded) is judged alone; trainmod holds such a train anyway. Server thread. The cars' HELD flag follows (synced:
     * the St. Elmo's fire on a held train, client/HeldTrains).
     */
    public static State state(ServerLevel level, Entity car, Predicate<Entity> byPlace) {
        long now = level.getGameTime();
        if (now != judgedAt || level != judgedIn) {
            JUDGED.clear();
            judgedAt = now;
            judgedIn = level;
        }
        State known = JUDGED.get(car);
        if (known != null) return known;
        List<Entity> members = Consists.members(car);
        if (members.isEmpty()) members = List.of(car);
        boolean stopped = members.stream().anyMatch(byPlace);
        boolean slowed = !stopped && members.stream().anyMatch(m -> {
            double r = org.erisia.stasis.Stasis.rateAt(level, m.blockPosition());
            return r > 0 && r < 1;
        });
        State st = !stopped && !slowed ? State.RUNS : held(level, members) ? State.HELD : stopped ? State.FROZEN : State.RUNS;
        for (Entity m : members) {
            JUDGED.put(m, st);
            if (m.getData(org.erisia.stasis.StasisRegistry.HELD.get()) != (st == State.HELD))
                m.setData(org.erisia.stasis.StasisRegistry.HELD.get(), st == State.HELD);
        }
        return st;
    }

    /** Is this entity a car of a train a field wagon holds (as last judged; its riders are held with it)? */
    public static boolean held(Entity e) {
        return isCar(e) && e.getData(org.erisia.stasis.StasisRegistry.HELD.get());
    }

    /** Is this player riding a held train (Freezing: no freeze, no suit drain; PlayerRates: 1x)? */
    public static boolean carries(Entity rider) {
        Entity v = rider.getVehicle();
        return v != null && held(v);
    }

    /** Forgets this tick's judgements (a GameTest moving cars within a tick); true, to chain in a test's condition. */
    public static boolean forget() {
        JUDGED.clear();
        return true;
    }

    /** Does a hold hold this consist this tick (and pay for it)? */
    static boolean held(ServerLevel level, List<Entity> members) {
        for (Hold h : HOLDS) if (h.hold(level, members)) return true;
        return false;
    }
}
