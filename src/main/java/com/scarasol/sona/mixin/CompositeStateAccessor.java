package com.scarasol.sona.mixin;

import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * @author Scarasol
 */
@Mixin(RenderType.CompositeState.class)
public interface CompositeStateAccessor {
    @Accessor("textureState")
    RenderStateShard.EmptyTextureStateShard sona$getTextureState();

    @Accessor("shaderState")
    RenderStateShard.ShaderStateShard sona$getShaderState();

    @Accessor("transparencyState")
    RenderStateShard.TransparencyStateShard sona$getTransparencyState();

    @Accessor("depthTestState")
    RenderStateShard.DepthTestStateShard sona$getDepthTestState();

    @Accessor("cullState")
    RenderStateShard.CullStateShard sona$getCullState();

    @Accessor("lightmapState")
    RenderStateShard.LightmapStateShard sona$getLightmapState();

    @Accessor("overlayState")
    RenderStateShard.OverlayStateShard sona$getOverlayState();

    @Accessor("layeringState")
    RenderStateShard.LayeringStateShard sona$getLayeringState();

    @Accessor("outputState")
    RenderStateShard.OutputStateShard sona$getOutputState();

    @Accessor("texturingState")
    RenderStateShard.TexturingStateShard sona$getTexturingState();

    @Accessor("writeMaskState")
    RenderStateShard.WriteMaskStateShard sona$getWriteMaskState();

}
