package org.erisia.stasis.compat.trainmod;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;
import org.erisia.stasis.TowerBlockEntity;
import org.ja4.trainmod.api.RailcarType;

/**
 * The Field Wagon Dock's store and charger (Baughn 2026-12-06). It takes FE from outside like the tower (insert-only,
 * TowerBlockEntity.FE_PER_J) into a 32 kJ store, and every second hands a field wagon beside it (within 3 blocks
 * across, 2 up) up to CHARGE_W, only while trainmod says the wagon's whole consist stands settled
 * (RailcarType.stationaryForTransfer). Several wagons at one dock share its CHARGE_W, first found first.
 */
public class FieldWagonDockBlockEntity extends BlockEntity {
    /** The most it charges wagons at (W). */
    public static final double CHARGE_W = 1600;
    /** Its store (J): 20 s at CHARGE_W, so a short gap in the supply doesn't stop the charge. */
    public static final double STORE_J = 32_000;
    /** Charges once a second (game time). */
    static final int PERIOD = 20;

    final Store store = new Store();

    final class Store extends SimpleEnergyHandler {
        Store() {
            super((int) Math.ceil(STORE_J * TowerBlockEntity.FE_PER_J), Integer.MAX_VALUE, 0);
        }

        int amount() {
            return energy;
        }

        void put(int fe) {
            energy = Math.max(0, Math.min(capacity, fe));
            setChanged();
        }

        @Override
        protected void onEnergyChanged(int previousAmount) {
            setChanged();
        }
    }

    public FieldWagonDockBlockEntity(BlockPos pos, BlockState state) {
        super(FieldWagon.DOCK_ENTITY.get(), pos, state);
    }

    public SimpleEnergyHandler energy() {
        return store;
    }

    /** Ticks it has run (not saved). */
    private int ticks;

    void serverTick(ServerLevel level) {
        // (its own count, not game time: in a slow field its ticks follow the field's schedule, and a game-time
        // multiple could fall on skipped ticks every time; it charges at the field's share of 1.6 kW there)
        if (++ticks % PERIOD != 0 || store.amount() <= 0) return;
        double budget = Math.min(CHARGE_W * PERIOD / 20, store.amount() / TowerBlockEntity.FE_PER_J);
        AABB box = new AABB(worldPosition).inflate(3, 0, 3).expandTowards(0, 2, 0);
        for (Entity car : FieldWagon.WAGON.find(level, box)) {
            if (budget <= 0) break;
            if (!RailcarType.stationaryForTransfer(car)) continue;
            CompoundTag s = FieldWagon.WAGON.state(car).orElse(null);
            if (s == null) continue;
            double e = FieldWagon.energy(s);
            double give = Math.min(budget, FieldWagon.CAPACITY - e);
            if (give <= 0) continue;
            s.putDouble(FieldWagon.ENERGY, e + give);
            budget -= give;
            store.put(store.amount() - (int) Math.ceil(give * TowerBlockEntity.FE_PER_J));
        }
    }

    /** Testing: what the store holds (FE). */
    public int stored() {
        return store.amount();
    }

    /** Testing: set what the store holds (FE). */
    public void testSetStore(int fe) {
        store.put(fe);
    }

    @Override
    protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        out.putInt("energy", store.amount());
    }

    @Override
    protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        store.put(in.getIntOr("energy", 0));
    }
}
