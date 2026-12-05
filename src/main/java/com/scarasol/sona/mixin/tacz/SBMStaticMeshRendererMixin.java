package com.scarasol.sona.mixin.tacz;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.scarasol.sona.client.renderer.SonaRenderType;
import com.scarasol.sona.client.renderer.TaczVboCamouflageScope;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

@Pseudo
@Mixin(targets = "com.github.mcmodderanchor.simplebedrockmodel.v2.client.mesh.StaticMeshRenderer", remap = false)
public abstract class SBMStaticMeshRendererMixin {

    // Scope both the ready and previous mesh draws without wrapping the optional MeshDrawResult return.
    @WrapOperation(
            method = "tryDraw(Lnet/minecraft/resources/ResourceLocation;Ljava/lang/Object;Ljava/lang/Object;Lcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/capture/MeshGeometryProvider;Lcom/mojang/blaze3d/vertex/PoseStack;IILjava/time/Duration;)Lcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/MeshDrawResult;",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/StaticMeshRenderer;draw(Lcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/cache/StaticMeshCache$Entry;Lcom/mojang/blaze3d/vertex/PoseStack;II)Z",
                    remap = false
            ),
            remap = false,
            require = 0
    )
    private static boolean sona$applyCamouflageToVboDraw(
            @Coerce Object entry,
            PoseStack poseStack,
            int packedLight,
            int packedOverlay,
            Operation<Boolean> original,
            ResourceLocation owner
    ) {
        if (!"tacz".equals(owner.getNamespace()) || !"external_item_guns".equals(owner.getPath())) {
            return original.call(entry, poseStack, packedLight, packedOverlay);
        }
        Float alpha = SonaRenderType.camoAlpha.get();
        if (alpha == null || alpha >= 1.0f) {
            return original.call(entry, poseStack, packedLight, packedOverlay);
        }
        return TaczVboCamouflageScope.withEntityAlpha(alpha, () ->
                original.call(entry, poseStack, packedLight, packedOverlay));
    }

    @WrapOperation(
            method = "drawParts(Lcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/cache/StaticMeshCache$Entry;Lcom/mojang/blaze3d/vertex/PoseStack;IILcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/debug/MeshRenderDebug$DrawAttributes;)Z",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/github/mcmodderanchor/simplebedrockmodel/v2/client/mesh/render/MeshBatchRenderer;beginMaterial(Lnet/minecraft/client/renderer/RenderType;Lorg/joml/Matrix4f;)Z",
                    remap = false
            ),
            remap = false,
            require = 0
    )
    private static boolean sona$useTranslucentVboMaterial(
            @Coerce Object renderer,
            RenderType originalMaterial,
            Matrix4f modelView,
            Operation<Boolean> original
    ) {
        return original.call(renderer, TaczVboCamouflageScope.translucentMaterial(originalMaterial), modelView);
    }
}
