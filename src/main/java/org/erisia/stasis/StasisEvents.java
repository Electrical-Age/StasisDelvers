package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Entity ticks and natural spawning, where NeoForge has events for them. */
public final class StasisEvents {
    private StasisEvents() {
    }

    /**
     * A plant whose growth would land in stopped land doesn't grow (Baughn: "bamboo grows slightly inside stopped
     * land"). Bamboo and sugar cane name their own block (the top) and grow into the one above; cactus and kelp-like
     * plants name the block they grow into. LevelMixin refuses the write anyway; this stops the try, so bamboo at a
     * field's edge doesn't re-leaf its stalk below each time.
     */
    static void cropGrow(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        var b = e.getState().getBlock();
        var target = b instanceof net.minecraft.world.level.block.BambooStalkBlock || b instanceof net.minecraft.world.level.block.SugarCaneBlock
            ? e.getPos().above() : e.getPos();
        if (!Stasis.isRunning(level, target)) e.setResult(net.neoforged.neoforge.event.level.block.CropGrowEvent.Pre.Result.DO_NOT_GROW);
    }

    /**
     * A piston doesn't move where time is stopped (Baughn: "we'll have the piston fail to push"). Block events have no
     * time gate (ServerLevel.runBlockEvents), so a piston in stopped land fired and the moving_piston blocks it left never
     * ticked to their end: unbreakable until a field came (review of 2026-11-09, seen in the lab). Here: the piston and its
     * head's block, both ways (retracting turns the piston itself into a moving block). The blocks it pushes or pulls,
     * and where they go, are checked once they're known (pistonRefuses, from PistonBaseBlockMixin: a retract's are only
     * known once vanilla has taken the head away). Server only: a cancelled event isn't sent, so the client never sees it.
     */
    static void pistonMove(net.neoforged.neoforge.event.level.PistonEvent.Pre e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        if (!Stasis.isRunning(level, e.getPos()) || !Stasis.isRunning(level, e.getFaceOffsetPos())) e.setCanceled(true);
    }

    /**
     * PistonBaseBlockMixin, once the structure is resolved: does this push or pull move a block in or out of stopped land,
     * or break one there? Then moveBlocks reports it can't move: an extending piston stays as it is, a retracting sticky
     * one comes back without its block (as with a block it can't pull). Both sides: a refused pull still sends the
     * retract's block event, and the client runs moveBlocks itself (the server's piston writes don't update clients), so
     * a client that pulled anyway would show the block moved.
     */
    public static boolean pistonRefuses(net.minecraft.world.level.Level level, net.minecraft.world.level.block.piston.PistonStructureResolver r) {
        net.minecraft.core.Direction d = r.getPushDirection();
        for (BlockPos q : r.getToPush()) if (!Stasis.isRunning(level, q) || !Stasis.isRunning(level, q.relative(d))) return true;
        for (BlockPos q : r.getToDestroy()) if (!Stasis.isRunning(level, q)) return true;
        return false;
    }

    static void entityTick(EntityTickEvent.Pre e) {
        // a mob killed in stopped land still finishes dying (else it lies there forever at 0 health: Baughn's pigs)
        if (e.getEntity() instanceof net.minecraft.world.entity.LivingEntity le && le.isDeadOrDying()) return;
        // (a quern vehicle's quern grinds even while the vehicle is frozen: else one in stopped land never starts its field)
        QuernVehicles.serverTick(e.getEntity());
        boolean frozen = Stasis.isFrozen(e.getEntity());
        if (frozen) {
            e.setCanceled(true);
            leashed(e.getEntity());
            if (e.getEntity() instanceof mods.eln.quadbike.QuadBike q && !q.level().isClientSide()) q.standStill();   // (its engine off, and its screen up to date)
            FrozenExpiry.frozenTick(e.getEntity());   // (items and projectiles still go, in the end)
        } else if (slowSkips(e.getEntity())) {
            e.setCanceled(true);
            // a skipped tick holds still: else the frame's lerp runs from the position two ticks back and the item or
            // arrow judders back half a step at every skip (AdventurAgent 2026-11-10, a suited player's 20 TPS client)
            if (e.getEntity().level().isClientSide()) e.getEntity().setOldPosAndRot();
        }
        // (tell the client, which then holds it still: no guessing, no judder)
        var en = e.getEntity();
        if (!en.level().isClientSide() && !(en instanceof net.minecraft.world.entity.player.Player)
            && en.getData(StasisRegistry.FROZEN.get()) != frozen) {
            en.setData(StasisRegistry.FROZEN.get(), frozen);
            // (and where it stopped, now: items sync position only every 20 ticks, so the client held them short of it)
            en.needsSync = true;
        }
    }

