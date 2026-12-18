package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;

/**
 * A stasis tower. Its height (segments stacked on the base) sets the field radius r = 16 sqrt(segments + 1); its draw
 * is P = k r^1.5 W and its store holds c r^2 J (Baughn: bigger bases get more time to fix: store/draw grows as
 * sqrt(r); r = 24 runs 10 minutes on a full store). States:
 * <ul>
 * <li>OFF: no field. Starts once the store is at least half full.</li>
 * <li>RUNNING: the field is up and its chunks stay loaded; the draw comes out of the store. While less comes in than
 * goes out, the shield shows it (failing = how far the store has run down).</li>
 * <li>COLLAPSING: the store ran out; the field stops in patches, outer blocks first, over 15 s, then OFF.</li>
 * </ul>
 * The base block entity ticks even in stopped land (LevelChunkMixin), or it could never start.
 */
public class TowerBlockEntity extends BlockEntity {
    public enum State { OFF, RUNNING, COLLAPSING }

    /** FE per J (Electrical Age's exporter ratio, 4/3). */
    public static final double FE_PER_J = 4.0 / 3.0;
    static final int COLLAPSE_TICKS = 15 * 20;

    State state = State.OFF;
    int fieldId;
    int segments;
    int collapseTicks;
    /** Net power (in - draw, J per tick), averaged over about 3 s; draining with hysteresis (Baughn: no flicker). */
    double netAvg;
    /** Share of the field in a drifting deep ("weather": up to +50% draw, more lightning); updated every second. */
    float weather;
    /** Share of the field in a static deep's outer zone: up to x3 draw. */
    float staticWeather;
    /** Tests: keep the weather set by testWeather. */
    boolean weatherPinned;

    /** Storm shares (stage 3): mist (with drifting deeps) and rift, while a storm runs; else 0. */
    float stormMist, stormRift;
    boolean storming;

    /** Baughn: in a storm mist x2 and rift x3 (as disjoint shares); in normal weather a drifting deep x1.5. */
    double weatherFactor() {
        double w = storming ? stormMist + 2 * stormRift : 0.5 * weather;
        return 1 + w + 2 * staticWeather + faunaPressure;
    }

    /** Rift fauna pressing on the shield (λ-Nero: they raise the draw, like a storm, and can make it fail): +0.5 each, at most +2. */
    double faunaPressure;

    public static double faunaPressureForTests(ServerLevel level, Field f) {
        return faunaPressure(level, f);
    }

