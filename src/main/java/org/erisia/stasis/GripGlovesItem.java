package org.erisia.stasis;

import mods.eln.item.electricalinterface.IItemEnergyBattery;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Grip Gloves (todo #160; Baughn 2026-11-15): worn in the Curios hands slot or held in either hand, they keep the one
 * thing a suited player rides ticking in stopped land (Grip). Their own store is small ("its own charge, which isn't
 * large"): STORE_J runs a boat, cart or bike 2 min and a living mount 1 min. The real supply is the battery belt:
 * Grip.tick tops the gloves up from carried batteries once a second, after the suit. Made empty.
 */
public class GripGlovesItem extends Item implements IItemEnergyBattery, mods.eln.item.electricalinterface.IItemEnergySelfManaged {
    /** J: 2 min at THING_W, 1 min at LIVING_W. */
    public static final double STORE_J = 2400;
    /** W while a ridden thing (boat, minecart, bike) is held in stopped land; a living mount; both x the suit's drain factor. */
    public static final double THING_W = 20, LIVING_W = 40;
    /** Charges at the Delver suit's 400 W (in an EA charger, and from the belt). */
    public static final double CHARGE_W = 400;

    public GripGlovesItem(Properties properties) {
        super(properties);
    }

    @Override
    public void setEnergy(ItemStack stack, double value) {
        TimeSuit.setEnergy(stack, Math.max(0, Math.min(STORE_J, value)));
    }

    @Override
    public double getEnergy(ItemStack stack) {
        return Math.min(STORE_J, TimeSuit.energy(stack));
    }

    @Override
    public double getEnergyMax(ItemStack stack) {
        return STORE_J;
    }

    @Override
    public double getChargePower(ItemStack stack) {
        return CHARGE_W;
    }

    @Override
    public double getDischagePower(ItemStack stack) {
        return 0;
    }

    @Override
    public int getPriority(ItemStack stack) {
        return 0;
    }

    @Override
    public void electricalItemUpdate(ItemStack stack, double time) {
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return true;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return (int) Math.round(13 * Math.min(1, getEnergy(stack) / STORE_J));
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return 0x3fd0c8;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<net.minecraft.network.chat.Component> out, net.minecraft.world.item.TooltipFlag flag) {
        out.accept(net.minecraft.network.chat.Component.translatable("item.stasisdelvers.grip_gloves.tooltip").withStyle(net.minecraft.ChatFormatting.GRAY));
        out.accept(net.minecraft.network.chat.Component.translatable("item.stasisdelvers.grip_gloves.tooltip2").withStyle(net.minecraft.ChatFormatting.GRAY));
        out.accept(DelverSuitItem.chargeLine(getEnergy(stack), STORE_J));
    }
}
