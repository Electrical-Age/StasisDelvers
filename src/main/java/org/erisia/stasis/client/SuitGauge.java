package org.erisia.stasis.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.erisia.stasis.Stasis;
import org.erisia.stasis.Suits;

/**
 * The suit's charge on the HUD (λ-Nero's "Stasis HUD elements"): a small gauge above the hotbar's right end while you
 * wear a time suit in a stopping dimension, showing its emptiest piece. EA draws the worn battery belt's bar under it
 * (the two slimmer when both show). Near a rift core it flickers purple, more
 * the nearer (the strain on reality, StasisPost slot 1596). Where a rift is about to take the player (a strata pocket's
 * violet warning) its frame pulses amber; in a rift, where the suit is being overwhelmed (Freezing.holdRift), it flashes
 * red (nero 1575819813941420035: the suit should be seen to struggle). Where time can't stop (the Nether), a Stasis
 * armour's E-Coal part still spends its charge on every hit, so the gauge shows there too, dimmed, for those pieces
 * only (lashtear 1579694494591361165, Baughn A 1579803379306074227); plain time suits do nothing there and stay hidden.
 */
public final class SuitGauge {
    private SuitGauge() {
    }

    static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** {the emptiest time-suit piece's charge share (2 if none), the number of pieces}: what the gauge shows where time
     *  stops (bug reports read it too, and the gauge's own reading as gauge_share, so they agree). */
    static double[] share(net.minecraft.world.entity.player.Player player) {
        return share(player, false);
    }

    /** As share(player), counting only the pieces that absorb damage (Stasis armour: E-Coal) if armourOnly. */
    static double[] share(net.minecraft.world.entity.player.Player player, boolean armourOnly) {
        double share = 2;
        int pieces = 0;
        for (EquipmentSlot s : ARMOR) {
            ItemStack st = player.getItemBySlot(s);
            if (!Suits.isSuitPiece(st) || armourOnly && !(st.getItem() instanceof org.erisia.stasis.StasisArmorItem)) continue;
            var b = (mods.eln.item.electricalinterface.IItemEnergyBattery) st.getItem();
            pieces++;
            share = Math.min(share, b.getEnergy(st) / Math.max(1, b.getEnergyMax(st)));
        }
        return new double[]{share, pieces};
    }

    /** The suit gauge shows now (EA's battery belt bar then sits under it: BatteryBeltItem.hudAbove). */
    public static boolean showing() {
        var mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && share(mc.player, !protecting(mc))[1] > 0;
    }

    /** Whether the time protection matters where the player is: a level that stops time, or (in one that doesn't) where
     *  a damper's room stops it round the player. Elsewhere the gauge shows only the armour's E-Coal charge, dimmed. */
    static boolean protecting(Minecraft mc) {
        return Stasis.stops(mc.level) || Stasis.gated(mc.level) && !Stasis.isRunning(mc.level, mc.player.blockPosition());
    }

    static void render(GuiGraphicsExtractor g, DeltaTracker dt) {
        if (!showing()) return;
        var mc = Minecraft.getInstance();
        boolean dim = !protecting(mc);
        double[] sp = share(mc.player, dim);
        double share = sp[0];
        int pieces = (int) sp[1];
        // EA's battery belt bar under it (client BeltHud; Baughn 2026-10-27: the two stacked, slimmer)
        var belt = mods.eln.item.belt.BatteryBeltItem.worn(mc.player);
        boolean both = !belt.isEmpty() && !Double.isNaN(mods.eln.item.belt.BatteryBeltItem.batteryShare(belt));
        int w = g.guiWidth(), h = g.guiHeight();
        int x = w / 2 + 96, bw = 40, bh = both ? 3 : 5, y = both ? h - 26 : h - 22;
        if (dim) {   // (only the E-Coal charge: no rifts or strain here, and no time protection to be incomplete)
            bar(g, x, y, bw, bh, share, false, colour(share) & 0x00FFFFFF | 0x80000000);
            return;
        }
        float strain = StasisPost.lastStrain;
        boolean flick = strain > 0.05f && Math.random() < strain * 0.6;
        int rift = riftHere(mc);
        double now = System.nanoTime() / 1e9;
        if (rift == 2) {   // overwhelmed: a hard red flash, 4 a second
            boolean on = (now * 4) % 1 < 0.5;
            g.fill(x - 2, y - 2, x + bw + 2, y + bh + 2, on ? 0xFFFF2020 : 0xFF600000);
            bar(g, x, y, bw, bh, share, false, on ? 0xFFFF5050 : colour(share));
        } else if (rift == 1) {   // a rift forming: the frame pulses amber, once a second
            int a = (int) (128 + 127 * Math.sin(now * Math.PI * 2));
            g.fill(x - 2, y - 2, x + bw + 2, y + bh + 2, a << 24 | 0xFFA020);
            bar(g, x, y, bw, bh, share, flick, flick ? 0xFFB060FF : colour(share));
        } else bar(g, x, y, bw, bh, share, flick, flick ? 0xFFB060FF : colour(share));
        if (pieces < 4) g.text(mc.font, "!", x + bw + 3, y - 2, 0xFFFF5050);   // an incomplete suit doesn't protect
    }

    /** 2 in a rift where the player stands (a static rift's zone 2, a strata pocket in a rift spell), 1 in a pocket's
     *  violet warning, else 0: the server's masks (Pockets, StaticDeeps) from the synced seed, in stopped land only
     *  (not a lance gate's door, nor a storm rift: no storms before hard mode). */
    static int riftHere(Minecraft mc) {
        int seed = org.erisia.stasis.ClientFields.deepSeed();
        if (seed == 0 || mc.level == null || mc.player.isCreative() || mc.player.isSpectator()) return 0;
        var p = mc.player.blockPosition();
        if (Stasis.isRunning(mc.level, p)) return 0;   // (a field holds it)
        if (org.erisia.stasis.StaticDeeps.zone(seed, p.getX() + 0.5f, p.getY() + 0.5f, p.getZ() + 0.5f) == 2) return 2;
        int id = org.erisia.stasis.Pockets.strataId(mc.level, p.getX(), p.getY(), p.getZ());   // (the server's mask, Pockets.at)
        if (id < 0) return 0;
        double t = Double.isNaN(StasisPost.smoothClock) ? org.erisia.stasis.Deeps.realTime(mc.level) : StasisPost.smoothClock;
        var w = org.erisia.stasis.Pockets.weather(id, Math.floorDiv(p.getX(), org.erisia.stasis.Pockets.POCKET),
            Math.floorDiv(p.getY(), org.erisia.stasis.Pockets.POCKET), Math.floorDiv(p.getZ(), org.erisia.stasis.Pockets.POCKET), t);
        return w.state() == org.erisia.stasis.Pockets.State.RIFT ? 2 : w.state() == org.erisia.stasis.Pockets.State.VIOLET ? 1 : 0;
    }

    static int colour(double share) {
        return share < 0.15 ? 0xFFD05030 : share < 0.4 ? 0xFFD0A030 : 0xFF50A0D0;
    }

    static void bar(GuiGraphicsExtractor g, int x, int y, int bw, int bh, double share, boolean flick, int col) {
        g.fill(x - 1, y - 1, x + bw + 1, y + bh + 1, flick ? 0xFF8030C0 : 0xFF303038);
        g.fill(x, y, x + bw, y + bh, 0xFF101014);
        g.fill(x, y, x + (int) (bw * Math.max(0, Math.min(1, share))), y + bh, col);
    }
}
