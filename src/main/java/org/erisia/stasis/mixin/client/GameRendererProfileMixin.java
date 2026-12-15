package org.erisia.stasis.mixin.client;

import net.minecraft.client.renderer.GameRenderer;
import org.erisia.stasis.client.profile.GpuTimer;
import org.erisia.stasis.client.profile.ProfileHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The GPU profiler's level and post zones (/stasisprofile): GPU timestamps at renderLevel's head and return, and around
 * applyPostEffects (every post chain, Stasis' and any other mod's). The whole frame is timed from NeoForge's
 * RenderFrameEvent. Only during a run (ProfileHooks tests its flag first).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererProfileMixin {
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void stasis$levelBegin(CallbackInfo ci) {
        ProfileHooks.begin(GpuTimer.LEVEL);
    }

    @Inject(method = "renderLevel", at = @At("RETURN"))
    private void stasis$levelEnd(CallbackInfo ci) {
        ProfileHooks.end(GpuTimer.LEVEL);
    }

    @Inject(method = "applyPostEffects", at = @At("HEAD"))
    private void stasis$postBegin(CallbackInfo ci) {
        ProfileHooks.begin(GpuTimer.POST);
    }

    @Inject(method = "applyPostEffects", at = @At("RETURN"))
    private void stasis$postEnd(CallbackInfo ci) {
        ProfileHooks.end(GpuTimer.POST);
    }
}
