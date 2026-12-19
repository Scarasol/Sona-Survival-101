package com.scarasol.sona.client.renderer;

import com.scarasol.sona.network.PositionIndicatorPacket;
import net.minecraft.client.Minecraft;

public final class PositionIndicatorManager {
    private static final double MIN_DISTANCE_SQR = 8 * 8;
    static final BearingSignals SIGNALS = new BearingSignals();

    private PositionIndicatorManager() {}

    static void addIndicator(PositionIndicatorPacket packet) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimension().location().equals(packet.dimension())
                || mc.player.getUUID().equals(packet.source()) || packet.tier() < 1 || packet.tier() > 3) return;
        addIndicator(packet, mc.player.distanceToSqr(packet.x(), packet.y(), packet.z()), mc.level.getGameTime());
    }

    static void addIndicator(PositionIndicatorPacket packet, double distanceSqr, long now) {
        // Reject near reports before caching them; movement alone must not toggle a signal.
        if (distanceSqr < MIN_DISTANCE_SQR) return;
        SIGNALS.put(packet.source(), packet.x(), packet.y(), packet.z(), packet.renderRange(),
                packet.tier(), now, packet.duration());
    }

    public static void clear() { SIGNALS.clear(); }
}
