package org.erisia.stasis;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;

/**
 * A block entity's FE store: insert-only from outside, and what goes in marks the block entity changed. What takes energy
 * out, and what else an insert does, is each machine's own.
 */
public abstract class BlockEntityStore extends SimpleEnergyHandler {
    private final BlockEntity owner;

    protected BlockEntityStore(BlockEntity owner, int capacity) {
        super(capacity, Integer.MAX_VALUE, 0);
        this.owner = owner;
    }

    public int amount() {
        return energy;
    }

    public int capacity() {
        return capacity;
    }

    /** Resize the store; what no longer fits is lost. */
    void setCapacity(int c) {
        capacity = Math.max(1, c);
        if (energy > capacity) energy = capacity;
    }

    @Override
    protected void onEnergyChanged(int previousAmount) {
        owner.setChanged();
    }
}
