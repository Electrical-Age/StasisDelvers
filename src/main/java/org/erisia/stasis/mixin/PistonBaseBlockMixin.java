package org.erisia.stasis.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import org.erisia.stasis.StasisEvents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A piston won't move blocks in or out of stopped land (Baughn: "we'll have the piston fail to push"; StasisEvents
 * .pistonMove checks the piston and its head). The blocks it would move are known only here, once the structure is
 * resolved: NeoForge's PistonEvent.Pre comes before vanilla takes a retracting piston's head away, and until then the
 * head blocks the pull's structure. A refusal reads as a structure that can't move. On both sides: the client replays a
 * retract's block event through moveBlocks and must refuse the same pull.
 */
@Mixin(PistonBaseBlock.class)
public abstract class PistonBaseBlockMixin {
    @WrapOperation(method = "moveBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/piston/PistonStructureResolver;resolve()Z"))
    private boolean stasis$refuseStopped(PistonStructureResolver resolver, Operation<Boolean> op, @Local(argsOnly = true) Level level) {
        return op.call(resolver) && !StasisEvents.pistonRefuses(level, resolver);
    }
}
