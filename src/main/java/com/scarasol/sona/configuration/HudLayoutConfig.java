package com.scarasol.sona.configuration;

import net.minecraftforge.common.ForgeConfigSpec;

public final class HudLayoutConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    public static final Position INFECTION = position("infection");
    public static final Position BEARING = position("bearing");
    public static final ForgeConfigSpec SPEC = BUILDER.build();

    public record Position(ForgeConfigSpec.DoubleValue x, ForgeConfigSpec.DoubleValue y) {}

    private static Position position(String key) {
        BUILDER.push(key);
        var pos = new Position(BUILDER.defineInRange("x", -1.0, -1.0, 1.0),
                BUILDER.defineInRange("y", -1.0, -1.0, 1.0));
        BUILDER.pop();
        return pos;
    }

    // Store fractions of the movable span, so anchored edges survive resizing.
    public static int pixel(double fraction, int span, int fallback) {
        int limit = Math.max(0, span);
        return fraction < 0 ? Math.min(limit, Math.max(0, fallback)) : (int)Math.round(fraction * limit);
    }

    public static double fraction(int pixel, int span) {
        return span <= 0 ? 0 : Math.min(1, Math.max(0, (double)pixel / span));
    }
}
