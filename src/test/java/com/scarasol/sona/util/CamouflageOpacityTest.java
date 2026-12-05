package com.scarasol.sona.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CamouflageOpacityTest {
    @Test
    void preservesNearAndMiddleOfOriginalCurve() {
        assertEquals(1.0f, CamouflageOpacity.entityAlpha(0, 1));
        assertEquals(1.0f, CamouflageOpacity.entityAlpha(64, 2));
        // At level two, t = (distanceSquared - 64) / (21^2 - 64).
        assertEquals(0.5625f, CamouflageOpacity.entityAlpha(64 + 377 * 0.25, 2));
        assertEquals(1.0f, CamouflageOpacity.entityAlpha(100_000, 0));
    }

    @Test
    void clipsAtThirtyPercentAndNeverHidesAnActiveEntity() {
        for (int amplifier : new int[]{1, 2, 4, 255}) {
            double maxDistance = 10 + 22D / amplifier;
            double span = maxDistance * maxDistance - 64;
            double floorT = 1 - Math.sqrt(0.3f);
            assertTrue(CamouflageOpacity.entityAlpha(64 + span * (floorT - 0.001), amplifier) > 0.3f);
            assertEquals(0.3f, CamouflageOpacity.entityAlpha(64 + span * (floorT + 0.001), amplifier));
            assertEquals(0.3f, CamouflageOpacity.entityAlpha(maxDistance * maxDistance, amplifier));
            assertEquals(0.3f, CamouflageOpacity.entityAlpha(100_000, amplifier));
        }
    }
}
