package com.scarasol.sona.compat.geckolib;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scarasol.sona.accessor.mixin.ILivingEntityAccessor;
import com.scarasol.sona.client.layer.InfectionLayer;
import com.scarasol.sona.client.renderer.CamouflageRenderUtil;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.Entity;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.core.animatable.GeoAnimatable;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

/**
 * @author Scarasol
 */
public class GeoInfectionLayer<T extends Entity & GeoAnimatable> extends GeoRenderLayer<T> {

    public GeoInfectionLayer(GeoRenderer<T> entityRendererIn) {
        super(entityRendererIn);
    }

    @Override
    public void render(PoseStack poseStack, T animatable, BakedGeoModel bakedModel, RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick, int packedLight, int packedOverlay) {
        if (!animatable.isInvisible()) {
            if (animatable instanceof ILivingEntityAccessor livingEntityAccessor) {

                if (livingEntityAccessor.getInfectionLayer()) {

                    float alpha = livingEntityAccessor.getCamouflageAlpha();
                    RenderType targetType = alpha < 1.0f
                            ? CamouflageRenderUtil.entityRenderType(InfectionLayer.TEXTURE)
                            : RenderType.entityTranslucent(InfectionLayer.TEXTURE);
                    VertexConsumer vertexconsumer = alpha < 1.0f
                            ? CamouflageRenderUtil.getBufferWithoutAlpha(bufferSource, targetType)
                            : bufferSource.getBuffer(targetType);
                    getRenderer().actuallyRender(
                            poseStack,
                            animatable,
                            bakedModel,
                            targetType,
                            bufferSource,
                            vertexconsumer,
                            false,
                            partialTick,
                            packedLight,
                            OverlayTexture.NO_OVERLAY,
                            1f, 1f, 1f, alpha
                    );
                }
            }
        }
    }
}
