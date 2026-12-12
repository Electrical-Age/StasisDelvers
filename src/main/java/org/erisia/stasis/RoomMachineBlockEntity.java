package org.erisia.stasis;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;

import java.util.ArrayDeque;

/**
 * A riftstone room's machine: the chronal accelerator's and the chronal damper's shared part (λ-Nero, variant B;
 * notes/timestop/ACCEL-DESIGN.md; the damper: Baughn 2026-12-05). Every 2 s (and when its setting changes) it flood-fills from each of its sides through everything that isn't chronal casing (the block tag
 * stasisdelvers:chronal_casing: riftstone, refined riftstone, accelerators, riftstone glass, and riftstone doors while
 * shut), 6-connected, within a 16-block span;
 * the side that stays sealed is the room. A room may hold MAX_PLAIN blocks walled in plain riftstone, up to
 * MAX_REFINED all refined (in proportion to the refined share of its walls). It holds the room at its setting while it
 * can pay W_PER_BLOCK x volume x drawFactor(rate) (refined walls take off up to half) W from its FE store, else at the
 * nearest setting toward plain time the store carries, or not at all (Rooms).
 */
public abstract class RoomMachineBlockEntity extends BlockEntity implements AcceleratorLevers.Lever {
    public static final TagKey<Block> CASING = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "chronal_casing"));
    static final int MAX_PLAIN = 512, MAX_REFINED = 1728, SPAN = 16;
    /** Draw per block of room at drawFactor 1 (W); FE per J is the tower's (TowerBlockEntity.FE_PER_J, EA's 4/3). */
    static final double W_PER_BLOCK = 2;
    /** The store holds this many seconds of the draw at the top setting. */
    static final double STORE_SECONDS = 10;

    /** The last fill: the room (null if none), or why not, and the refined share of its walls. */
    Rooms.Room shape;
    String why = "not checked yet";
    double refined;
    /** The rate it holds the room at now (on), else none. */
    boolean on;
    double running;
    private int ticks;

    final Store store = new Store();
    int leverFace = AcceleratorLevers.DEFAULT_FACE;

    @Override
    public int leverFace() {
        return leverFace;
    }

    @Override
    public void setLeverFace(int face) {
        leverFace = face;
        setChanged();
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public net.minecraft.nbt.CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
        return saveCustomOnly(registries);
    }

    final class Store extends SimpleEnergyHandler {
        Store() {
            super(1, Integer.MAX_VALUE, 0);
        }

        /** Size the store to the room (never below what it holds: a room that hasn't been filled yet has no size). */
        void size() {
            capacity = Math.max(Math.max(1000, energy), (int) Math.ceil(drawW(block().rate(block().maxStep())) * STORE_SECONDS * TowerBlockEntity.FE_PER_J));
        }

        void fill() {
            energy = capacity;
            setChanged();
        }

        void load(int fe) {
            energy = Math.max(0, fe);
            capacity = Math.max(capacity, energy);
        }

        int amount() {
            return energy;
        }

        boolean take(int fe) {
            if (energy < fe) return false;
            energy -= fe;
            return true;
        }

        @Override
        public int insert(int amount, net.neoforged.neoforge.transfer.transaction.TransactionContext transaction) {
            size();
            return super.insert(amount, transaction);
        }

        @Override
        protected void onEnergyChanged(int previousAmount) {
            setChanged();
        }
    }

    protected RoomMachineBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    RoomMachineBlock block() {
        return (RoomMachineBlock) getBlockState().getBlock();
    }

    int step() {
        return getBlockState().getValue(block().stepProperty());
    }

    /** The draw at a rate per W_PER_BLOCK and block of room: the accelerator's rate², the damper's (Baughn). */
    abstract double drawFactor(double rate);

    public SimpleEnergyHandler energy() {
        return store;
    }

    /** The setting's rate. */
    double want() {
        return block().rate(step());
    }

    /** The room's draw (W) at a rate. */
    public double drawW(double rate) {
        if (shape == null) return 0;
        return W_PER_BLOCK * shape.volume() * drawFactor(rate) * (1 - 0.5 * refined);
    }

    /**
     * Ticks of a setting's draw the store must hold to start the room or move it to a costlier setting. And after power
     * ran short (it fell back below its setting, or stopped), it waits HOLD_TICKS before it starts or steps up again,
     * twice as long after each shortage (up to MAX_HOLD_TICKS) until the lever moves. Without these, an input between
     * two settings' draws flipped the room between them every tick (review 2026-12-05): a packet, a re-mesh and a
     * relight each time, and for a damper a player's freezing grace renewed on every stop. (Measuring the input instead
     * failed: a full store takes only what the room uses, so the supply can't be seen.)
     */
    static final int STEP_UP_TICKS = 40, HOLD_TICKS = 1200, MAX_HOLD_TICKS = 12000;
    /** The shortage hold-off (memory only: a reload starts afresh), and the setting it was for. */
    private long holdUntil;
    private int holdTicks, holdStep = -1;

    /** FE a tick at a rate. */
    int feAt(double rate) {
        return (int) Math.ceil(drawW(rate) / 20 * TowerBlockEntity.FE_PER_J);
    }

    void serverTick(ServerLevel sl) {
        if (ticks++ % 40 == 0) refill(sl);
        if (step() != holdStep) {   // (the lever moved: a fresh try)
            holdStep = step();
            holdTicks = 0;
            holdUntil = 0;
        }
        long now = sl.getGameTime();
        boolean nextOn = false;
        double next = 1;
        double nowW = on ? drawW(running) : -1;
        if (shape != null) {
            // the setting, else the next one toward plain time the store carries (the lowest step that still holds a room);
            // starting, or a costlier setting than now, only with STEP_UP_TICKS of it in store and no shortage hold-off
            for (int s = step(); s >= block().lowestStep(); s--) {
                double r = block().rate(s);
                int fe = feAt(r);
                if (drawW(r) > nowW && (store.amount() < fe * STEP_UP_TICKS || now < holdUntil)) continue;
                if (store.take(fe)) {
                    nextOn = true;
                    next = r;
                    break;
                }
            }
        }
        // power ran short: it ran, and now runs cheaper than before but not at its setting, or not at all (with a room)
        if (on && shape != null && step() >= block().lowestStep() && (!nextOn || drawW(next) < nowW && next != want())) {
            holdTicks = holdTicks == 0 ? HOLD_TICKS : Math.min(MAX_HOLD_TICKS, holdTicks * 2);
            holdUntil = now + holdTicks;
        }
        if (nextOn != on || nextOn && next != running) {
            on = nextOn;
            running = next;
            publish(sl);
        }
    }

    /** Fill again (and publish if the room changed). */
    public void refill(ServerLevel sl) {
        Rooms.Room before = shape;
        fill(sl);
        store.size();
        if (shape == null || before == null || !shape.sameShape(before)) publish(sl);
    }

    void publish(ServerLevel sl) {
        boolean lit = on && shape != null;
        Rooms.put(sl, worldPosition.asLong(), lit ? withRate(shape, running) : null);
        BlockState st = getBlockState();
        if (st.getValue(RoomMachineBlock.LIT) != lit) sl.setBlock(worldPosition, st.setValue(RoomMachineBlock.LIT, lit), Block.UPDATE_CLIENTS);
    }

    static Rooms.Room withRate(Rooms.Room r, double rate) {
        return new Rooms.Room(r.key(), r.x0(), r.y0(), r.z0(), r.sx(), r.sy(), r.sz(), r.bits(), rate);
    }

    /** Testing: set what the store holds (FE). */
    public void testSetStore(int fe) {
        store.size();
        store.load(fe);
    }

    /** Testing (/stasis room charge): fill the store. */
    public void testFill() {
        store.size();
        store.fill();
    }

    /**
     * What a click shows, as one sentence: the setting the lever now holds and what the room does with it, or why there's
     * no room. One sentence, not the setting followed by a status that repeated it ("stopped ... at stopped"; Baughn chose
     * this, consolidation 2026-12-12 D8; wording by Neon). The machine's name and the walls' refined share are left out:
     * the player is looking at the machine, and the draw already shows what refined walls save.
     */
    public String status() {
        String set = RoomMachineBlock.rateText(want());
        if (shape == null) return (step() < block().lowestStep() ? "Off" : "Set to " + set) + " \u2014 " + Character.toLowerCase(why.charAt(0)) + why.substring(1) + ".";
        int vol = shape.volume();
        if (step() < block().lowestStep()) return String.format("Off \u2014 %d-block room.", vol);
        String draw = mods.eln.api.Meters.watts(drawW(want()));
        String stored = String.format("%.0f s stored", store.amount() / Math.max(1e-9, drawW(want()) * TowerBlockEntity.FE_PER_J));
        if (on) {
            if (running <= 0 && want() <= 0) return String.format("Time stopped in %d blocks \u2014 %s, %s.", vol, draw, stored);
            if (running == want()) return String.format("Running at %s in %d blocks \u2014 %s, %s.", set, vol, draw, stored);
            // (short of power for its setting: serverTick runs it at the nearest cheaper setting its store carries. The
            // draw is the setting's, so it says "needs"; a damper only falls back towards plain time, so never stopped here)
            return String.format("Set to %s, now at %s in %d blocks \u2014 needs %s, %s.", set, RoomMachineBlock.rateText(running), vol, draw, stored);
        }
        double low = block().rate(block().lowestStep());
        if (store.amount() < feAt(low) * STEP_UP_TICKS) return String.format("Set to %s, no power \u2014 needs %s.", set, draw);
        if (level != null && level.getGameTime() < holdUntil)
            return String.format("Set to %s, power ran short \u2014 retrying in %d s, needs %s.", set, (holdUntil - level.getGameTime()) / 20, draw);
        return String.format("Set to %s, starting in %d blocks \u2014 %s, %s.", set, vol, draw, stored);
    }

    public static int maxVolumeForTests(double refined) {
        return maxVolume(refined);
    }

    static int maxVolume(double refined) {
        return (int) Math.round(MAX_PLAIN + (MAX_REFINED - MAX_PLAIN) * refined);
    }

    /** Flood-fill from each side; the first that stays sealed is the room. */
    void fill(ServerLevel sl) {
        shape = null;
        why = "No sealed riftstone room against it";
        for (Direction d : Direction.values()) {
            BlockPos start = worldPosition.relative(d);
            if (casing(sl, start)) continue;
            String err = fillFrom(sl, start);
            if (err == null) return;
            if (!err.startsWith("Not sealed")) why = err;
        }
    }

    static boolean casing(ServerLevel sl, BlockPos p) {
        return casing(sl.getBlockState(p));
    }

    /** Chronal casing: the tag, and a riftstone door only while it's shut (an open door lets the room out). */
    static boolean casing(BlockState s) {
        if (!s.is(CASING)) return false;
        return !s.hasProperty(net.minecraft.world.level.block.DoorBlock.OPEN) || !s.getValue(net.minecraft.world.level.block.DoorBlock.OPEN);
    }

    /** Fill from start; null when it found a sealed room (shape set), else why not. */
    private String fillFrom(ServerLevel sl, BlockPos start) {
        int n = 2 * SPAN - 1, base = SPAN - 1;   // (a box round start that any room within the span fits)
        java.util.BitSet seen = new java.util.BitSet(n * n * n);
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        q.add(start);
        seen.set(idx(base, base, base, n));
        int count = 0, walls = 0, refinedWalls = 0;
        int minX = start.getX(), minY = start.getY(), minZ = start.getZ(), maxX = minX, maxY = minY, maxZ = minZ;
        java.util.BitSet wallSeen = new java.util.BitSet();
        java.util.List<BlockPos> cells = new java.util.ArrayList<>();
        while (!q.isEmpty()) {
            BlockPos p = q.poll();
            if (!sl.isLoaded(p)) return "Not sealed: it reaches unloaded land";
            if (++count > MAX_REFINED) return "Not sealed (or over " + MAX_REFINED + " blocks)";
            cells.add(p);
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
            if (maxX - minX >= SPAN || maxY - minY >= SPAN || maxZ - minZ >= SPAN) return "Not sealed (or wider than " + SPAN + " blocks)";
            for (Direction d : Direction.values()) {
                BlockPos o = p.relative(d);
                int lx = o.getX() - start.getX() + base, ly = o.getY() - start.getY() + base, lz = o.getZ() - start.getZ() + base;
                if (lx < 0 || ly < 0 || lz < 0 || lx >= n || ly >= n || lz >= n) return "Not sealed (or wider than " + SPAN + " blocks)";
                int i = idx(lx, ly, lz, n);
                BlockState s = sl.getBlockState(o);
                if (casing(s)) {
                    if (!wallSeen.get(i)) {
                        wallSeen.set(i);
                        walls++;
                        if (s.is(StasisRegistry.REFINED_RIFTSTONE.get())) refinedWalls++;
                    }
                    continue;
                }
                if (seen.get(i)) continue;
                seen.set(i);
                q.add(o);
            }
        }
        double share = walls == 0 ? 0 : refinedWalls / (double) walls;
        int max = maxVolume(share);
        if (count > max) return String.format("Room of %d blocks: too big for its walls (max %d; refined riftstone allows more)", count, max);
        int sx = maxX - minX + 1, sy = maxY - minY + 1, sz = maxZ - minZ + 1;
        long[] bits = new long[(sx * sy * sz + 63) >> 6];
        for (BlockPos c : cells) {
            int i = ((c.getY() - minY) * sz + (c.getZ() - minZ)) * sx + (c.getX() - minX);
            bits[i >> 6] |= 1L << (i & 63);
        }
        refined = share;
        shape = new Rooms.Room(worldPosition.asLong(), minX, minY, minZ, sx, sy, sz, bits, 1);
        return null;
    }

    private static int idx(int x, int y, int z, int n) {
        return (y * n + z) * n + x;
    }

    @Override
    public void setRemoved() {
        if (level instanceof ServerLevel sl) Rooms.put(sl, worldPosition.asLong(), null);
        super.setRemoved();
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putInt("energy", store.amount());
        out.putInt("lever", leverFace);
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        store.load(in.getIntOr("energy", 0));
        leverFace = in.getIntOr("lever", AcceleratorLevers.DEFAULT_FACE);
    }
}
