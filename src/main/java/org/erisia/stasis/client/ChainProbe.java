package org.erisia.stasis.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.serialization.JsonOps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChainConfig;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import org.erisia.stasis.StasisDelvers;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Whether a post chain's passes compile on this GPU, asked without loading the chain (review of 040b9f6: the profiler's
 * switch to the other data path, or a client config of postDataPath = texture, loads a chain through
 * ShaderManager.getPostChain, and a chain that fails there triggers resource-pack recovery, which can drop the player's
 * resource packs).
 * <p>
 * Each pass's pipeline is built from the chain's own JSON exactly as PostChain.createPass builds it, and compiled with
 * RenderSystem.getCompiledPipelineNullable: a failure there only logs and returns null (the path Micro's pipelines and
 * PostChain.createPass itself use; recovery is only ShaderManager.getPostChain's reaction to createPass's exception).
 * Shader compiles are deterministic, so a chain whose probe compiles also compiles when vanilla loads it (it compiles it
 * once more: PipelineCache keys by identity). The verdict is kept until the next resource reload. Render thread only.
 */
public final class ChainProbe {
    private ChainProbe() {
    }

    /** By chain id: empty when it compiles, else why not. Cleared on a resource reload. */
    private static final Map<Identifier, Optional<String>> VERDICT = new HashMap<>();
    /** Probe pipelines by pass (one object per pass, so a compiled one is a cache hit until the reload). */
    private static final Map<PostChainConfig.Pass, RenderPipeline> PIPELINES = new HashMap<>();

    /** From StasisClient (mod bus): forget the verdicts when shaders may have changed. */
    static void addReloadListener(AddClientReloadListenersEvent e) {
        e.addListener(Identifier.fromNamespaceAndPath(StasisDelvers.MODID, "post_chain_probe"), (ResourceManagerReloadListener) rm -> {
            VERDICT.clear();
            PIPELINES.clear();
        });
    }

    /** The verdict already known for a chain: null when it isn't, "" when it compiles, else why not (never compiles). */
    public static String known(Identifier chain) {
        Optional<String> v = VERDICT.get(chain);
        return v == null ? null : v.orElse("");
    }

    /** Null when every pass of the chain compiles, else why not (logged once). Compiles on the first call after a reload. */
    public static String problem(Identifier chain) {
        Optional<String> v = VERDICT.get(chain);
        if (v != null) return v.orElse(null);
        String why;
        try {
            why = compile(chain);
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError vme) throw vme;
            why = t.toString();
        }
        VERDICT.put(chain, Optional.ofNullable(why));
        if (why != null) StasisDelvers.LOG.error("Post chain {} can't be used on this GPU: {}", chain, why);
        return why;
    }

    private static String compile(Identifier chain) throws Exception {
        Identifier file = chain.withPath(p -> "post_effect/" + p + ".json");
        var res = Minecraft.getInstance().getResourceManager().getResource(file);
        if (res.isEmpty()) return "no " + file;
        JsonElement json;
        try (Reader r = res.get().openAsReader()) {
            json = JsonParser.parseReader(r);
        }
        PostChainConfig config = PostChainConfig.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(JsonSyntaxException::new);
        for (int i = 0; i < config.passes().size(); i++) {
            PostChainConfig.Pass pass = config.passes().get(i);
            Identifier id = chain.withSuffix("/" + i);
            RenderPipeline pipeline = PIPELINES.computeIfAbsent(pass, p -> pipeline(p, id));
            if (RenderSystem.getCompiledPipelineNullable(pipeline) == null)
                return "pass " + i + " (" + pass.fragmentShaderId() + ") didn't compile";
        }
        return null;
    }

    /** As PostChain.createPass builds a pass's pipeline (26.3). */
    static RenderPipeline pipeline(PostChainConfig.Pass config, Identifier id) {
        RenderPipeline.Builder b = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
            .withFragmentShader(config.fragmentShaderId())
            .withVertexShader(config.vertexShaderId())
            .withLocation(id);
        BindGroupLayout.Builder layout = BindGroupLayout.builder();
        for (PostChainConfig.Input input : config.inputs()) layout.withUniform(input.samplerName() + "Sampler", UniformType.COMBINED_IMAGE_SAMPLER);
        layout.withUniform("SamplerInfo", UniformType.UNIFORM_BUFFER);
        for (String group : config.uniforms().keySet()) layout.withUniform(group, UniformType.UNIFORM_BUFFER);
        b.withBindGroupLayout(layout.build());
        b.withColorTargetState(ColorTargetState.DEFAULT);
        return b.build();
    }
}