    /**
     * In a slow field (rate between 0 and 1) an entity runs only the field's share of ticks, on the same stateless
     * schedule as its blocks (Stasis.runs): a cow in a 0.6x tower field walks, eats and breeds at 0.6x (Baughn
     * 2026-11-10: non-unbound mobs should be slowed in 0.6x fields; before, only players and blocks were). Not players
     * (PlayerRates), unbound types (1x whatever the field), passengers (their vehicle carries them), anything a player
     * rides, quern vehicles or the carts they carry (they run their own field: riders run at full rate).
     */
    static boolean slowSkips(net.minecraft.world.entity.Entity en) {
        if (en.level().isClientSide()) return clientSlowSkips(en);
        if (!(en.level() instanceof net.minecraft.server.level.ServerLevel level) || en instanceof net.minecraft.world.entity.player.Player
            || !Stasis.gated(level) || en.typeHolder().is(Stasis.UNBOUND) || en.isPassenger() || en instanceof QuernVehicle) return false;
        if (Stasis.heldTrain(en)) return false;   // (a field wagon's train: 1x)
        double rate = Stasis.rateAt(level, en.blockPosition());
        Boolean launch = Launches.ticksNow(en, rate, level.getGameTime());   // (a thrown thing eases down: Launches)
        if (launch != null) return !launch;
        if (rate <= 0 || rate >= 1 || Stasis.runs(rate, level.getGameTime())) return false;
        for (var p : en.getIndirectPassengers()) if (p instanceof net.minecraft.world.entity.player.Player) return false;
        return !QuernVehicles.carried(level, en);
    }

    /**
     * The client's half (as ClientLevelFastMixin): what the client moves itself (items, falling blocks, arrows) skips
     * the same ticks, or it would run ahead and be pulled back at every sync. Interpolated entities (mobs) follow the
     * server. The rate is over the client's own tick rate: a slowed player's client already runs at the field's pace.
     */
    static boolean clientSlowSkips(net.minecraft.world.entity.Entity en) {
        var level = en.level();
        if (en instanceof net.minecraft.world.entity.player.Player || en.typeHolder().is(Stasis.UNBOUND) || en.isPassenger()
            || en.getInterpolation() != net.minecraft.world.entity.InterpolationHandler.NO_OP || !Stasis.gated(level)) return false;
        double rate = Stasis.rateAt(level, en.blockPosition());
        Boolean launch = Launches.ticksNow(en, rate, level.getGameTime());
        if (launch != null) return !launch;
        if (rate <= 0 || rate >= 1) return false;
        float tps = level.tickRateManager().tickrate();
        if (tps > 0) rate *= 20.0 / tps;
        if (rate >= 1 || Stasis.runs(rate, level.getGameTime())) return false;
        for (var p : en.getIndirectPassengers()) if (p instanceof net.minecraft.world.entity.player.Player) return false;
        return true;
    }

    /** A frozen entity being pushed (by a furnace cart, a player walking into it, an explosion) moves as far as one tick
     *  of that push takes it, and keeps no momentum (λ-Nero: carts at the border blocked furnace carts; Baughn). */
    private static final ThreadLocal<Boolean> PUSHING = ThreadLocal.withInitial(() -> false);

