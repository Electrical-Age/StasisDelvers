package org.erisia.stasis;

import mods.eln.item.electricalitem.ElectricalArmor;
import net.minecraft.world.item.ItemStack;

/**
 * The expensive suit: Electrical Age's E-Coal armour (energy absorbs damage) that also keeps its wearer moving in
 * stopped land. Shares E-Coal's energy store with the time protection.
 */
public class StasisArmorItem extends ElectricalArmor implements TimeSuit {
    private final double draw;

    public StasisArmorItem(Properties properties, double energyStorage, double chargePower, double ratioMax, double ratioMaxEnergy,
                           double energyPerDamage, double draw) {
        super(properties, energyStorage, chargePower, ratioMax, ratioMaxEnergy, energyPerDamage);
        this.draw = draw;
    }

    /** EA's lines (stored energy, the share of damage it absorbs), then why the armour bar stays empty (lashtear asked). */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display,
                                java.util.function.Consumer<net.minecraft.network.chat.Component> out, net.minecraft.world.item.TooltipFlag flag) {
        super.appendHoverText(stack, context, display, out, flag);
        out.accept(net.minecraft.network.chat.Component.translatable("item.stasisdelvers.stasis_armor.tooltip").withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    @Override
    public double stasisDraw(ItemStack stack) {
        return draw;
    }
}
