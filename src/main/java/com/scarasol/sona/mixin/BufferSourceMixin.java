package com.scarasol.sona.mixin;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.scarasol.sona.client.renderer.CamouflageRenderUtil;
import com.scarasol.sona.client.renderer.SonaRenderType;
import com.scarasol.sona.compat.ShaderCompatUtil;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * @author Scarasol
 */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class BufferSourceMixin {

    @Shadow public abstract VertexConsumer getBuffer(RenderType p_109919_);

    @Inject(method = "getBuffer", at = @At("HEAD"), cancellable = true)
    private void sona$globalBufferIntercept(RenderType renderType, CallbackInfoReturnable<VertexConsumer> cir) {
        Float alpha = SonaRenderType.camoAlpha.get();
        if (alpha == null || alpha >= 1.0f || CamouflageRenderUtil.bypassesBufferAlpha()
                || (renderType.mode() != VertexFormat.Mode.QUADS && renderType.mode() != VertexFormat.Mode.TRIANGLES)) {
            return;
        }

        VertexFormat format = renderType.format();
        if (format == DefaultVertexFormat.BLOCK && renderType.affectsCrumbling()) {
            boolean isShaderActive = ModList.get().isLoaded("oculus") && ShaderCompatUtil.isShaderActive();
            RenderType targetType = isShaderActive ? RenderType.translucent() : SonaRenderType.itemDither();
            cir.setReturnValue(CamouflageRenderUtil.withItemBufferAlpha(() -> this.getBuffer(targetType), alpha));
        } else if (format == DefaultVertexFormat.NEW_ENTITY && renderType instanceof CompositeRenderTypeAccessor accessor) {
            RenderType.CompositeState state = accessor.sona$getState();
            RenderStateShard.EmptyTextureStateShard textureState =
                    ((CompositeStateAccessor) (Object) state).sona$getTextureState();
            if (textureState instanceof TextureStateShardAccessor texAccessor) {
                Optional<ResourceLocation> optTexture = texAccessor.sona$getTexture();
                if (optTexture.isPresent()) {
                    RenderType targetType = CamouflageRenderUtil.entityRenderType(optTexture.get());
                    cir.setReturnValue(CamouflageRenderUtil.withItemBufferAlpha(() -> this.getBuffer(targetType), alpha));
                }
            }
        }
    }
}