    public static boolean pushFrozen(net.minecraft.world.entity.Entity en, double x, double y, double z) {
        if (en.level().isClientSide() || PUSHING.get() || !Stasis.isFrozen(en) || en.isRemoved()) return false;
        PUSHING.set(true);
        try {
            en.setDeltaMovement(x, y, z);
            en.setOldPosAndRot();   // (as Level.tickNonPassenger does: a cart turns by where it was, and one that never ran had 0 0 0)
            if (en instanceof net.minecraft.world.entity.vehicle.VehicleEntity) {
                en.tick();   // (a cart follows its rails only in its own tick)
            } else {
                // a mob only slides: its tick would run its AI too (Baughn: bumped pillagers walked and shot)
                en.move(net.minecraft.world.entity.MoverType.SELF, en.getDeltaMovement());
                en.needsSync = true;
            }
            en.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        } finally {
            PUSHING.set(false);
        }
        return true;
    }

    /**
     * A frozen mob on a lead held by a player is dragged along (λ-Nero: leads should let players drag mobs through
     * stopped land): the lead's pull for this tick, moved at once, no momentum kept, nothing else of the mob's tick.
     */
    static void leashed(net.minecraft.world.entity.Entity en) {
        if (!(en instanceof net.minecraft.world.entity.Leashable l) || !(en.level() instanceof net.minecraft.server.level.ServerLevel level)
            || !(l.getLeashHolder() instanceof net.minecraft.world.entity.player.Player) || en.isRemoved()) return;
        net.minecraft.world.entity.Leashable.tickLeash(level, (net.minecraft.world.entity.Entity & net.minecraft.world.entity.Leashable) en);
        var v = en.getDeltaMovement();
        if (v.lengthSqr() > 1e-6) {
            en.setOldPosAndRot();
            en.move(net.minecraft.world.entity.MoverType.SELF, v);
            en.needsSync = true;
        }
        en.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
    }

    /**
     * No natural spawns where time is stopped (chunk generation still places its animals). Unbound types (endermen) spawn
     * by vanilla's rules: time doesn't stop for them (Baughn); near rifts (dread at least RIFT_DREAD: a rift's outer zone,
     * violet pockets, storms) endermen ignore the light rule, so a rift that stopped at noon has them too (λ-Nero).
     */
    static void spawnCheck(MobSpawnEvent.PositionCheck e) {
        if (e.getSpawnType() == EntitySpawnReason.CHUNK_GENERATION) return;
        // none inside a tower's field (Baughn 2026-11-08), whatever the time there
        if (e.getSpawnType() == EntitySpawnReason.NATURAL && e.getLevel().getLevel() instanceof ServerLevel tl
            && TowerSpawns.blocks(tl, net.minecraft.core.BlockPos.containing(e.getX(), e.getY(), e.getZ()))) {
            e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            return;
        }
        if (e.getEntity().typeHolder().is(Stasis.UNBOUND)) {
            var pos = net.minecraft.core.BlockPos.containing(e.getX(), e.getY(), e.getZ());
            if (e.getLevel().getLevel() instanceof ServerLevel level && !Stasis.spawnsHere(level, pos)) {
                if (!unboundRoom(level, e.getX(), e.getZ())) e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
                else if (e.getEntity().getType() == net.minecraft.world.entity.EntityTypes.ENDERMAN
                    && Dread.at(level, pos.getX(), pos.getY(), pos.getZ()) >= RIFT_DREAD
                    && e.getEntity().checkSpawnObstruction(level)
                    && net.minecraft.world.entity.SpawnPlacements.isSpawnPositionOk(e.getEntity().getType(), level, pos))
                    e.setResult(MobSpawnEvent.PositionCheck.Result.SUCCEED);   // (the placement still checked: solid ground, room)
            }
            return;
        }
        if (e.getLevel().getLevel() instanceof ServerLevel level
            && !Stasis.spawnsHere(level, net.minecraft.core.BlockPos.containing(e.getX(), e.getY(), e.getZ())))
            e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
    }

