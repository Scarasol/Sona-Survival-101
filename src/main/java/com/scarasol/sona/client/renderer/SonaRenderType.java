package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scarasol.sona.init.SonaShaders;
import com.scarasol.sona.mixin.CompositeRenderTypeAccessor;
import com.scarasol.sona.mixin.CompositeStateAccessor;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * @author Scarasol
 */
public class SonaRenderType extends RenderType {

    // 跨越调用栈传递迷彩透明度的主变量
    public static final ThreadLocal<Float> camoAlpha = new ThreadLocal<>();
    private static final Map<RenderType, RenderType> CAMO_EMISSIVE_TRANSLUCENT = new IdentityHashMap<>();

    public static RenderType TRANSLUCENT_LINE = RenderType.create(
            "translucent_lines",
            DefaultVertexFormat.POSITION_COLOR_NORMAL,
            VertexFormat.Mode.LINES,
            256,
            true,
            true,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeLinesShader))
                    .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(1)))
                    .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                    .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false)
    );

    public static RenderType translucentLines() {
        return TRANSLUCENT_LINE;
    }

    public static RenderType translucentLines(double width) {
        return RenderType.create(
                "translucent_lines",
                DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES,
                256,
                true,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeLinesShader))
                        .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(width)))
                        .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                        .setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setLightmapState(RenderStateShard.LIGHTMAP)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .createCompositeState(false)
        );
    }

    public static RenderType translucentLinesNoDepth(double width) {
        return RenderType.create(
                "translucent_lines_no_depth",
                DefaultVertexFormat.POSITION_COLOR_NORMAL,
                VertexFormat.Mode.LINES,
                256,
                true,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getRendertypeLinesShader))
                        .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(width)))
                        .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                        .setDepthTestState(RenderStateShard.NO_DEPTH_TEST)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setLightmapState(RenderStateShard.LIGHTMAP)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .createCompositeState(false)
        );
    }

    public static RenderType entityDither(ResourceLocation location) {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(new RenderStateShard.ShaderStateShard(() -> SonaShaders.entityDitherShader))
                .setTextureState(new RenderStateShard.TextureStateShard(location, false, false))
                .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                .setCullState(RenderStateShard.NO_CULL)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(true);

        return RenderType.create(
                "sona_entity_dither",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                256,
                true,
                true,
                state
        );
    }

    public static RenderType itemDither() {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(new RenderStateShard.ShaderStateShard(() -> SonaShaders.entityDitherShader))
                .setTextureState(new RenderStateShard.TextureStateShard(InventoryMenu.BLOCK_ATLAS, false, false))
                .setTransparencyState(RenderStateShard.NO_TRANSPARENCY)
                .setCullState(RenderStateShard.NO_CULL)
                .setLightmapState(RenderStateShard.LIGHTMAP)
                .setOverlayState(RenderStateShard.OVERLAY)
                .createCompositeState(true);

        return RenderType.create(
                "sona_item_dither",
                DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.QUADS,
                256,
                true,
                true,
                state
        );
    }

    public static RenderType translucentEmissive(RenderType original) {
        return CAMO_EMISSIVE_TRANSLUCENT.computeIfAbsent(original, renderType -> {
            CompositeRenderTypeAccessor renderTypeAccessor = (CompositeRenderTypeAccessor) renderType;
            CompositeStateAccessor stateAccessor =
                    (CompositeStateAccessor) (Object) renderTypeAccessor.sona$getState();
            RenderType.CompositeState translucentState = RenderType.CompositeState.builder()
                    .setShaderState(stateAccessor.sona$getShaderState())
                    .setTextureState(stateAccessor.sona$getTextureState())
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setDepthTestState(stateAccessor.sona$getDepthTestState())
                    .setCullState(stateAccessor.sona$getCullState())
                    .setLightmapState(stateAccessor.sona$getLightmapState())
                    .setOverlayState(stateAccessor.sona$getOverlayState())
                    .setLayeringState(stateAccessor.sona$getLayeringState())
                    .setOutputState(stateAccessor.sona$getOutputState())
                    .setTexturingState(stateAccessor.sona$getTexturingState())
                    .setWriteMaskState(stateAccessor.sona$getWriteMaskState())
                    .createCompositeState(true);
            return RenderType.create(
                    "sona_tacz_emissive_translucent",
                    renderType.format(),
                    renderType.mode(),
                    renderType.bufferSize(),
                    renderType.affectsCrumbling(),
                    true,
                    translucentState
            );
        });
    }

    public SonaRenderType(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize, boolean affectsCrumbling, boolean sortOnUpload, RenderStateShard setupState, RenderStateShard clearState) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState::setupRenderState, clearState::clearRenderState);
    }
}