    /** Fauna within 4 blocks outside the field's surface. Every 20 ticks with the weather (weatherFactor is read every tick). */
    static double faunaPressure(ServerLevel level, Field f) {
        double reach = f.radius() + 4;
        var box = new net.minecraft.world.phys.AABB(f.x() - reach, f.y() - reach, f.z() - reach, f.x() + reach, f.y() + reach, f.z() + reach);
        int n = 0;
        for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box,
                x -> x instanceof RiftFauna || x.getData(StasisRegistry.POSSESSED.get()))) {   // (hosts press too)
            double d = Math.sqrt(e.distanceToSqr(f.x(), f.y(), f.z()));
            if (d <= reach && !f.containsPoint(e.getX(), e.getY(), e.getZ())) n++;
        }
        return Math.min(4, n) * 0.5;
    }

    static float staticOverlap(ServerLevel level, Field f) {
        int in = 0, n = 0;
        for (int dx = -1; dx <= 1; dx++)
            for (int dy = -1; dy <= 1; dy++)
                for (int dz = -1; dz <= 1; dz++) {
                    double[] p = f.toward(dx, dy, dz, 0.7);
                    n++;
                    if (StaticDeeps.zone(level, (int) Math.floor(p[0]), (int) Math.floor(p[1]), (int) Math.floor(p[2])) > 0) in++;
                }
        return in / (float) n;
    }
    /** Game time the field started (for the lock-on sound; not saved). */
    long startedAt = -1;
    boolean draining;

    public double failing() {
        return failing;
    }

    public boolean draining() {
        return draining;
    }
    double failing;

    /** The store, in FE (insert-only from outside). */
    final Store store = new Store();

    final class Store extends SimpleEnergyHandler {
        Store() {
            super(1, Integer.MAX_VALUE, 0);
        }

        void setCapacity(int c) {
            capacity = Math.max(1, c);
            if (energy > capacity) energy = capacity;
        }

        int amount() {
            return energy;
        }

        int capacity() {
            return capacity;
        }

        /** Testing (/stasis tower charge): set the store to a share of its capacity. */
        void setShare(double share) {
            energy = (int) Math.max(0, Math.min(capacity, share * capacity));
        }

        void take(int fe) {
            energy = Math.max(0, energy - fe);
        }

        /** Size the store before taking energy (the first insert can come before onLoad or the first tick). */
        @Override
        public int insert(int amount, net.neoforged.neoforge.transfer.transaction.TransactionContext transaction) {
            if (level != null && !level.isClientSide()) ensureSized();
            return super.insert(amount, transaction);
        }

        @Override
        protected void onEnergyChanged(int previousAmount) {
            if (energy > previousAmount) received += energy - previousAmount;
            setChanged();
        }
    }

    private int received;   // FE inserted this tick
    private boolean sized;

    /** The generated tower over this core (P3d). */
    public final TowerStructure structure = new TowerStructure();

    public TowerBlockEntity(BlockPos pos, BlockState state) {
        super(StasisRegistry.TOWER_ENTITY.get(), pos, state);
        structure.seed = (int) (pos.asLong() ^ (pos.asLong() >>> 32));
    }

    /** Sends the tower's layout and status to clients (they build and draw the mesh). */
    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    /** Count the segments and size the store as soon as the tower exists (before its first tick). */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && level.isClientSide()) TowerClientHooks.updated(this);
        if (level != null && !level.isClientSide()) resize();
    }

    /** Count the segments and size the store for the design radius. */
    private void resize() {
        segments = countSegments();
        store.setCapacity(storeCapacity());
    }

    /** Size the store once, before the first energy moves (an insert or a feed can come before onLoad or the first tick). */
    private void ensureSized() {
        if (sized) return;
        sized = true;
        resize();
    }

    /** The store's capacity in FE: the same for every size, so adding or removing segments never clips energy. */
    private int storeCapacity() {
        return (int) (storeJ() * FE_PER_J);
    }

    public State state() {
        return state;
    }

    public int segments() {
        return segments;
    }

    /**
     * The field's radius now (the effective radius; console, safety and steps applied). Before the tower runs: what
     * it would start at.
     */
    public double radius() {
        return effRadius > 0 ? effRadius : goalRadius();
    }

    // ---- range (tower console, CONSOLE-PLAN.md A; Baughn's refinements)

    /** The preferred range: from the tower's size (mast segments), as before. */
    public double designRadius() {
        return radiusFor(segments);
    }

    /** The least the field shrinks to: just the tower itself (the mast and the core, plus a margin). */
    public double minRadius() {
        return Math.min(designRadius(), Math.max(6, segments + 4));
    }

    /** The most it expands to: slightly past the preferred range, at ruinous cost (drawPenalty). */
    public double maxRadius() {
        return designRadius() * MAX_EXPAND;
    }

    public static final double MAX_EXPAND = 1.25;
    static final double STEP = 2;

    /** The console's (or the signal port's) target; NaN: the preferred range. */
    double targetRadius = Double.NaN;
    /** OVERRIDE: no safety retreat (it runs at full size until it collapses). */
    boolean override;
    /** The radius the field has now; 0 while off. */
    double effRadius;

    public double target() {
        return Math.max(minRadius(), Math.min(maxRadius(), Double.isNaN(targetRadius) ? designRadius() : targetRadius));
    }

    public boolean override() {
        return override;
    }

    /**
     * Block-entity flags (Baughn 2026-10-17; set with /data, in templates, or by the ruined-cottage placement): locked =
     * the console shows but can't change the radius or OVERRIDE (the spawn tower); coreDrop = the chance this core block
     * drops itself when broken (else scrap: ruined cottages 0); ruined = a ruin's core: its tower isn't read or drawn
     * (the bare poles show the damage) until it first runs (Baughn). Kept on every core block.
     */
    public boolean locked, ruined;
    public double coreDrop = 1;

    /** Console: feeding the store from a player's batteries and suit (Baughn: a jump-start), 2 kW while it lasts. */
    java.util.@org.jspecify.annotations.Nullable UUID feeder;
    double fed;
    /** The feed started on a dead tower: it stops as the tower starts (AdventurAgent: it emptied the suit regardless). */
    boolean feedingDead;
    static final double FEED_W = 2000;
    /** Feeding a running tower leaves a quarter in each suit piece (enough to walk home). */
    static final double FEED_RESERVE = 0.25;

    public void toggleFeed(ServerPlayer p) {
        if (p.getUUID().equals(feeder)) feeder = null;
        else {
            // a dead tower you can't start would only take your suit (AdventurAgent: 42 kJ into a spawn tower needing 353)
            if (state == State.OFF) {
                ensureSized();
                double need = 0.5 * storeMaxJ() - storedJ(), have = Suits.available(p);
                if (have < need) {
                    p.sendSystemMessage(net.minecraft.network.chat.Component.literal("This tower needs " + mods.eln.api.Meters.joules(need)
                        + " more to start, and you carry " + mods.eln.api.Meters.joules(have) + ". Feeding it would only empty your suit.")
                        .withStyle(net.minecraft.ChatFormatting.RED));
                    return;
                }
            }
            feeder = p.getUUID();
            fed = 0;
            feedingDead = state == State.OFF;
            StasisDelvers.LOG.info("{} feeds the tower at {} from their suit", p.getName().getString(), worldPosition.toShortString());
        }
    }

    /** Once a second: move up to FEED_W from the feeder (carried batteries first, then the suit pieces evenly). */
    void feed(ServerLevel sl) {
        if (feeder == null) return;
        if (!(sl.getPlayerByUUID(feeder) instanceof ServerPlayer p) || p.isSpectator()
            || p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(worldPosition)) > 8 * 8) {
            feeder = null;
            return;
        }
        ensureSized();
        if (feedingDead && state != State.OFF) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                "The tower is up. You fed it " + mods.eln.api.Meters.joules(fed) + " and kept the rest."));
            feeder = null;
            return;
        }
        double room = (store.capacity() - store.amount()) / FE_PER_J;
        if (feedingDead) room = Math.min(room, Math.max(0, 0.5 * storeMaxJ() - storedJ()) + 1);   // (just enough to start it)
        double got = Suits.drain(p, Math.min(FEED_W, room), feedingDead ? 0 : FEED_RESERVE);
        if (got > 0) {
            store.set(Math.min(store.capacity(), store.amount() + (int) (got * FE_PER_J)));
            fed += got;
            setChanged();
        }
        if (got < 1 || room - got < 1) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(String.format("Fed the tower %s%s.", mods.eln.api.Meters.joules(fed),
                room - got < 1 ? (feedingDead ? "; it starts now" : "; it's fully charged")
                    : feedingDead ? "; you have nothing left to give" : "; your suit keeps a quarter to walk home on")));
            feeder = null;
        }
    }

    /** Console: set the target radius (NaN: the preferred range) and OVERRIDE (ignored on a locked tower). */
    /** The console's rate slider (Baughn 2026-10-30): sets the accelerators against the core; nothing without one. */
    public void setAccelStep(int step) {
        if (locked || level == null) return;
        TemporalAcceleratorBlock.setStep(level, worldPosition, step);
    }

    public void setControls(double target, boolean override) {
        if (locked) return;
        this.targetRadius = Double.isNaN(target) ? Double.NaN : Math.max(minRadius(), Math.min(maxRadius(), target));
        this.override = override;
        setChanged();
    }

    /**
     * The failure cycle (Baughn 2026-10-17, notes/timestop/FAILURE-PLAN.md A): failure shows first, at full size
     * (failing, the strain); once it's well under way the safety retreats, only as far as the input can carry (with
     * no input it holds on, and retreats to the minimum as a last ditch below 15%); at 80% it grows back to the target,
     * overdraws, and fails again, until someone steers it. OVERRIDE: no retreat.
     */
    boolean retreating;
    double retreatRadius;
    /**
     * The rate a temporal accelerator against the core has the field run at (the tower's own field rate, 0.6, without
     * one; TemporalAcceleratorBlock), and
     * whether the tower has dropped it for want of power (it goes back up once the store is 80% full again).
     */
    double accelRate = StasisConfig.towerFieldRate();
    boolean accelRetreat;

    public boolean retreating() {
        return retreating;
    }

    /** Where the field is heading: the target, or the retreat radius. */
    public double goalRadius() {
        return retreating && !override ? Math.max(minRadius(), Math.min(target(), retreatRadius)) : target();
    }

    /** The largest radius (up to the target) whose draw the input carries with a margin, or -1 if none. */
    public double carryRadius() {
        double w = weatherFactor();
        for (double r = Math.floor(target()); r >= minRadius(); r -= 1)
            if (drawAt(r) * w <= 0.9 * inAvgW) return r;
        return -1;
    }

    /** Once a second: retreat or regrow. */
    void safety() {
        double share = storedJ() / Math.max(1, storeMaxJ());
        if (override) {
            retreating = false;
            return;
        }
        // an accelerated field drops its rate (towards 1x) before it gives up radius (λ-Nero: not off, the rate the
        // power carries)
        if (accelRate > StasisConfig.towerFieldRate() + 1e-9 && failing > 0.5) {
            accelRetreat = true;
            return;
        }
        if (accelRetreat && share >= 0.8) accelRetreat = false;
        if (!retreating && failing > 0.5) {
            double carry = carryRadius();
            if (carry > 0 && carry < effRadius - 2) {
                retreating = true;
                retreatRadius = carry;
            } else if (share < 0.15) {   // nothing carries it: the last ditch
                retreating = true;
                retreatRadius = minRadius();
            }
        } else if (retreating && share >= 0.8) retreating = false;   // grow back (and fail again)
    }

    /** Above the preferred range the draw climbs steeply: (R / R_design)^6 (x3.8 at +25%). */
    public double drawPenalty(double r) {
        double d = designRadius();
        return r > d ? Math.pow(r / d, 6) : 1;
    }

    public static double radiusFor(int segments) {
        // Baughn 2026-10-30: grow with the square root of the mast, so a house-sized field stays a few cheap poles and a
        // big one needs real height (it was 8 (segments + 2), linear; both give 16 with no poles)
        return 16.0 * Math.sqrt(segments + 1);
    }

    /**
     * The field's reach each way along the ground (Field.Stretch): from the built tower's booms (Baughn 2026-10-18).
     * Kept while the tower rebuilds or a pole is invalid; saved.
     */
    public Field.Stretch stretch = Field.Stretch.ONE;

    /** A side reaches 1 + k * (its longest boom's share of its allowed length, H - y). */
    public static Field.Stretch stretchFor(org.erisia.stasis.towergen.Layout layout) {
        return TowerBooms.stretch(layout, StasisConfig.towerBoomStretch);
    }


    /** The radius of the sphere with the stretched field's volume, per unit radius: cbrt(mean of the four ground
     *  quarters' sx * sz). The draw follows volume (Baughn: yes); the store stays on the base radius. */
    public double volumeScale() {
        var t = stretch;
        return Math.cbrt((t.e() * t.s() + t.s() * t.w() + t.w() * t.n() + t.n() * t.e()) / 4);
    }

    /** Draw in W at radius r, with this tower's stretch, the penalty above the preferred range and its acceleration. */
    public double drawAt(double r) {
        return drawAt(r, accelRate);
    }

    /**
     * Draw at radius r and rate: an accelerated field costs the square of how much faster it runs than the tower's own
     * field (λ-Nero: 2x for 4x the power; Baughn: from 0.6 to 1.5 is 2.5², from 1.0 less).
     */
    public double drawAt(double r, double rate) {
        double base = Math.min(1, Math.max(0.001, StasisConfig.towerFieldRate));
        double up = rate > base ? rate / base : 1;
        return drawFor(r * volumeScale()) * drawPenalty(r) * up * up;
    }

    /** The highest rate (in the accelerator's half steps, at most want) whose draw the input carries with a margin at
     *  radius r; at least the tower's own field rate. */
    public double carryRate(double r, double want) {
        double w = weatherFactor(), base = StasisConfig.towerFieldRate();
        for (double rate = want; rate > base + 1e-9; rate -= 0.5)
            if (drawAt(r, rate) * w <= 0.9 * inAvgW) return rate;
        return base;
    }

    /** The averaged input (W). */
    public double inAvgW() {
        return inAvgW;
    }

    /** Once a second while running: the rate the accelerators ask for, held to what the power carries during a drop. */
    void accelerate(ServerLevel sl) {
        double want = TemporalAcceleratorBlock.want(sl, worldPosition);
        double next = want;
        if (accelRetreat) {
            // short of power: down to what the input carries, at least half a step a second while the shield fails,
            // and not back up until the store has refilled (safety)
            next = Math.min(want, carryRate(effRadius, want));
            if (failing > 0.5) next = Math.min(next, accelRate - 0.5);
            next = Math.max(StasisConfig.towerFieldRate(), Math.min(next, accelRate));
        }
        if (next == accelRate) return;
        accelRate = next;
        double fieldRate = next;
        FieldData.get(sl).update(sl, fieldId, f -> f.withRate(fieldRate));
        setChanged();
    }

    void updateStretch(ServerLevel sl) {
        if (ruined || structure.status != TowerStructure.Status.OK || structure.layout == null) return;
        Field.Stretch want = stretchFor(structure.layout);
        if (want.equals(stretch)) return;
        stretch = want;
        if (fieldId != 0) FieldData.get(sl).update(sl, fieldId, f -> f.withStretch(want));
        Tickets.update(sl, this);
        setChanged();
    }

    /** Draw in W. */
    public static double drawFor(double r) {
        return StasisConfig.towerDrawK * Math.pow(r, 1.5);
    }

    /** Tests: multiply this tower's draw (to empty it quickly). */
    public double testDrawFactor = 1;

    /**
     * What the store is charged at radius r, W: the draw (drawAt: stretch, over-extension, acceleration) in today's
     * weather. Every readout shows this (the console, the status line, the structure line); the status line used
     * drawFor alone, without the over-extension penalty or acceleration (review of 2026-11-09).
     */
    public double drawW(double r) {
        return drawAt(r) * testDrawFactor * weatherFactor();
    }

    /** The FE owed to the store below one whole FE (memory only): it is charged exactly the draw, not rounded up each tick. */
    double feOwed;

    /** Store in J (Baughn 2026-10-25): the Cost Oriented Batteries in its recipe, whatever its size (StasisConfig.towerStoreJ). */
    public static double storeJ() {
        return StasisConfig.towerStoreJ();
    }

    public double storedJ() {
        return store.amount() / FE_PER_J;
    }

    /** The store doesn't depend on the size or the target, so neither changing them clips energy. */
    public double storeMaxJ() {
        return storeJ();
    }

    int countSegments() {
        int n = 0;
        BlockPos p = TowerStructure.pole(worldPosition, 1);
        while (n < StasisConfig.towerMaxSegments && TowerPoleBlock.isMast(level.getBlockState(p))) {
            n++;
            p = p.above();
        }
        return n;
    }

    public int ticks;

    /** The slit on the core shows the tower's state (#180; TowerBlock.GLOW): dark while off, live while running, amber
     *  while the shield fails (with some hysteresis, so a strain hovering at the retreat's threshold doesn't flicker),
     *  has retreated, or collapses. A look only: no neighbour updates. */
    private void showState(ServerLevel sl) {
        boolean strained = getBlockState().getValue(TowerBlock.GLOW) == TowerBlock.STRAINED;
        int glow = state == State.OFF ? TowerBlock.DARK
            : state == State.COLLAPSING || retreating || failing > (strained ? 0.35 : 0.5) ? TowerBlock.STRAINED : TowerBlock.LIVE;
        for (int c = 0; c < TowerBlock.CELLS; c++) {
            BlockPos p = worldPosition.above(c);
            BlockState s = sl.getBlockState(p);
            if (s.is(StasisRegistry.TOWER.get()) && TowerBlock.formed(s) && s.getValue(TowerBlock.GLOW) != glow)
                sl.setBlock(p, s.setValue(TowerBlock.GLOW, glow), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
    }

    void serverTick() {
        if (!(level instanceof ServerLevel sl)) return;
        ticks++;
        if (ticks % 20 == 3) showState(sl);
        // no mob spawns in its field (Baughn), unless a wild resonator is against the core
        TowerSpawns.report(sl, fieldId, state == State.OFF ? TowerSpawns.Mode.NONE
            : WildResonatorBlock.against(sl, worldPosition) ? TowerSpawns.Mode.WILD : TowerSpawns.Mode.BLOCK);
        if (!ruined && structure.tick(sl, worldPosition, ticks)) {
            setChanged();
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        if (ticks % 20 == 7) updateStretch(sl);
        if (level.getGameTime() % 20 == 0) feed(sl);
        if (level.getGameTime() % 20 == 0 || segments == 0) {
            int s = countSegments();
            if (s != segments) {
                segments = s;
                Tickets.update(sl, this);
            }
        }
        // the field's radius follows its goal, a block a second (shrinking gives grace to land left stopped)
        if (state == State.RUNNING && level.getGameTime() % 20 == 10) {
            if (effRadius <= 0)   // (a save from before the console: take the field as it is)
                effRadius = FieldData.get(sl).get(fieldId).map(Field::radius).orElse(designRadius());
            safety();
            accelerate(sl);
            double g = goalRadius();
            // coarse steps on the server (each one re-meshes the shell's chunks): a retreat in two jumps, growth
            // a block or two a second; clients ease the shield between them (StasisPost)
            double diff = g - effRadius;
            double stepSize = diff < 0 ? Math.max(STEP, Math.ceil(-diff / 2)) : Math.max(1, Math.ceil(diff / 8));
            double next = diff < 0 ? Math.max(g, effRadius - stepSize) : Math.min(g, effRadius + stepSize);
            if (next != effRadius) {
                effRadius = next;
                FieldData.get(sl).update(sl, fieldId, f -> f.withRadius(effRadius));
                Tickets.update(sl, this);
            }
        }
        double r = radius();
        store.setCapacity(storeCapacity());
        if (level.getGameTime() % 10 == 3) signals(sl);
        double in = received / FE_PER_J;
        received = 0;
        inAvgW += (in * 20 - inAvgW) / 40.0;
        if (weatherPinned) {
            // (test)
        } else if (state == State.RUNNING && level.getGameTime() % 20 == 0) {
            weather = FieldData.get(sl).get(fieldId).map(f -> Deeps.overlap(sl, f)).orElse(0f);
            staticWeather = FieldData.get(sl).get(fieldId).map(f -> staticOverlap(sl, f)).orElse(0f);
            storming = Storms.intensity(sl) > 0;
            float[] st = storming ? FieldData.get(sl).get(fieldId).map(f -> Storms.overlap(sl, f)).orElse(new float[2]) : new float[2];
            stormMist = st[0];
            stormRift = st[1];
            faunaPressure = FieldData.get(sl).get(fieldId).map(f -> faunaPressure(sl, f)).orElse(0.0);
        } else if (state != State.RUNNING) {
            weather = staticWeather = stormMist = stormRift = 0;
            faunaPressure = 0;
            storming = false;
        }
        double perTick = drawW(r) / 20.0;
        switch (state) {
            case OFF -> {
                if (storedJ() >= 0.5 * storeMaxJ()) start(sl);
                else if (remnant != null && sl.getGameTime() % 20 == 10 && Stasis.isRunningLand(sl, worldPosition)) {
                    // (a remnant from before the rule above, or one a lull has drifted over: it thaws)
                    remnant = null;
                    setChanged();
                    sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
                }
            }
            case RUNNING -> {
                if (FieldData.get(sl).get(fieldId).isEmpty()) {     // removed by a command: start over
                    stop(sl);
                    break;
                }
                if (startedAt >= 0 && sl.getGameTime() - startedAt == 60) {
                    sl.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.CONDUIT_ACTIVATE, net.minecraft.sounds.SoundSource.BLOCKS, 2.5F, 0.7F);
                    bolt(sl);   // lock-on
                    startedAt = -1;
                }
                // a shield losing power sparks now and then, by how fast it drains (Baughn: stable at 5% throws
                // nothing), about every 25 s at a full drain, once the store is really going down (starveBoltChance)
                double drain = Math.max(0, Math.min(1, -netAvg / Math.max(1e-9, perTick)));
                double chance = starveBoltChance(drain, storedJ() / storeMaxJ());
                testMaxDrain = Math.max(testMaxDrain, drain);
                testMaxStarveChance = Math.max(testMaxStarveChance, chance);
                if (chance > 0 && sl.getRandom().nextDouble() < chance) {
                    testStarveBolts++;
                    bolt(sl);
                }
                if (weather > 0 && sl.getRandom().nextDouble() < 0.003 * weather) bolt(sl);   // a deep crossing the field
                // overcharged (pushed past its preferred range, Baughn): lightning lashes outwards from the mast, more
                // the further it's pushed (overBoltChance; it doesn't cut the sound, which only a failing shield does)
                double over = effRadius / designRadius() - 1;
                double overChance = overBoltChance(over);
                testMaxOverChance = Math.max(testMaxOverChance, overChance);
                if (overChance > 0 && sl.getRandom().nextDouble() < overChance) boltOut(sl);
                // (whole FE, the rest carried: rounding up each tick took up to 15 W more than any readout said, so a
                // supply matched to the shown draw slowly drained the store with no strain showing)
                feOwed += perTick * FE_PER_J;
                int fe = (int) feOwed;
                store.take(fe);
                feOwed -= fe;
                netAvg += (in - perTick - netAvg) / 60.0;
                if (netAvg < -0.02 * perTick) draining = true;
                else if (netAvg > 0.02 * perTick) draining = false;
                // the strain (Baughn: failure shows first, while there's charge): rising with the drain and as the charge
                // falls; a retreated shield keeps a floor of it (the rim stays amber while it recharges)
                double share = storedJ() / storeMaxJ();
                double target = draining ? Math.min(1, (0.25 + 0.75 * (1 - share)) * Math.min(1, drain * 3)) : 0;
                if (retreating) target = Math.max(target, 0.25);
                failing += (target - failing) / 40.0;
                // the shield's hexes (Baughn 2026-10-17, as shares of all hexes): draining, 5-15% orange by the drain;
                // under half charge they start dropping out, 20% by 20% charge (80% always stay); orange spreads
                // smoothly to the whole shield by 10%
                double a0 = draining ? 0.05 + 0.10 * Math.min(1, drain) : 0;
                double ta = Math.max(0, Math.min(1, (0.5 - share) / 0.4)), td = Math.max(0, Math.min(1, (0.5 - share) / 0.3));
                amber += (a0 + (1 - a0) * ta * ta * (3 - 2 * ta) - amber) / 40.0;
                dropout += (0.2 * td * td * (3 - 2 * td) - dropout) / 40.0;
                if (level.getGameTime() % 5 == 0) FieldData.get(sl).update(sl, fieldId, f -> f.withFailing(failing).withShield(amber, dropout, 0));
                if (store.amount() <= 0) {
                    state = State.COLLAPSING;
                    collapseTicks = 0;
                    collapseProgress = 0;
                    // (Baughn 2026-10-17) a collapse loses hexes until half of the shield is gone, leaning to one side
                    // (the storm's, else random), and time stops right then: lost = dropout + collapse (stasis.fsh)
                    freezeAt = Math.max(0.05, 0.5 - dropout);
                    collapseSpeed = freezeAt / (10 + 15 * sl.getRandom().nextDouble());   // 10-25 s
                    double storm = storming ? FieldData.get(sl).get(fieldId).map(f -> Storms.side(sl, f)).orElse(Double.NaN) : Double.NaN;
                    side = Double.isNaN(storm) ? sl.getRandom().nextDouble() * 2 * Math.PI : storm;
                    double d0 = dropout, sd = side;
                    boltBurst = 0;
                    int seed = sl.getRandom().nextInt() & 0xffffff;   // (24 bits: exact in the shader's floats)
                    collapseSeed = seed;
                    FieldData.get(sl).update(sl, fieldId, f -> f.withSeed(seed).withShield(1, d0, sd));
                    StasisDelvers.LOG.info("Stasis tower at {} ran out of power: field {} collapses", worldPosition.toShortString(), fieldId);
                    FieldData.get(sl).get(fieldId).ifPresent(x -> GuideAdvancements.awardInside(sl, x, "deaths/lights_out"));
                }
            }
            case COLLAPSING -> {
                // (Baughn: too predictable) each collapse runs at its own pace, 10-25 s, and time stutters through
                // it: the front pauses, lurches, now and then slips back a little, with lightning in bursts
                var rnd = sl.getRandom();
                collapseTicks++;
                double roll = rnd.nextDouble();
                double step = collapseSpeed * (roll < 0.12 ? 0 : roll < 0.2 ? -1.5 : roll < 0.3 ? 3 : 1);
                collapseProgress = Math.max(0, Math.min(freezeAt, collapseProgress + step / 20.0));
                if (rnd.nextInt(boltBurst > 0 ? 3 : 25) == 0) bolt(sl);
                if (boltBurst > 0) boltBurst--;
                else if (rnd.nextInt(60) == 0) boltBurst = 10 + rnd.nextInt(20);
                double c = collapseTicks >= 25 * 20 ? freezeAt : collapseProgress;   // (never longer than 25 s)
                if (collapseTicks % 4 == 0 || c >= freezeAt) FieldData.get(sl).update(sl, fieldId, f -> f.withCollapse(c).withFailing(1));
                if (c >= freezeAt) freeze(sl, c);
            }
        }
        setChanged();
    }

    /**
     * The chance per tick that a draining shield throws a bolt: by the drain (the averaged net input against the draw,
     * 0..1; about every 25 s at a full drain, nothing under 0.1), and only once the store is really going down: none
     * above 98%, the full chance from 90% (Baughn 2026-11-15: "there should be no lightning at ~99.9% charge"). A full
     * store refuses the surplus, so a supply that comes in packets, or dips now and then, reads as a drain whenever the
     * store has room and is never credited for what it offered while full; the charge level is what says it's failing.
     */
    public static double starveBoltChance(double drain, double share) {
        if (drain <= STARVE_BOLT_MIN_DRAIN) return 0;
        double depth = Math.max(0, Math.min(1, (STARVE_BOLT_FULL - share) / (STARVE_BOLT_FULL - STARVE_BOLT_DEEP)));
        return STARVE_BOLT_MAX * drain * drain * depth;
    }

    /** starveBoltChance's figures (public for the GameTests, which derive their expectations from them): no bolts with
     *  the store above FULL, the full chance from DEEP down; MAX a tick at a full drain (about every 25 s); none at a
     *  drain of MIN_DRAIN or less. */
    public static final double STARVE_BOLT_FULL = 0.98, STARVE_BOLT_DEEP = 0.90, STARVE_BOLT_MAX = 0.002, STARVE_BOLT_MIN_DRAIN = 0.1;

    /** Tests (memory only): starvation bolts thrown, and the highest drain and starvation-bolt chance seen. */
    public int testStarveBolts;
    public double testMaxDrain, testMaxStarveChance, testMaxOverChance;
    /** Tests: bolts sent, by whether they cut the sound (hush: a failing shield's) or not (an overcharged tower's). */
    public int testHushBolts, testLoudBolts;

    /** Testing: /stasis tower charge|bolt. */
    public void testCharge(double share) {
        store.setShare(share);
        setChanged();
    }

    public void testWeather(float drifting, float statics) {
        weather = drifting;
        staticWeather = statics;
        weatherPinned = true;
    }

    /** Tests: pin a storm's shares (mist, rift) and read the weather factor. */
    public double testStorm(float mist, float rift) {
        storming = true;
        stormMist = mist;
        stormRift = rift;
        weatherPinned = true;
        return weatherFactor();
    }

    /** Tests: set the input average (W) and the strain, and run the safety once. */
    public void testSafety(double inW, double strain) {
        inAvgW = inW;
        failing = strain;
        if (effRadius <= 0) effRadius = target();
        safety();
    }

    public void testBolt() {
        if (level instanceof ServerLevel sl) bolt(sl);
    }

    void bolt(ServerLevel sl) {
        send(sl, makeBolt(sl));
    }

    void send(ServerLevel sl, StasisNet.Bolt b) {
        if (b.hush()) testHushBolts++;
        else testLoudBolts++;
        StasisNet.sendBolt(sl, b);
    }

    StasisNet.Bolt makeBolt(ServerLevel sl) {
        var rnd = sl.getRandom();
        double r = radius();
        double ux = rnd.nextGaussian(), uy = Math.abs(rnd.nextGaussian()) + 0.3, uz = rnd.nextGaussian();
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        double cx = worldPosition.getX() + 0.5, cy = worldPosition.getY() + 0.5, cz = worldPosition.getZ() + 0.5;
        double top = worldPosition.getY() + TowerBlock.HEIGHT + segments + 0.5;
        // no sound: the client's anti-sound cuts every other sound for the crack (client.AntiSound, hush)
        double sx = ux >= 0 ? stretch.e() : stretch.w(), sz = uz >= 0 ? stretch.s() : stretch.n();
        return new StasisNet.Bolt(cx + ux / ul * r * sx * 0.97, cy + uy / ul * r * 0.97, cz + uz / ul * r * sz * 0.97, cx, top, cz, rnd.nextInt(), true);
    }

    /**
     * The chance per tick that an overcharged tower throws a bolt outwards: by how far past its preferred range it's
     * pushed (over = radius / design radius - 1), about every 2 s at the full +25% (as 02f0b0d's comment said; the code
     * gave 0.1 a tick there, 2 a second, and one every 2 s at only +6%), about every 8 s at +6%; none within 1%.
     */
    public static double overBoltChance(double over) {
        return over > OVER_BOLT_MIN ? OVER_BOLT_MAX * over / (MAX_EXPAND - 1) : 0;
    }

    /** overBoltChance's figures (public for the GameTests): MAX a tick at the full +25% (about every 2 s), none within MIN. */
    public static final double OVER_BOLT_MAX = 0.025, OVER_BOLT_MIN = 0.01;

    /** A bolt from the mast top outwards, through the shield to the land beyond it (an overcharged tower: no hush). */
    void boltOut(ServerLevel sl) {
        send(sl, makeBoltOut(sl, false));
    }

    /** hush: a collapsing shield's last bolts may run outwards too, and those do cut the sound. */
    StasisNet.Bolt makeBoltOut(ServerLevel sl, boolean hush) {
        var rnd = sl.getRandom();
        double r = radius() * (1.05 + 0.3 * rnd.nextDouble());
        double a = rnd.nextDouble() * 2 * Math.PI;
        double cx = worldPosition.getX() + 0.5, cz = worldPosition.getZ() + 0.5;
        double top = worldPosition.getY() + TowerBlock.HEIGHT + segments + 0.5;
        double sx = Math.cos(a) >= 0 ? stretch.e() : stretch.w(), sz = Math.sin(a) >= 0 ? stretch.s() : stretch.n();
        int tx = (int) Math.floor(cx + Math.cos(a) * r * sx), tz = (int) Math.floor(cz + Math.sin(a) * r * sz);
        double ty = sl.hasChunkAt(new BlockPos(tx, 0, tz))
            ? sl.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, tx, tz) : worldPosition.getY();
        return new StasisNet.Bolt(cx, top, cz, tx + 0.5, ty, tz + 0.5, rnd.nextInt(), hush);
    }

    /** The end of a collapse: the field goes, and its last moment (a few bolts mid-strike) stays as the remnant. */
    void freeze(ServerLevel sl, double c) {
        var rnd = sl.getRandom();
        java.util.List<StasisNet.Bolt> last = new java.util.ArrayList<>();
        // (three: the shader takes 150 bolt points, about 36 per held bolt)
        last.add(makeBolt(sl));
        last.add(makeBolt(sl));
        last.add(rnd.nextBoolean() ? makeBoltOut(sl, true) : makeBolt(sl));
        last.forEach(b -> send(sl, b));
        Remnant rem = new Remnant(radius(), collapseSeed, c, dropout, side, sl.getGameTime(), java.util.List.copyOf(last), stretch);
        stop(sl);
        // where time runs without the field (the spawn area, land the stillness hasn't reached, a lull), nothing is left
        // frozen: the bolts strike and are gone (λ-Nero: a tower depowered in a safe area still held its lightning).
        // Land, not Steady as for the tower's own upkeep: the remnant is kept and drawn for good, so a deep drifting over
        // running spread land mustn't leave one
        remnant = Stasis.isRunningLand(sl, worldPosition) ? null : rem;
        setChanged();
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        StasisDelvers.LOG.info("Stasis tower at {}: the collapse froze at {}", worldPosition.toShortString(), String.format("%.2f", c));
    }

    void start(ServerLevel sl) {
        ruined = false;   // (a ruin that runs is a tower again: read and drawn from the next tick)
        if (remnant != null) {
            remnant = null;
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        }
        effRadius = 0;
        effRadius = goalRadius();
        Field f = FieldData.get(sl).add(sl, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, radius(), false,
            StasisConfig.towerFieldRate);
        fieldId = f.id();
        updateStretch(sl);
        if (!stretch.isOne()) FieldData.get(sl).update(sl, fieldId, x -> x.withStretch(stretch));
        // start-up: visual only (Baughn); clients animate from formedAt, about 3 s, with a hum and a lock-on sound
        long now = sl.getGameTime();
        FieldData.get(sl).update(sl, fieldId, x -> x.withFormedAt(now));
        startedAt = now;
        sl.playSound(null, worldPosition, net.minecraft.sounds.SoundEvents.BEACON_ACTIVATE, net.minecraft.sounds.SoundSource.BLOCKS, 2.0F, 0.6F);
        state = State.RUNNING;
        accelRate = StasisConfig.towerFieldRate();   // (the accelerators speed it up from the next second)
        accelRetreat = false;
        failing = amber = dropout = 0;
        netAvg = 0;
        draining = false;
        Tickets.update(sl, this);
        StasisDelvers.LOG.info("Stasis tower at {} started: field {} r {}", worldPosition.toShortString(), fieldId, radius());
        FieldData.get(sl).get(fieldId).ifPresent(x -> GuideAdvancements.awardInside(sl, x, "guide/safe_harbour"));
    }

    void stop(ServerLevel sl) {
        if (fieldId != 0) FieldData.get(sl).remove(sl, fieldId);
        fieldId = 0;
        state = State.OFF;
        effRadius = 0;
        retreating = false;
        accelRate = StasisConfig.towerFieldRate();   // (a stopped tower draws nothing extra)
        accelRetreat = false;
        collapseTicks = 0;
        failing = amber = dropout = 0;
        Tickets.update(sl, this);
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel sl) TowerSpawns.report(sl, fieldId, TowerSpawns.Mode.NONE);
        if (level instanceof ServerLevel sl && state != State.OFF && !removedByUnload) stop(sl);
        if (!removedByUnload && node != null) {
            try {
                node.onBreakBlock();
            } catch (LinkageError e) {
                // (no EA)
            }
            node = null;
        }
        if (level != null && !level.isClientSide() && !removedByUnload) structure.release(level);
        if (level != null && level.isClientSide()) TowerClientHooks.removed(this);
        super.setRemoved();
    }

    private boolean removedByUnload;

    @Override
    public void onChunkUnloaded() {
        removedByUnload = true;
        super.onChunkUnloaded();
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putString("state", state.name());
        out.putInt("field", fieldId);
        out.putInt("segments", segments);
        out.putInt("collapse", collapseTicks);
        out.putInt("energy", store.amount());
        out.putDouble("failing", failing);
        if (locked) out.putBoolean("locked", true);
        if (ruined) out.putBoolean("ruined", true);
        if (coreDrop < 1) out.putDouble("coreDrop", coreDrop);
        out.putDouble("amber", amber);
        out.putDouble("dropout", dropout);
        out.putDouble("side", side);
        out.putDouble("collapseProgress", collapseProgress);
        out.putDouble("freezeAt", freezeAt);
        out.putDouble("collapseSpeed", collapseSpeed);
        if (!Double.isNaN(targetRadius)) out.putDouble("target", targetRadius);
        out.putBoolean("override", override);
        out.putDouble("radius", effRadius);
        out.putDouble("stretchE", stretch.e());
        out.putDouble("stretchS", stretch.s());
        out.putDouble("stretchW", stretch.w());
        out.putDouble("stretchN", stretch.n());
        out.putBoolean("retreating", retreating);
        out.putDouble("retreatRadius", retreatRadius);
        out.putDouble("accelRate", accelRate);
        out.putBoolean("accelRetreat", accelRetreat);
        out.putString("facing", facing.getSerializedName());
        if (remnant != null) {
            out.putDouble("remnantRadius", remnant.radius());
            out.putInt("remnantSeed", remnant.seed());
            out.putDouble("remnantCollapse", remnant.collapse());
            out.putDouble("remnantDropout", remnant.dropout());
            out.putDouble("remnantSide", remnant.side());
            out.putLong("remnantFrozeAt", remnant.frozeAt());
            var list = out.childrenList("remnantBolts");
            for (StasisNet.Bolt b : remnant.bolts()) {
                var o = list.addChild();
                o.putDouble("fx", b.fx());
                o.putDouble("fy", b.fy());
                o.putDouble("fz", b.fz());
                o.putDouble("tx", b.tx());
                o.putDouble("ty", b.ty());
                o.putDouble("tz", b.tz());
                o.putInt("seed", b.seed());
                o.putBoolean("hush", b.hush());
            }
        }
        structure.save(out);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        try {
            state = State.valueOf(in.getStringOr("state", "OFF"));
        } catch (IllegalArgumentException e) {
            state = State.OFF;
        }
        fieldId = in.getIntOr("field", 0);
        segments = in.getIntOr("segments", 0);
        collapseTicks = in.getIntOr("collapse", 0);
        store.setCapacity(Integer.MAX_VALUE);
        store.set(in.getIntOr("energy", 0));
        failing = in.getDoubleOr("failing", 0);
        locked = in.getBooleanOr("locked", false);
        ruined = in.getBooleanOr("ruined", false);
        coreDrop = in.getDoubleOr("coreDrop", 1);
        amber = in.getDoubleOr("amber", 0);
        dropout = in.getDoubleOr("dropout", 0);
        side = in.getDoubleOr("side", 0);
        collapseProgress = in.getDoubleOr("collapseProgress", 0);
        freezeAt = in.getDoubleOr("freezeAt", 0.5);
        collapseSpeed = in.getDoubleOr("collapseSpeed", freezeAt / 15);
        targetRadius = in.getDoubleOr("target", Double.NaN);
        override = in.getBooleanOr("override", false);
        effRadius = in.getDoubleOr("radius", 0);
        stretch = new Field.Stretch(in.getDoubleOr("stretchE", 1), in.getDoubleOr("stretchS", 1), in.getDoubleOr("stretchW", 1),
            in.getDoubleOr("stretchN", 1));
        var fd = net.minecraft.core.Direction.byName(in.getStringOr("facing", "south"));
        facing = fd != null && fd.getAxis().isHorizontal() ? fd : net.minecraft.core.Direction.SOUTH;
        retreating = in.getBooleanOr("retreating", false);
        retreatRadius = in.getDoubleOr("retreatRadius", 0);
        accelRate = Math.max(StasisConfig.towerFieldRate(), in.getDoubleOr("accelRate", StasisConfig.towerFieldRate()));
        accelRetreat = in.getBooleanOr("accelRetreat", false);
        double rr = in.getDoubleOr("remnantRadius", 0);
        remnant = rr <= 0 ? null : new Remnant(rr, in.getIntOr("remnantSeed", 0), in.getDoubleOr("remnantCollapse", 0.5),
            in.getDoubleOr("remnantDropout", 0), in.getDoubleOr("remnantSide", 0), in.getLongOr("remnantFrozeAt", 0L),
            in.childrenListOrEmpty("remnantBolts").stream().map(o -> new StasisNet.Bolt(o.getDoubleOr("fx", 0), o.getDoubleOr("fy", 0),
                o.getDoubleOr("fz", 0), o.getDoubleOr("tx", 0), o.getDoubleOr("ty", 0), o.getDoubleOr("tz", 0), o.getIntOr("seed", 0),
                o.getBooleanOr("hush", true))).toList(),   // (remnants saved before the flag: their bolts were a failing shield's)
            stretch);   // (the tower's: a ruin isn't rebuilt, so it is the remnant's)
        structure.load(in);
        if (level != null && level.isClientSide()) TowerClientHooks.updated(this);
    }

    /** The collapse's own pace and progress (0..1), and a lightning burst in progress (ticks). */
    double collapseProgress, collapseSpeed = 1.0 / 15;
    int boltBurst, collapseSeed;
    double freezeAt = 0.5;
    /** The shield's look (Field.amber, dropout, side), eased; dropout and side held through a collapse. */
    double amber, dropout, side;

    /**
     * What's left of a collapsed field (Baughn: the tower never sees zero charge; no moment passes where it would):
     * its last moment, stopped for good. Drawn by the client (Remnants) until the tower starts again or is broken.
     */
    public record Remnant(double radius, int seed, double collapse, double dropout, double side, long frozeAt, java.util.List<StasisNet.Bolt> bolts,
                          Field.Stretch stretch) {
    }

    Remnant remnant;

    public Remnant remnant() {
        return remnant;
    }

    /** Power coming in, W (an average over a few seconds), for the console. */
    double inAvgW;

    /** What each value of consoleState's v is (bug reports name them with this; keep it in step with consoleState). */
    public static final java.util.List<String> CONSOLE_NAMES = java.util.List.of("state", "stored_J", "max_J", "in_W", "draw_W",
        "weather_factor", "preferred_radius", "min_radius", "max_radius", "target_radius", "radius_now", "goal_radius", "override",
        "target_by_signal", "retreating", "carry_radius", "failing", "locked", "feeding_from_asker", "kJ_fed", "accelerator_step",
        "accelerator_rate", "field_rate", "suit_J", "suit_max_J", "batteries_J", "feed_reserve");

    /** The console's readout (StasisNet.ConsoleState). */
    public StasisNet.ConsoleState consoleState() {
        return consoleState(null);
    }

    /** ... plus, for the player asking: locked (17), feeding from them (18), kJ fed so far (19); then the accelerators'
     *  setting (20: step, -1 without one), the rate it asks for (21) and the rate the field runs at (22); then the asker's
     *  worn suit charge and store (23, 24, J), their carried batteries (25, J) and the share a feed leaves in each piece
     *  (26: 0.25 on a running tower, 0 on a dead one; λ-Nero: show the suit's charge while it feeds the tower). */
    public StasisNet.ConsoleState consoleState(@org.jspecify.annotations.Nullable ServerPlayer asker) {
        double r = radius();
        java.util.List<Double> v = java.util.List.of((double) state.ordinal(), storedJ(), storeMaxJ(), inAvgW,
            drawW(r), weatherFactor(), designRadius(), minRadius(), maxRadius(), target(),
            state == State.OFF ? 0 : r, goalRadius(), override ? 1.0 : 0.0, signalSet ? 1.0 : 0.0, retreating ? 1.0 : 0.0, carryRadius(),
            failing, locked ? 1.0 : 0.0, asker != null && asker.getUUID().equals(feeder) ? 1.0 : 0.0, fed / 1000);
        int step = level == null ? -1 : TemporalAcceleratorBlock.step(level, worldPosition);
        v = new java.util.ArrayList<>(v);
        v.add((double) step);
        v.add(step < 0 ? StasisConfig.towerFieldRate() : TemporalAcceleratorBlock.rate(step));
        v.add(state == State.RUNNING ? accelRate : 0.0);
        double[] suit = asker == null ? new double[3] : Suits.charge(asker);
        v.add(suit[0]);
        v.add(suit[1]);
        v.add(suit[2]);
        v.add(asker != null && asker.getUUID().equals(feeder) ? (feedingDead ? 0 : FEED_RESERVE) : state == State.OFF ? 0 : FEED_RESERVE);
        return new StasisNet.ConsoleState(worldPosition, v, structureLine());
    }

    /** Set while a signal cable feeds the input side (the console's target buttons yield to it). */
    boolean signalSet;

    /** Tests: does the radius follow the signal input? */
    public boolean signalSetForTests() {
        return signalSet;
    }
    /** The console's side (Baughn: input on its left, output on its right); set when the core forms. */
    net.minecraft.core.Direction facing = net.minecraft.core.Direction.SOUTH;
    TowerSignalNode node;

    public int fieldId() {
        return fieldId;
    }

    public net.minecraft.core.Direction facing() {
        return facing;
    }

    /** Twice a second: the EA signal sides (TowerSignalNode). */
    void signals(ServerLevel sl) {
        try {
            if (node == null || node.isDestructing()) node = TowerSignalNode.attach(sl, worldPosition, facing);
            if (node == null) return;
            double share = storedJ() / Math.max(1, storeMaxJ());
            node.outProc.setOutputNormalizedSafe(Math.max(0, Math.min(1, share)));
            boolean fed = node.inputAttached(sl, worldPosition, facing);
            if (fed) {
                double v = node.in.getNormalized();
                targetRadius = minRadius() + (maxRadius() - minRadius()) * v;
            }
            if (fed != signalSet) {
                signalSet = fed;
                setChanged();
            }
        } catch (LinkageError e) {
            // (no EA: no signal sides)
        }
    }

    /** What the tower will draw at its target radius (Baughn: known before it's powered), e.g. "4.30kW" (EA's Meters). */
    String drawText() {
        return mods.eln.api.Meters.watts(drawW(target()));
    }

    String structureLine() {
        TowerStructure s = structure;
        return switch (s.status) {
            case NONE -> "No mast yet: stack Stasis Tower Poles on the core's top (each widens the field); poles off the mast "
                + "make booms. Feed power into any face.";
            case WAITING, BUILDING -> "Building the tower...";
            // (the draw and the ladder first, the booms' longer text last: the console shows three lines of this, and the
            // draw at the end was cut off behind the booms' text; AdventurAgent's client look 2026-11-22)
            case OK -> "Tower: " + (s.layout == null ? "" : "mast " + (s.layout.H() - TowerBlock.HEIGHT) + " poles, ") + "draw " + drawText()
                + (s.ladderTop > 0 ? ", ladder to y+" + s.ladderTop : "") + "."
                + (s.layout == null ? "" : " " + TowerBooms.text(s.layout, StasisConfig.towerBoomStretch));
            case INVALID -> "Tower layout not allowed: " + s.message;
            case REFUSED -> "Tower refused: " + s.message;
            case FAILED -> "Tower could not be built (see the server log).";
        };
    }

    /** What right-clicking the core says: the field, the store, the structure, and what to do next. */
    public net.minecraft.network.chat.Component statusText() {
        double r = radius(), stored = storedJ(), max = storeMaxJ();
        StringBuilder sb = new StringBuilder("Stasis tower: ");
        sb.append(switch (state) {
            case OFF -> stored >= 0.5 * max ? "starting" : "off, starts when half charged";
            case RUNNING -> "field up, radius " + (int) r;
            case COLLAPSING -> "COLLAPSING";
        });
        sb.append(String.format(". Charge %.0f %% (%s of %s), draw %s", 100 * stored / Math.max(1, max), mods.eln.api.Meters.joules(stored),
            mods.eln.api.Meters.joules(max), mods.eln.api.Meters.watts(drawW(r))));
        // (the draw shows what a deep adds, unexplained: Baughn wants no messages about deeps)
        sb.append(". ").append(structureLine());
        TowerStructure s = structure;
        boolean bad = s.status == TowerStructure.Status.INVALID || s.status == TowerStructure.Status.REFUSED || s.status == TowerStructure.Status.FAILED;
        return net.minecraft.network.chat.Component.literal(sb.toString()).withStyle(bad ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.WHITE);
    }

    /** Is this the tower (the bottom centre of a formed core), not just a core block? */
    public boolean isMaster() {
        var s = getBlockState();
        return s.is(StasisRegistry.TOWER.get()) && s.getValue(TowerBlock.CELL) == TowerBlock.MASTER;
    }

    /** The core fell apart: no field, the poles back to survey poles, no tower (the store is kept). */
    void unform() {
        if (!(level instanceof ServerLevel sl)) return;
        if (state != State.OFF) stop(sl);
        structure.release(level);
        structure.reset();
        setChanged();
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
    }

    /** Fill the store (the spawn cottage's tower starts running at once). */
    public void fillStore() {
        resize();
        store.set(storeCapacity());
        sized = true;
        setChanged();
    }

    /** For tests and the tower's own chunk loading. */
    public SimpleEnergyHandler energy() {
        return store;
    }
}
