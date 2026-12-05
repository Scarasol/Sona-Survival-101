package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.systems.RenderSystem;
import com.tacz.guns.client.renderer.block.DisplayGunRenderType;
import com.scarasol.sona.mixin.CompositeRenderTypeAccessor;
import com.scarasol.sona.mixin.CompositeStateAccessor;
import com.scarasol.sona.mixin.TextureStateShardAccessor;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

public final class TaczVboCamouflageScope {
    private static final ThreadLocal<Float> ACTIVE_ALPHA = new ThreadLocal<>();

    private TaczVboCamouflageScope() {
    }

    public static <T> T withEntityAlpha(float entityAlpha, Supplier<T> draw) {
        if (!Float.isFinite(entityAlpha) || entityAlpha >= 1.0f) {
            return draw.get();
        }

        float[] shaderColor = RenderSystem.getShaderColor().clone();
        return withEntityAlpha(entityAlpha, shaderColor, color ->
                RenderSystem.setShaderColor(color[0], color[1], color[2], color[3]), draw);
    }

    static <T> T withEntityAlpha(float entityAlpha, float[] incomingColor, Consumer<float[]> setColor, Supplier<T> draw) {
        if (!Float.isFinite(entityAlpha) || entityAlpha >= 1.0f) {
            return draw.get();
        }

        float[] originalColor = incomingColor.clone();
        float alpha = CamouflageRenderUtil.itemAlpha(entityAlpha);
        Float previousAlpha = ACTIVE_ALPHA.get();
        ACTIVE_ALPHA.set(alpha);
        try {
            setColor.accept(new float[]{originalColor[0], originalColor[1], originalColor[2], originalColor[3] * alpha});
            return draw.get();
        } finally {
            try {
                setColor.accept(originalColor.clone());
            } finally {
                if (previousAlpha == null) {
                    ACTIVE_ALPHA.remove();
                } else {
                    ACTIVE_ALPHA.set(previousAlpha);
                }
            }
        }
    }

    public static RenderType translucentMaterial(RenderType original) {
        Float alpha = ACTIVE_ALPHA.get();
        if (alpha == null || alpha >= 1.0f || !(original instanceof CompositeRenderTypeAccessor renderTypeAccessor)) {
            return original;
        }

        RenderType.CompositeState state = renderTypeAccessor.sona$getState();
        RenderStateShard.EmptyTextureStateShard textureState =
                ((CompositeStateAccessor) (Object) state).sona$getTextureState();
        if (!(textureState instanceof TextureStateShardAccessor textureAccessor)) {
            return original;
        }

        Optional<ResourceLocation> texture = textureAccessor.sona$getTexture();
        if (texture.isEmpty()) {
            return original;
        }

        ResourceLocation location = texture.get();
        return mapKnownMaterial(
                original,
                RenderType.entityCutout(location),
                DisplayGunRenderType.emissive(location),
                () -> RenderType.entityTranslucentCull(location),
                () -> SonaRenderType.translucentEmissive(original)
        );
    }

    static <T> T mapKnownMaterial(
            T original,
            T cutout,
            T emissive,
            Supplier<T> translucentCutout,
            Supplier<T> translucentEmissive
    ) {
        Float alpha = ACTIVE_ALPHA.get();
        if (alpha == null || alpha >= 1.0f) {
            return original;
        }
        if (original == cutout) {
            return translucentCutout.get();
        }
        if (original == emissive) {
            return translucentEmissive.get();
        }
        return original;
    }

    static boolean isActive() {
        return ACTIVE_ALPHA.get() != null;
    }
}
