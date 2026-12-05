package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.scarasol.sona.compat.ShaderCompatUtil;
import com.scarasol.sona.util.CamouflageOpacity;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.ModList;

import java.util.function.Supplier;

public final class CamouflageRenderUtil {
    private static final ThreadLocal<Boolean> BUFFER_ALPHA_BYPASS = new ThreadLocal<>();

    private CamouflageRenderUtil() {
    }

    public static float itemAlpha(float alpha) {
        if (alpha >= 1.0f) {
            return 1.0f;
        }

        // Thin held-item geometry fades faster until it reaches the same floor.
        float positiveAlpha = Math.max(0.0f, alpha);
        return Math.max(CamouflageOpacity.MINIMUM, positiveAlpha * positiveAlpha);
    }

    public static RenderType entityRenderType(ResourceLocation texture) {
        return ModList.get().isLoaded("oculus") && ShaderCompatUtil.isShaderActive()
                ? RenderType.entityTranslucent(texture) : SonaRenderType.entityDither(texture);
    }

    public static boolean bypassesBufferAlpha() {
        return BUFFER_ALPHA_BYPASS.get() == Boolean.TRUE;
    }

    public static <T> T withoutBufferAlpha(Supplier<T> operation) {
        if (bypassesBufferAlpha()) {
            return operation.get();
        }

        BUFFER_ALPHA_BYPASS.set(true);
        try {
            return operation.get();
        } finally {
            BUFFER_ALPHA_BYPASS.remove();
        }
    }

    public static VertexConsumer getBufferWithoutAlpha(MultiBufferSource source, RenderType renderType) {
        return withoutBufferAlpha(() -> source.getBuffer(renderType));
    }

    public static VertexConsumer withItemBufferAlpha(Supplier<VertexConsumer> getBuffer, float alpha) {
        return new AlphaVertexConsumer(withoutBufferAlpha(getBuffer), itemAlpha(alpha));
    }
}
