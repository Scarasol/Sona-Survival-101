package com.scarasol.sona.client.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamouflageRenderUtilTest {
    @Test
    void clampsAfterSquaringAndPreservesHigherValues() {
        assertEquals(0.3f, CamouflageRenderUtil.itemAlpha(0.0f));
        assertEquals(0.3f, CamouflageRenderUtil.itemAlpha(0.3f));
        assertEquals(0.3f, CamouflageRenderUtil.itemAlpha(0.5f));
        assertEquals(0.5625f, CamouflageRenderUtil.itemAlpha(0.75f));
        assertEquals(1.0f, CamouflageRenderUtil.itemAlpha(1.0f));
    }

    @Test
    void nestedBufferFallbacksDoNotMultiplyCamouflageTwice() {
        AtomicInteger colorAlpha = new AtomicInteger(-1);
        VertexConsumer raw = (VertexConsumer) Proxy.newProxyInstance(
                VertexConsumer.class.getClassLoader(), new Class<?>[]{VertexConsumer.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("color")) {
                        colorAlpha.set((int) args[3]);
                    }
                    return proxy;
                });
        Supplier<VertexConsumer> inner = () -> CamouflageRenderUtil.bypassesBufferAlpha()
                ? raw : CamouflageRenderUtil.withItemBufferAlpha(() -> raw, 0.3f);

        VertexConsumer wrapped = CamouflageRenderUtil.withItemBufferAlpha(inner, 0.3f);
        wrapped.color(10, 20, 30, 200);
        assertEquals(60, colorAlpha.get());
        VertexConsumer explicit = CamouflageRenderUtil.withoutBufferAlpha(inner);
        assertSame(raw, explicit);
        explicit.color(10, 20, 30, 0);
        assertEquals(0, colorAlpha.get());
        assertFalse(CamouflageRenderUtil.bypassesBufferAlpha());
    }

    @Test
    void nestedAndFailedLookupsRestoreTheBypass() {
        assertThrows(IllegalStateException.class, () -> CamouflageRenderUtil.withoutBufferAlpha(() -> {
            CamouflageRenderUtil.withoutBufferAlpha(() -> {
                assertTrue(CamouflageRenderUtil.bypassesBufferAlpha());
                return null;
            });
            assertTrue(CamouflageRenderUtil.bypassesBufferAlpha());
            throw new IllegalStateException();
        }));
        assertFalse(CamouflageRenderUtil.bypassesBufferAlpha());
    }
}
