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
 * something holds the consist (a field wagon, HOLDERS); then none is (Baughn 2026-12-06, board #89: the field wagon is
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

    /** What holds a consist running in stopped land: true for a member that holds its whole train (the field wagon). */
    public static final List<Predicate<Entity>> HOLDERS = new CopyOnWriteArrayList<>();

    /** Each consist is judged once a tick, for all its cars (a 24-car train would read its consist 24 times). */
    private static final Map<Entity, Boolean> JUDGED = new IdentityHashMap<>();
    private static long judgedAt = Long.MIN_VALUE;
    private static Level judgedIn;

    /**
     * Would this car stand still (Stasis.frozenUnheld for a railcar)? Its whole consist does if any car of it would by
     * its own place (byPlace) and no car holds the consist. A car whose consist can't be read (a coupled car missing,
     * unloaded) is judged alone; trainmod holds such a train anyway. Server thread.
     */
    public static boolean frozen(ServerLevel level, Entity car, Predicate<Entity> byPlace) {
        long now = level.getGameTime();
        if (now != judgedAt || level != judgedIn) {
            JUDGED.clear();
            judgedAt = now;
            judgedIn = level;
        }
        Boolean known = JUDGED.get(car);
        if (known != null) return known;
        List<Entity> members = Consists.members(car);
        if (members.isEmpty()) members = List.of(car);
        boolean frozen = !held(members) && members.stream().anyMatch(byPlace);
        for (Entity m : members) JUDGED.put(m, frozen);
        return frozen;
    }

    /** Forgets this tick's judgements (a GameTest moving cars within a tick); true, to chain in a test's condition. */
    public static boolean forget() {
        JUDGED.clear();
        return true;
    }

    /** Does any car of this consist hold it (HOLDERS)? */
    static boolean held(List<Entity> members) {
        for (Entity m : members)
            for (Predicate<Entity> h : HOLDERS) if (h.test(m)) return true;
        return false;
    }
}
