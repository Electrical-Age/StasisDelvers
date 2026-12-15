package org.erisia.stasis.mixin.client;

import net.minecraft.client.renderer.PostPass;
import org.erisia.stasis.client.profile.ProfileHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * The GPU profiler's per-pass timing (/stasisprofile, docs/gpu-profile.md): a post pass draws inside the Runnable
 * that addToFrame hands to FramePass.executes, so wrapping that Runnable brackets exactly one pass with GPU
 * timestamps. Only the Stasis chains' passes, and only during a run (ProfileHooks.wrapPass returns the Runnable
 * itself otherwise). No event covers a single post pass.
 */
@Mixin(PostPass.class)
public abstract class PostPassProfileMixin {
    @Shadow @Final private String name;

    @ModifyArg(method = "addToFrame", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/framegraph/FramePass;executes(Ljava/lang/Runnable;)V"))
    private Runnable stasis$timePass(Runnable draw) {
        return ProfileHooks.wrapPass(name, draw);
    }
}
