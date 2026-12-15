package org.erisia.stasis.client.profile;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.erisia.stasis.StasisDelvers;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * The microbenchmarks (B2 of notes/stasis/profile/p1-spec.md): shaders/post/stasis_micro.fsh drawn full-screen into an
 * offscreen target the window's size, once a frame, between GPU timestamps (GpuTimer.MICRO). Each variant is a
 * pipeline built here the way PostChain.createPass builds a post pass (not registered with RegisterRenderPipelinesEvent:
 * a failed pipeline there disturbs resource loading), compiled on first use with getCompiledPipelineNullable; a
 * failure is an exception for the phase's error, never a crash. Render thread only; close() frees the target, the
 * 20 KB uniform buffer and the 1024x5 texture (Profiler's restore).
 */
final class Micro {
    /** Variant name to its shader define (stasis_micro.fsh). */
    static final Map<String, String> VARIANTS = new java.util.LinkedHashMap<>();

    static {
        VARIANTS.put("ubo_dynamic", "MICRO_UBO_DYNAMIC");
        VARIANTS.put("ubo_constant", "MICRO_UBO_CONSTANT");
        VARIANTS.put("texture_fetch", "MICRO_TEXTURE");
        VARIANTS.put("alu", "MICRO_ALU");
    }

    /** -Dstasis.profile.failMicro=true: the first variant gets MICRO_BROKEN (#error), to test that path on any GPU. */
    static final boolean FAIL = Boolean.getBoolean("stasis.profile.failMicro");
    static final Identifier SHADER = Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "post/stasis_micro");
    static final Identifier SCREENQUAD = Identifier.withDefaultNamespace("core/screenquad");

    /** The pipelines, made once per game (PipelineCache keys them by identity, so a new one each run would recompile). */
    private static final Map<String, RenderPipeline> PIPELINES = new HashMap<>();

    private TextureTarget target;
    private GpuBuffer block;
    private DynamicTexture texture;
    private CompiledRenderPipeline compiled;
    private String variant;
    int draws;

    static RenderPipeline pipeline(String variant) {
        return PIPELINES.computeIfAbsent(variant, v -> {
            RenderPipeline.Builder b = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "profile/micro_" + v))
                .withVertexShader(SCREENQUAD)
                .withFragmentShader(SHADER)
                .withShaderDefine(VARIANTS.get(v));
            if (FAIL && v.equals(VARIANTS.keySet().iterator().next())) b.withShaderDefine("MICRO_BROKEN");
            // only the resources this variant reads (the ALU one: none)
            BindGroupLayout.Builder layout = BindGroupLayout.builder();
            if (usesTexture(v)) layout.withUniform("DataSampler", UniformType.COMBINED_IMAGE_SAMPLER);
            if (usesBlock(v)) layout.withUniform("StasisData", UniformType.UNIFORM_BUFFER);
            b.withBindGroupLayout(layout.build());
            b.withColorTargetState(ColorTargetState.DEFAULT);
            return b.build();
        });
    }

    static boolean usesTexture(String v) {
        return v.equals("texture_fetch");
    }

    static boolean usesBlock(String v) {
        return v.startsWith("ubo_");
    }

    /** Compiles the variant (and makes the target and data on first use). Throws when it doesn't compile. */
    void select(String v) {
        if (!VARIANTS.containsKey(v)) throw new IllegalArgumentException("no micro variant " + v);
        variant = null;
        compiled = null;
        draws = 0;
        CompiledRenderPipeline c = RenderSystem.getCompiledPipelineNullable(pipeline(v));
        if (c == null) throw new IllegalStateException("shader " + SHADER + " (" + VARIANTS.get(v) + (FAIL ? ", failMicro" : "") + ") didn't compile");
        var device = RenderSystem.getDevice();
        if (block == null) {
            ByteBuffer zeros = ByteBuffer.allocateDirect(1280 * 16).order(ByteOrder.nativeOrder());
            block = device.createBuffer(() -> "stasisdelvers profile micro data", GpuBuffer.USAGE_UNIFORM, zeros);
        }
        if (texture == null) {
            texture = new DynamicTexture(() -> "stasisdelvers profile micro texture", 1024, 5, true);
            texture.upload();
        }
        compiled = c;
        variant = v;
    }

    boolean ready() {
        return compiled != null && draws > 0;
    }

    /** One full-screen draw of the selected variant, timed as GpuTimer.MICRO (call outside any render pass). */
    void draw(GpuTimer timer) {
        if (compiled == null) return;
        var win = Minecraft.getInstance().getWindow();
        int w = Math.max(1, win.getWidth()), h = Math.max(1, win.getHeight());
        if (target == null) target = new TextureTarget("stasisdelvers profile micro", w, h, GpuFormat.RGBA8_UNORM, null);
        else if (target.width != w || target.height != h) target.resize(w, h);
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        if (timer != null) timer.begin(GpuTimer.MICRO);
        try (var pass = encoder.createRenderPass(() -> "stasisdelvers profile micro " + variant, target.getColorTextureView(),
            Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(compiled);
            RenderSystem.bindDefaultUniforms(pass);
            if (usesBlock(variant)) pass.setUniform("StasisData", block);
            if (usesTexture(variant))
                pass.setUniform("DataSampler", texture.getTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        } finally {
            if (timer != null) timer.end(GpuTimer.MICRO);
        }
        draws++;
    }

    String variant() {
        return variant;
    }

    int width() {
        return target == null ? 0 : target.width;
    }

    int height() {
        return target == null ? 0 : target.height;
    }

    void close() {
        compiled = null;
        variant = null;
        if (target != null) target.destroyBuffers();
        target = null;
        if (block != null) block.close();
        block = null;
        if (texture != null) texture.close();
        texture = null;
    }
}
