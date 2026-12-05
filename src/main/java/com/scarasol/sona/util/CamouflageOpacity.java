package com.scarasol.sona.util;

public final class CamouflageOpacity {
    public static final float MINIMUM = 0.3f;

    private CamouflageOpacity() {
    }

    public static float entityAlpha(double distanceSquared, double amplifier) {
        if (amplifier <= 0) {
            return 1.0f;
        }

        double maxDist = 10 + 22D / amplifier;
        double t = Math.min(Math.max((distanceSquared - 64) / (maxDist * maxDist - 64), 0), 1);
        return Math.max(MINIMUM, (float) ((1 - t) * (1 - t)));
    }
}
