package org.erisia.stasis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import mods.eln.client.entity.QuadBikeRenderState;
import mods.eln.client.entity.QuadBikeRenderer;
import mods.eln.quadbike.VehicleModule;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** the stasis rig on EA's quad bike (StasisRigModel); its emitters shine while its field is up. */
final class StasisRigRenderer implements QuadBikeRenderer.ModuleRenderer {
    private record Skin(Identifier texture, int rgb) {
        Skin(String block, int rgb) {
            this(Identifier.withDefaultNamespace("textures/block/" + block + ".png"), rgb);
        }
    }

    private static final Map<StasisRigModel.Mat, Skin> SKINS = new EnumMap<>(Map.of(
        StasisRigModel.Mat.CABLE, new Skin("black_concrete", 0xFFFFFF), StasisRigModel.Mat.SLEEVE, new Skin("purple_concrete", 0xFFFFFF),
        StasisRigModel.Mat.COPPER, new Skin("copper_block", 0xFFFFFF), StasisRigModel.Mat.STEEL, new Skin("iron_block", 0x9AA0A8),
        StasisRigModel.Mat.GLOW, new Skin("amethyst_block", 0xFFFFFF)));
    private static final Map<StasisRigModel.Mat, List<StasisRigModel.Quad>> QUADS = StasisRigModel.QUADS.stream().collect(Collectors.groupingBy(StasisRigModel.Quad::mat));
    private static final float[][] UV = {{0, 0}, {0.25f, 0}, {0.25f, 0.25f}, {0, 0.25f}};

    @Override
    public void submit(ItemStack module, QuadBikeRenderState s, PoseStack pose, SubmitNodeCollector out) {
        int place = VehicleModule.Place.FRAME.ordinal();
        boolean lit = place < s.working.length && s.working[place];
        pose.translate(0, 1.5f, 0);   // (from the module's frame, y down and x to the left, to the model's)
        pose.scale(-1 / 16f, -1 / 16f, 1 / 16f);
        QUADS.forEach((mat, quads) -> {
            Skin skin = SKINS.get(mat);
            boolean glow = mat == StasisRigModel.Mat.GLOW;
            int light = glow && lit ? 0xF000F0 : s.lightCoords, rgb = glow && !lit ? 0x7A7088 : skin.rgb();
            out.submitCustomGeometry(pose, RenderTypes.entitySolid(skin.texture()), (p, vc) -> {
                for (StasisRigModel.Quad q : quads) for (int i = 0; i < 4; i++) {
                    double[] c = q.at()[i], n = q.n();
                    vc.addVertex(p, (float) c[0], (float) c[1], (float) c[2]).setColor(0xFF000000 | rgb).setUv(UV[i][0], UV[i][1])
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(p, (float) n[0], (float) n[1], (float) n[2]);
                }
            });
        });
    }
}
