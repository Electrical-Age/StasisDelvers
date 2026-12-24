package org.erisia.stasis;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The rift crystals' save: the chunks whose faces next door were looked at ("sides"), absent in older saves. */
class CrystalsSaveTest {
    @Test
    void keepsSidesAndReadsOlderSaves() {
        Crystals.Data d = new Crystals.Data();
        d.swept.add(1L);
        d.swept.add(2L);
        d.sides.add(1L);
        CompoundTag t = (CompoundTag) Crystals.Data.CODEC.encodeStart(NbtOps.INSTANCE, d).getOrThrow();
        Crystals.Data back = Crystals.Data.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
        assertEquals(Set.of(1L, 2L), back.swept);
        assertEquals(Set.of(1L), back.sides);
        t.remove("sides");
        Crystals.Data old = Crystals.Data.CODEC.parse(NbtOps.INSTANCE, t).getOrThrow();
        assertEquals(Set.of(1L, 2L), old.swept);
        assertEquals(Set.of(), old.sides, "looked at once more");
    }
}
