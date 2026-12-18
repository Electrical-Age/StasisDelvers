package org.erisia.stasis;

import mods.eln.item.electricalinterface.IItemEnergyBattery;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Suits that let a player move in stopped land: {@link TimeSuit} pieces with charge left. In the plain Grey a chest
 * piece is enough (λ-Nero, Baughn 2026-10-18); in mist, deeps and near rifts each missing piece makes it worse
 * (Freezing: faster drain, and the freeze creeps in).
 */
public final class Suits {
    private Suits() {
    }

    /** Is this stack a time-suit piece that holds charge (a TimeSuit that is an EA item battery)? Public for the
     *  client's suit gauge. */
    public static boolean isSuitPiece(ItemStack s) {
        return s.getItem() instanceof TimeSuit && s.getItem() instanceof IItemEnergyBattery;
    }

    static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** The suit piece in a slot: the armour worn there; for the chest, a rift pendant with charge left in the necklace
     *  slot when no suit chest piece is worn (RiftPendantItem: a Delver chest piece without the armour). */
    static ItemStack piece(ServerPlayer p, EquipmentSlot slot) {
        ItemStack s = p.getItemBySlot(slot);
        // (an empty chest piece doesn't block it: AdventurAgent died with a flat Delver chest and a fresh pendant)
        if (slot == EquipmentSlot.CHEST && !(isSuitPiece(s) && ((IItemEnergyBattery) s.getItem()).getEnergy(s) > 0)) {
            ItemStack pendant = CuriosCompat.pendant(p);
            if (!pendant.isEmpty()) return pendant;
        }
        return s;
    }

    /**
     * Why a worn suit doesn't protect (null: it does, or no suit pieces at all). Shown to the player in stopped land, so
     * a missing or empty piece isn't a silent death (softlock audit 7).
     */
    static String problem(ServerPlayer p) {
        int pieces = 0;
        for (EquipmentSlot slot : ARMOR) if (piece(p, slot).getItem() instanceof TimeSuit) pieces++;
        if (pieces == 0) return null;
        ItemStack chest = piece(p, EquipmentSlot.CHEST);
        if (!(chest.getItem() instanceof TimeSuit)) return "Suit incomplete: no chest piece";
        if (!working(p, 1).contains(EquipmentSlot.CHEST)) return "Suit piece out of charge: " + chest.getHoverName().getString();
        return null;
    }

    /**
     * The worn pieces that can pay their share of one tick's draw (x factor), the share counted over those pieces only:
     * an empty piece counts as not worn (Baughn: an empty piece should not be worse than not wearing it; it used to
     * switch the whole suit off with charge left in the chest piece). Empty without a working chest piece: no suit.
     */
    static java.util.EnumSet<EquipmentSlot> working(ServerPlayer p, double factor) {
        var set = java.util.EnumSet.noneOf(EquipmentSlot.class);
        for (EquipmentSlot slot : ARMOR) if (isSuitPiece(piece(p, slot))) set.add(slot);
        // dropping a piece raises the others' share, which may drop another: at most 4 rounds
        for (boolean changed = true; changed && !set.isEmpty(); ) {
            changed = false;
            double f = factor * 4.0 / set.size();
            for (var it = set.iterator(); it.hasNext(); ) {
                ItemStack s = piece(p, it.next());
                if (((IItemEnergyBattery) s.getItem()).getEnergy(s) < f * ((TimeSuit) s.getItem()).stasisDraw(s) / 20.0) {
                    it.remove();
                    changed = true;
                }
            }
        }
        if (!set.contains(EquipmentSlot.CHEST)) set.clear();
        return set;
    }

    /** Each worn piece carries the draw of the missing ones too (Baughn: the same or worse drain in all cases; a partial
     *  suit is for other armour and enchantments, not to economise): 4 / worn pieces. */
    static double share(ServerPlayer p) {
        int worn = 4 - missing(p);
        return worn == 0 ? 1 : 4.0 / worn;
    }

