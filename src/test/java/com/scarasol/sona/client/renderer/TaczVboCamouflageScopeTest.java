package com.scarasol.sona.client.renderer;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaczVboCamouflageScopeTest {
    @Test
    void noCamouflageLeavesShaderColorAndMaterialsUntouched() {
        float[] incoming = {0.2f, 0.4f, 0.6f, 0.8f};
        AtomicInteger colorWrites = new AtomicInteger();
        Object cutout = new Object();
        Object emissive = new Object();

        String result = TaczVboCamouflageScope.withEntityAlpha(1.0f, incoming, ignored -> colorWrites.incrementAndGet(), () -> {
            assertFalse(TaczVboCamouflageScope.isActive());
            assertSame(cutout, TaczVboCamouflageScope.mapKnownMaterial(
                    cutout, cutout, emissive, Object::new, Object::new));
            return "drawn";
        });

        assertEquals("drawn", result);
        assertEquals(0, colorWrites.get());
        assertArrayEquals(new float[]{0.2f, 0.4f, 0.6f, 0.8f}, incoming);
    }

    @Test
    void camouflageMultipliesOnlyShaderAlphaAndMapsKnownMaterialsInScope() {
        float[] incoming = {0.2f, 0.4f, 0.6f, 0.8f};
        AtomicReference<float[]> shaderColor = new AtomicReference<>(incoming.clone());
        AtomicInteger materialFactories = new AtomicInteger();
        Object cutout = new Object();
        Object emissive = new Object();
        Object translucentCutout = new Object();
        Object translucentEmissive = new Object();
        Object unknown = new Object();

        TaczVboCamouflageScope.withEntityAlpha(0.75f, incoming, color -> shaderColor.set(color.clone()), () -> {
            assertTrue(TaczVboCamouflageScope.isActive());
            assertArrayEquals(new float[]{0.2f, 0.4f, 0.6f, 0.45f}, shaderColor.get(), 1e-6f);
            assertSame(translucentCutout, TaczVboCamouflageScope.mapKnownMaterial(
                    cutout, cutout, emissive, () -> {
                        materialFactories.incrementAndGet();
                        return translucentCutout;
                    }, () -> {
                        materialFactories.incrementAndGet();
                        return translucentEmissive;
                    }));
            assertSame(translucentEmissive, TaczVboCamouflageScope.mapKnownMaterial(
                    emissive, cutout, emissive, () -> {
                        materialFactories.incrementAndGet();
                        return translucentCutout;
                    }, () -> {
                        materialFactories.incrementAndGet();
                        return translucentEmissive;
                    }));
            assertSame(unknown, TaczVboCamouflageScope.mapKnownMaterial(
                    unknown, cutout, emissive, () -> {
                        materialFactories.incrementAndGet();
                        return translucentCutout;
                    }, () -> {
                        materialFactories.incrementAndGet();
                        return translucentEmissive;
                    }));
            return null;
        });

        assertEquals(2, materialFactories.get());
        assertArrayEquals(incoming, shaderColor.get());
        assertFalse(TaczVboCamouflageScope.isActive());
    }

    @Test
    void camouflageRestoresShaderAndScopeWhenDrawThrows() {
        float[] incoming = {0.3f, 0.5f, 0.7f, 0.9f};
        AtomicReference<float[]> shaderColor = new AtomicReference<>(incoming.clone());
        IllegalStateException failure = new IllegalStateException("draw failed");

        IllegalStateException thrown = assertThrows(IllegalStateException.class, () ->
                TaczVboCamouflageScope.withEntityAlpha(0.5f, incoming, color -> shaderColor.set(color.clone()), () -> {
                    assertTrue(TaczVboCamouflageScope.isActive());
                    throw failure;
                }));

        assertSame(failure, thrown);
        assertArrayEquals(incoming, shaderColor.get());
        assertFalse(TaczVboCamouflageScope.isActive());
    }

    @Test
    void farVboMultipliesMaterialAlphaByFloorAndRestoresItAfterDrawing() {
        float[] incoming = {1.0f, 0.9f, 0.8f, 0.7f};
        AtomicReference<float[]> shaderColor = new AtomicReference<>(incoming.clone());

        TaczVboCamouflageScope.withEntityAlpha(0.3f, incoming, color -> shaderColor.set(color.clone()), () -> {
            assertArrayEquals(new float[]{1.0f, 0.9f, 0.8f, 0.21f}, shaderColor.get(), 1e-6f);
            return null;
        });

        assertFalse(TaczVboCamouflageScope.isActive());
        assertArrayEquals(incoming, shaderColor.get());
    }
}
