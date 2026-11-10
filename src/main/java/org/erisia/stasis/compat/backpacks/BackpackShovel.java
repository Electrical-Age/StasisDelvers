package org.erisia.stasis.compat.backpacks;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackLinkedStorageResolver;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.toolswapper.ToolSwapMode;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.toolswapper.ToolSwapperUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedbackpacks.api.IBlockClickResponseUpgrade;

import java.util.function.Predicate;

/**
 * Sophisticated Backpacks (optional; only called when it's loaded): digging stopped water or lava takes a shovel out of
 * a backpack whose tool swapper swaps on mining, as it would for any block (nero 2026-11-10). The swapper itself never
 * sees the dig: the crosshair passes through liquids, and water isn't shovel-mineable, so it would pick nothing. Same
 * rules as its own mining swap: not with the swapper off, a backpack in hand, or a held item its filter rejects.
 */
public final class BackpackShovel {
    private BackpackShovel() {
    }

    /** Swap a tool that passes {@code isTool} into the main hand from a backpack; true if one was swapped in. */
    public static boolean swapIn(ServerPlayer player, Predicate<ItemStack> isTool) {
        if (player.isCreative() || player.isSpectator()) return false;
        boolean[] done = {false};
        PlayerInventoryProvider.get().runOnBackpacks(player, (backpack, inventoryName, identifier, slot) -> {
            var storage = BackpackLinkedStorageResolver.resolveForGlobalUpgradeProcessing(player.level(), backpack);
            for (var w : storage.getUpgradeHandler().getWrappersThatImplement(IBlockClickResponseUpgrade.class)) {
                if (!(w instanceof ToolSwapperUpgradeWrapper swapper) || swapper.getToolSwapMode() == ToolSwapMode.NO_SWAP) continue;
                ItemStack held = player.getMainHandItem();
                if (held.getItem() instanceof net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackItem) return false;
                if (!held.isEmpty() && !swapper.getFilterLogic().matchesFilter(held)) continue;
                var inv = storage.getInventoryForUpgradeProcessing();
                for (int i = 0; i < inv.size(); i++) {
                    var res = inv.getResource(i);
                    if (res.isEmpty()) continue;
                    ItemStack stack = res.toStack(1);
                    if (!isTool.test(stack) || !swapper.getFilterLogic().matchesFilter(stack)) continue;
                    try (Transaction tx = Transaction.openRoot()) {
                        if (inv.extract(i, res, 1, tx) == 0) continue;
                        if (!held.isEmpty() && inv.insert(ItemResource.of(held), held.getCount(), tx) < held.getCount()) continue;
                        tx.commit();
                    }
                    player.setItemInHand(InteractionHand.MAIN_HAND, stack);
                    done[0] = true;
                    return true;
                }
            }
            return false;
        });
        return done[0];
    }
}