    /**
     * Spawns that skip the position check (phantoms, patrols, wandering traders, other mods' spawners, reinforcements):
     * none in stopped land either (λ-Nero: lots of things spawned out there). Worldgen, eggs, commands, breeding,
     * conversions and the like stay allowed.
     */
    static void finalizeSpawn(net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent e) {
        var why = e.getSpawnType();
        if (why != EntitySpawnReason.NATURAL && why != EntitySpawnReason.PATROL && why != EntitySpawnReason.EVENT
            && why != EntitySpawnReason.REINFORCEMENT && why != EntitySpawnReason.JOCKEY && why != EntitySpawnReason.SPAWNER
            && why != EntitySpawnReason.TRIAL_SPAWNER) return;
        // none inside a tower's field (Baughn 2026-11-08: tower fields block mob spawns entirely); spawners still work
        if (why != EntitySpawnReason.SPAWNER && why != EntitySpawnReason.TRIAL_SPAWNER && e.getLevel().getLevel() instanceof ServerLevel tl
            && TowerSpawns.blocks(tl, net.minecraft.core.BlockPos.containing(e.getX(), e.getY(), e.getZ()))) {
            e.setSpawnCancelled(true);
            return;
        }
        // phantoms only in stopped land (Phantoms; Baughn)
        if (e.getEntity() instanceof net.minecraft.world.entity.monster.Phantom && e.getLevel().getLevel() instanceof ServerLevel pl
            && Phantoms.refused(pl, e.getX(), e.getY(), e.getZ())) {
            e.setSpawnCancelled(true);
            return;
        }
        if (e.getLevel().getLevel() instanceof ServerLevel level && Stasis.gated(level)
            && !Stasis.spawnsHere(level, net.minecraft.core.BlockPos.containing(e.getX(), e.getY(), e.getZ()))
            && (!e.getEntity().typeHolder().is(Stasis.UNBOUND)
                || why != EntitySpawnReason.NATURAL && !unboundRoom(level, e.getX(), e.getZ())))   // (natural ones: counted in spawnCheck)
            e.setSpawnCancelled(true);
    }

    /** How strong the dread must be for endermen to spawn whatever the light (Dread.OUTER: a rift's outer zone). */
    static final float RIFT_DREAD = 0.5f;

    /** Unbound mobs counted per 32-block cell (key: level + cell), refreshed every 40 ticks: spawn checks come often. */
    private static final java.util.Map<Long, long[]> UNBOUND_COUNT = new java.util.HashMap<>();

    /**
     * May another unbound mob spawn here in stopped land: fewer than {@code stoppedLandEndermen} within 64 blocks? Nothing
     * else spawns in stopped land, so endermen would fill the monster cap (AdventurAgent, 2026-10-20: 70 in 2 minutes).
     */
    /** Tests: forget the unbound counts (a neighbouring test's endermen in the same cell). */
    public static void testForgetUnboundCounts() {
        UNBOUND_COUNT.clear();
    }

