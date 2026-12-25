package org.erisia.stasis.compat.jade;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.LiquidBlock;
import org.erisia.stasis.Stasis;
import org.erisia.stasis.StilledLiquids;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Jade (optional; only Jade loads this class): stopped water and lava say they're dug with a shovel, other liquids that it only clears them. Jade's own tool
 * hint goes by the block's mineable tags, and the liquid itself isn't shovel-mineable: only its stilled item block is,
 * and tagging all water would claim running water too (nero 2026-11-10: no shovel hint on stilled water).
 */
@WailaPlugin
public final class StasisJadePlugin implements IWailaPlugin {
    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(StilledHint.INSTANCE, LiquidBlock.class);
        registration.registerBlockComponent(StilledHint.INSTANCE, net.minecraft.world.level.block.BubbleColumnBlock.class);
    }

    enum StilledHint implements IBlockComponentProvider {
        INSTANCE;

        static final Identifier UID = Identifier.fromNamespaceAndPath("stasisdelvers", "stilled_liquid");

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            if (!StilledLiquids.isLiquidCell(accessor.getBlockState()) || Stasis.isRunning(accessor.getLevel(), accessor.getPosition())) return;
            var line = Component.translatable(StilledLiquids.hint(accessor.getBlockState())).withStyle(ChatFormatting.GRAY);
            // (no tick for a liquid that is only lost by digging)
            if (!StilledLiquids.stills(accessor.getBlockState().getFluidState())) {
                tooltip.add(line);
                return;
            }
            boolean ok = StilledLiquids.isTool(accessor.getPlayer().getMainHandItem());
            tooltip.add(line.append(Component.literal(ok ? " ✔" : " ✕").withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED)));
        }

        @Override
        public Identifier getUid() {
            return UID;
        }
    }
}