    /** Suit pieces not worn, or worn empty (0..4; a chest piece alone: 3). */
    static int missing(ServerPlayer p) {
        int n = 0;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack s = piece(p, slot);
            if (!isSuitPiece(s) || empty(s)) n++;
        }
        return n;
    }

    /** A piece's charge below EMPTY_TICKS ticks of its own draw counts as none. */
    static final double EMPTY_TICKS = 48;

    /**
     * Is a worn suit piece empty? protect() leaves a drained piece a residue below one tick's share (never exactly 0),
     * which 'energy <= 0' never saw: such a piece counted as worn and charged (the review of 2026-11-27).
     */
    static boolean empty(ItemStack s) {
        return !isSuitPiece(s)
            || ((IItemEnergyBattery) s.getItem()).getEnergy(s) < EMPTY_TICKS * ((TimeSuit) s.getItem()).stasisDraw(s) / 20.0;
    }

    /** The worn suit pieces that are empty (empty()), as bits head to feet. */
    static int flat(ServerPlayer p) {
        int bits = 0;
        for (int i = 0; i < ARMOR.length; i++) {
            ItemStack s = piece(p, ARMOR[i]);
            if (isSuitPiece(s) && empty(s)) bits |= 1 << i;
        }
        return bits;
    }

    /** The slots' words for a piece not worn or flat (weakPieces). */
    static final String[] SLOT_WORDS = {"helmet", "chest piece", "leggings", "boots"};

    /** The suit's weak pieces, head to feet: "no boots" for one not worn, "boots empty" for one flat (flat()); slot words,
     *  not item names: the action bar has room for four of them. */
    static java.util.List<String> weakPieces(ServerPlayer p) {
        java.util.List<String> out = new java.util.ArrayList<>();
        int flat = flat(p);
        for (int i = 0; i < ARMOR.length; i++) {
            ItemStack s = piece(p, ARMOR[i]);
            if (!isSuitPiece(s)) out.add("no " + SLOT_WORDS[i]);
            else if ((flat & 1 << i) != 0) out.add(SLOT_WORDS[i] + " empty");
        }
        return out;
    }

    /** Seconds of protection left at drain multiplier `factor` (Freezing.drainFactor): the emptiest piece (a full
     *  charged suit assumed). */
    static double secondsLeft(ServerPlayer p, double factor) {
        double left = Double.MAX_VALUE;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack s = piece(p, slot);
            // (an empty piece counts as not worn: it doesn't end the suit)
            if (!isSuitPiece(s)) continue;
            TimeSuit t = (TimeSuit) s.getItem();
            if (t.stasisDraw(s) > 0 && !empty(s))
                left = Math.min(left, ((IItemEnergyBattery) s.getItem()).getEnergy(s) / (t.stasisDraw(s) * share(p) * factor));
        }
        return left;
    }

    /** J per durability point the advanced (stasis) suit spends to repair itself (Baughn: self-repair on power, as E-Coal). */
    static final double REPAIR_J = 500;

    /**
     * Once a second: suit pieces top themselves up from batteries carried in the inventory (EA portable batteries and
     * the like; Baughn: both suits run off inventory batteries), and the advanced suit repairs itself on power.
     */
    static void tick(ServerPlayer p) {
        GuideAdvancements.suits(p);
        if (p.tickCount % 20 != 0 || p.isSpectator()) return;
        // what the pieces want this second, and what the inventory's batteries can give
        java.util.List<ItemStack> pieces = new java.util.ArrayList<>();
        double[] want = new double[4];
        for (EquipmentSlot slot : ARMOR) {
            ItemStack s = piece(p, slot);
            if (!isSuitPiece(s)) continue;
            IItemEnergyBattery b = (IItemEnergyBattery) s.getItem();
            want[pieces.size()] = Math.max(0, Math.min(b.getEnergyMax(s) - b.getEnergy(s), b.getChargePower(s)));
            pieces.add(s);
        }
        java.util.List<Cell> carried = carried(p);
        double supply = supply(carried);
        // share it evenly (water-filling), so every piece gets charge at once: a suit protects only when all have some
        double[] give = new double[pieces.size()];
        double left = supply;
        for (int round = 0; round < 4 && left > 1e-6; round++) {
            int open = 0;
            for (int k = 0; k < give.length; k++) if (want[k] - give[k] > 1e-6) open++;
            if (open == 0) break;
            double share = left / open;
            for (int k = 0; k < give.length; k++) {
                double g = Math.min(share, want[k] - give[k]);
                if (g > 0) { give[k] += g; left -= g; }
            }
        }
        takeCarried(carried, supply - left);
        for (int k = 0; k < pieces.size(); k++) {
            ItemStack s = pieces.get(k);
            IItemEnergyBattery b = (IItemEnergyBattery) s.getItem();
            b.setEnergy(s, b.getEnergy(s) + give[k]);
            if (s.getItem() instanceof StasisArmorItem && s.isDamaged() && b.getEnergy(s) >= REPAIR_J) {
                s.setDamageValue(s.getDamageValue() - 1);
                b.setEnergy(s, b.getEnergy(s) - REPAIR_J);
            }
        }
    }

    /** A battery as available and drain see it (pure, so SuitsTest can check them without a player). */
    interface Cell {
        double energy();

        double max();

        /** J it gives up per drain (a second): a carried battery's discharge power. */
        double discharge();

        void set(double energy);
    }

    /** The item battery behind a stack: the item itself (suit pieces, capacitors, the belt), or an EA item's descriptor
     *  (EA's portable batteries are ElnItems whose descriptor is the battery); null if none. */
    static IItemEnergyBattery battery(ItemStack s) {
        if (s.isEmpty()) return null;
        if (s.getItem() instanceof IItemEnergyBattery b) return b;
        return mods.eln.misc.Utils.getItemObject(s) instanceof IItemEnergyBattery b ? b : null;
    }

    static Cell cell(ItemStack s) {
        IItemEnergyBattery b = battery(s);
        return new Cell() {
            public double energy() { return b.getEnergy(s); }
            public double max() { return b.getEnergyMax(s); }
            public double discharge() { return b.getDischagePower(s); }
            public void set(double e) { b.setEnergy(s, e); }
        };
    }

    /** Batteries carried in the main inventory (not suit pieces; a battery belt counts only worn), then those in the
     *  worn battery belt's pockets (EA's; Baughn 2026-10-27). */
    static java.util.List<Cell> carried(ServerPlayer p) {
        java.util.List<Cell> out = new java.util.ArrayList<>();
        var inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack src = inv.getItem(i);
            // (an EA portable battery's battery is its descriptor: carried ones never counted before; the belt test found it)
            if (!src.isEmpty() && !(src.getItem() instanceof TimeSuit) && !(src.getItem() instanceof GripGlovesItem) && !(src.getItem() instanceof mods.eln.item.belt.BatteryBeltItem)
                && battery(src) != null) out.add(cell(src));
        }
        ItemStack belt = mods.eln.item.belt.BatteryBeltItem.worn(p);
        if (!belt.isEmpty()) {
            var all = mods.eln.item.belt.BatteryBeltItem.contents(belt);
            for (int k = 0; k < all.size(); k++) if (mods.eln.item.belt.BatteryBeltItem.isBattery(all.get(k))) out.add(beltCell(belt, k));
        }
        return out;
    }

    /** One pocket of EA's battery belt as a cell: reads and writes through the belt's contents. */
    static Cell beltCell(ItemStack belt, int k) {
        return new Cell() {
            ItemStack item() {
                return mods.eln.item.belt.BatteryBeltItem.contents(belt).get(k);
            }

            public double energy() {
                ItemStack s = item();
                return battery(s) instanceof IItemEnergyBattery b ? b.getEnergy(s) : 0;
            }

            public double max() {
                ItemStack s = item();
                return battery(s) instanceof IItemEnergyBattery b ? b.getEnergyMax(s) : 0;
            }

            public double discharge() {
                ItemStack s = item();
                return battery(s) instanceof IItemEnergyBattery b ? b.getDischagePower(s) : 0;
            }

            public void set(double energy) {
                var all = mods.eln.item.belt.BatteryBeltItem.contents(belt);
                ItemStack s = all.get(k);
                if (!(battery(s) instanceof IItemEnergyBattery b)) return;
                b.setEnergy(s, energy);
                mods.eln.item.belt.BatteryBeltItem.setContents(belt, all);
            }
        };
    }

    /** The worn suit pieces. */
    static java.util.List<Cell> worn(ServerPlayer p) {
        java.util.List<Cell> out = new java.util.ArrayList<>();
        for (EquipmentSlot slot : ARMOR) {
            ItemStack s = piece(p, slot);
            if (isSuitPiece(s)) out.add(cell(s));
        }
        return out;
    }

    /** The worn suit pieces' charge and store, J, and carried batteries that discharge (the tower console, λ-Nero: how
     *  much the suit has left while it feeds a tower): {suit J, suit max J, batteries J}. */
    static double[] charge(ServerPlayer p) {
        double e = 0, max = 0, bat = 0;
        for (Cell c : worn(p)) {
            e += Math.max(0, c.energy());
            max += c.max();
        }
        for (Cell c : carried(p)) if (c.discharge() > 0) bat += Math.max(0, c.energy());
        return new double[]{e, max, bat};
    }

    /** What a player could feed a tower: carried batteries and the worn suit pieces, J. */
    static double available(ServerPlayer p) {
        return available(carried(p), worn(p));
    }

    /** All that drain can take, given time: carried batteries that discharge at all (a rift capacitor doesn't), and
     *  the worn pieces. */
    static double available(java.util.List<Cell> carried, java.util.List<Cell> worn) {
        double sum = 0;
        for (Cell c : carried) if (c.discharge() > 0) sum += Math.max(0, c.energy());
        for (Cell c : worn) sum += Math.max(0, c.energy());
        return sum;
    }

    /**
     * Take up to maxJ from a player (a tower console's feed, Baughn: a jump-start from the suit): carried batteries first
     * (at their discharge power), then the worn suit pieces, evenly, down to nothing. Returns the J taken.
     */
    static double drain(ServerPlayer p, double maxJ) {
        return drain(p, maxJ, 0);
    }

    /** ... leaving each suit piece reserve (a share of its store). */
    static double drain(ServerPlayer p, double maxJ, double reserve) {
        return drain(carried(p), worn(p), maxJ, reserve);
    }

    static double drain(java.util.List<Cell> carried, java.util.List<Cell> worn, double maxJ, double reserve) {
        double left = takeCarried(carried, maxJ);
        java.util.List<Cell> pieces = new java.util.ArrayList<>();
        for (Cell c : worn) if (c.energy() > reserve * c.max() + 1e-6) pieces.add(c);
        // in equal shares, so the pieces run down together
        while (left > 1e-6 && !pieces.isEmpty()) {
            double share = left / pieces.size();
            for (var it = pieces.iterator(); it.hasNext(); ) {
                Cell c = it.next();
                double floor = reserve * c.max();
                double take = Math.min(share, c.energy() - floor);
                c.set(c.energy() - take);
                left -= take;
                if (c.energy() <= floor + 1e-6) it.remove();
            }
        }
        return maxJ - left;
    }

    /** What carried batteries can give this second (each at most its discharge power): takeCarried takes up to this. */
    static double supply(java.util.List<Cell> carried) {
        double sum = 0;
        for (Cell c : carried) sum += Math.max(0, Math.min(c.discharge(), c.energy()));
        return sum;
    }

    /** Take up to maxJ from carried batteries in order, each at most its discharge power. Returns what is left of maxJ. */
    static double takeCarried(java.util.List<Cell> carried, double maxJ) {
        double left = maxJ;
        for (int i = 0; i < carried.size() && left > 1e-6; i++) {
            Cell c = carried.get(i);
            double take = Math.min(left, Math.min(c.discharge(), c.energy()));
            if (take <= 0) continue;
            c.set(c.energy() - take);
            left -= take;
        }
        return left;
    }

    /** Would the suit protect (a chest piece, every worn piece charged), without drawing power? */
    static boolean protectsWithoutDraw(ServerPlayer p) {
        return !working(p, 1).isEmpty();
    }

    static boolean protect(ServerPlayer p) {
        return protect(p, 1);
    }

    /** Only Delver pieces (no stasis suit piece): the weaker suit, not fully protective in a deep (Deeps). */
    static boolean delverOnly(ServerPlayer p) {
        for (EquipmentSlot slot : ARMOR) if (piece(p, slot).getItem() instanceof StasisArmorItem) return false;
        return true;
    }

    /** Is the player wearing a charged suit (a chest piece; every worn piece charged)? If so, draw one tick's power
     *  (x factor: deeps) from each worn piece. */
    static boolean protect(ServerPlayer p, double factor) {
        var set = working(p, factor);
        if (set.isEmpty()) return false;
        factor *= 4.0 / set.size();
        for (EquipmentSlot slot : set) {
            ItemStack s = piece(p, slot);
            IItemEnergyBattery b = (IItemEnergyBattery) s.getItem();
            b.setEnergy(s, b.getEnergy(s) - factor * ((TimeSuit) s.getItem()).stasisDraw(s) / 20.0);
            if (s.getItem() instanceof RiftPendantItem rp && rp.crumbles() && b.getEnergy(s) <= 0) CuriosCompat.crumble(p);
        }
        return true;
    }
}