    static boolean unboundRoom(ServerLevel level, double x, double z) {
        int cap = StasisConfig.stoppedUnboundCap;
        if (cap <= 0) return false;
        int cx = (int) Math.floor(x) >> 5, cz = (int) Math.floor(z) >> 5;
        long key = ((long) level.dimension().hashCode() << 42) ^ ((long) (cx & 0x1FFFFF) << 21) ^ (cz & 0x1FFFFF);
        long now = level.getGameTime();
        long[] c = UNBOUND_COUNT.get(key);
        if (c == null || now - c[1] >= 40 || now < c[1]) {
            if (UNBOUND_COUNT.size() > 4096) UNBOUND_COUNT.clear();
            double mx = (cx << 5) + 16, mz = (cz << 5) + 16;
            var box = new net.minecraft.world.phys.AABB(mx - 64, level.getMinY(), mz - 64, mx + 64, level.getMaxY(), mz + 64);
            int n = level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, box, m -> m.typeHolder().is(Stasis.UNBOUND)).size();
            c = new long[]{n, now};
            UNBOUND_COUNT.put(key, c);
        }
        if (c[0] >= cap) return false;
        c[0]++;   // (counted at once: several may pass in one batch)
        return true;
    }

    /**
     * Friendly mobs stay inside their field (λ-Nero: they walked into its edge and froze there): a peaceful mob whose
     * step would take it from running land into stopped land is put back and its path dropped. Monsters may wander out
     * (and freeze).
     */
    static void keepFriendlyInside(net.neoforged.neoforge.event.tick.EntityTickEvent.Post e) {
        if (!(e.getEntity() instanceof net.minecraft.world.entity.Mob mob) || mob instanceof net.minecraft.world.entity.monster.Enemy) return;
        if (!(mob.level() instanceof ServerLevel level) || !Stasis.gated(level) || mob.isPassenger() || mob.isLeashed()) return;
        var now = mob.blockPosition();
        var was = net.minecraft.core.BlockPos.containing(mob.xo, mob.yo, mob.zo);
        if (now.equals(was) || Stasis.isRunning(level, now) || !Stasis.isRunning(level, was)) return;
        if (Grip.holds(mob)) return;   // (Grip Gloves: a held mount is ridden out of the field, not put back)
        mob.setPos(mob.xo, mob.yo, mob.zo);
        mob.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        mob.getNavigation().stop();
    }

    /**
     * Unbound mobs (endermen) move in stopped land but don't take or place blocks there: they'd strip towers and ruins
     * near force-loaded chunks for as long as nobody watches (Argon; Baughn's default until he says otherwise). The
     * bosses (the dragon, the wither and its skulls) keep their full behaviour.
     */
    static void griefing(net.neoforged.neoforge.event.entity.EntityMobGriefingEvent e) {
        var en = e.getEntity();
        if (en.typeHolder().is(Stasis.UNBOUND) && !(en instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon)
            && !(en instanceof net.minecraft.world.entity.boss.wither.WitherBoss) && !(en instanceof net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull)
            && en.level() instanceof ServerLevel level && Stasis.gated(level) && !Stasis.isRunning(level, en.blockPosition()))
            e.setCanGrief(false);
    }

    /** Load the fields on the main thread (the light engine reads them from its own: FieldData.peek). */
    static void levelLoad(LevelEvent.Load e) {
        if (e.getLevel() instanceof ServerLevel level) {
            FieldData.get(level).deepSeed();   // made now, on the main thread
            Gates.publish(level);
            Lance.publish(level);
            Spread.levelLoad(level);   // a saved spread map is back before chunks ask rateAt
            RegenRifts.applyDone(level);   // chunks the offline tool deleted: forget their buds and gutters
        }
    }

    static void levelUnload(LevelEvent.Unload e) {
        if (e.getLevel() instanceof ServerLevel level) {
            Stasis.invalidate(level);
            Rooms.unload(level);
            org.erisia.stasis.compat.trainmod.Trains.unload(level);
            UnboundTicks.levelUnload(level);
        }
    }

    /**
     * Items in stopped land don't tick, so their pickup delay never runs out: without this, nothing dropped, mined or
     * crumbled out of a statue there could ever be picked up (softlock audit 2).
     */
    /** When frozen items appeared (server thread; weak, so removed items go). */
    private static final java.util.Map<net.minecraft.world.entity.item.ItemEntity, Long> ITEM_BORN = new java.util.WeakHashMap<>();

    static void itemJoin(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
        if (e.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity item && !e.getLevel().isClientSide()) {
            ITEM_BORN.put(item, e.getLevel().getGameTime());
            if (e.getLevel() instanceof ServerLevel level) outOfStoppedLiquid(level, item);
        }
    }

    /**
     * An item appearing inside a stopped liquid (solid in stopped land) moves to the nearest free space beside it, the
     * side nearest a player first, else up to the surface: frozen in there it could never be reached. Builder's report
     * (Baughn msg 1567710882534789132): a waterlogged EA exporter broken in stopped time left its water and dropped
     * into it. A vanilla item would push itself out in its tick, which never comes there.
     */
    static void outOfStoppedLiquid(ServerLevel level, net.minecraft.world.entity.item.ItemEntity item) {
        BlockPos at = item.blockPosition();
        if (level.getFluidState(at).isEmpty() || Stasis.isRunning(level, at)) return;
        var near = level.getNearestPlayer(item, 8);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (var d : net.minecraft.core.Direction.values()) {
            BlockPos q = at.relative(d);
            if (!free(level, q)) continue;
            double dist = near == null ? (d == net.minecraft.core.Direction.UP ? 0 : 1) : near.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(q));
            if (dist < bestD) {
                bestD = dist;
                best = q;
            }
        }
        for (int up = 1; best == null && up <= 32; up++) if (free(level, at.above(up))) best = at.above(up);
        if (best == null) return;
        item.setPos(best.getX() + 0.5, best.getY() + 0.1, best.getZ() + 0.5);
        item.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
    }

    /** Can an item rest at q: no liquid, nothing to collide with? */
    static boolean free(ServerLevel level, BlockPos q) {
        var s = level.getBlockState(q);
        return level.getFluidState(q).isEmpty() && s.getCollisionShape(level, q).isEmpty();
    }

    static void pickup(net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Pre e) {
        var item = e.getItemEntity();
        if (item.level().isClientSide() || Stasis.isRunning(item.level(), item.blockPosition())) return;
        // /give's pickup-animation copy (never pickable, gone next tick): frozen it would hang there, and taking it is a dupe
        if (item.getAge() >= item.getItem().getEntityLifespan(item.level()) - 1) {
            item.discard();
            e.setCanPickup(net.minecraft.util.TriState.FALSE);
            return;
        }
        int delay = item.pickupDelay;
        if (delay == 32767) return;   // never pickable
        // the delay still applies, counted in level time from when the item appeared (else a Q-dropped item jumps
        // straight back into the hand)
        Long born = ITEM_BORN.get(item);
        long now = item.level().getGameTime();
        if (born == null) ITEM_BORN.put(item, born = now);
        if (now - born < delay) return;
        if (item.hasPickUpDelay() && !item.level().isClientSide() && !Stasis.isRunning(item.level(), item.blockPosition())
            && (item.getTarget() == null || item.getTarget().equals(e.getPlayer().getUUID())))
            e.setCanPickup(net.minecraft.util.TriState.TRUE);
    }

    /** When frozen mobs were last hit (server thread; weak). */
    private static final java.util.Map<net.minecraft.world.entity.LivingEntity, Long> LAST_HIT = new java.util.WeakHashMap<>();

    /**
     * A frozen mob's hit cooldown counts down in its tick, which never comes: after one hit it could never be hit again
     * (AdventurAgent: a pig stuck at 2 HP). Count it down in level time instead, as items' pickup delay.
     */
    static void incomingDamage(net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent e) {
        var le = e.getEntity();
        if (le.level().isClientSide() || !Stasis.isFrozen(le)) return;
        long now = le.level().getGameTime();
        Long last = LAST_HIT.put(le, now);
        if (last == null) return;
        int elapsed = (int) Math.min(Integer.MAX_VALUE, now - last);
        le.damageCooldownTime = Math.max(0, le.damageCooldownTime - elapsed);
        le.hurtTime = Math.max(0, le.hurtTime - elapsed);
    }

    /** Diagnostics (Baughn: animals in stopped land found dead): log every non-player death there, with its cause. */
    static void deathLog(net.neoforged.neoforge.event.entity.living.LivingDeathEvent e) {
        var le = e.getEntity();
        if (le.level().isClientSide() || le instanceof net.minecraft.world.entity.player.Player) return;
        if (Stasis.isRunning(le.level(), le.blockPosition())) return;
        var src = e.getSource();
        StackTraceElement[] st = Thread.currentThread().getStackTrace();
        StringBuilder trace = new StringBuilder();
        for (int k = 2; k < Math.min(st.length, 16); k++) trace.append("\n    at ").append(st[k]);
        StasisDelvers.LOG.warn("Stopped-land death: {} at {} by {} (direct {}, attacker {}){}", le.getType().getDescriptionId(),
            le.blockPosition().toShortString(), src.getMsgId(), src.getDirectEntity(), src.getEntity(), trace);
    }

}
