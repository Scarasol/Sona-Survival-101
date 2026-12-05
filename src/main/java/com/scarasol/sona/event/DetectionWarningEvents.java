package com.scarasol.sona.event;

import com.scarasol.sona.network.DetectionWarningPacket;
import com.scarasol.sona.network.NetworkHandler;
import com.scarasol.sona.stealth.CamouflageDetection;
import com.scarasol.sona.stealth.DetectionWarning;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

@Mod.EventBusSubscriber
public class DetectionWarningEvents {
    private static final Map<ServerPlayer, DetectionWarningPacket> LAST_WARNINGS = new WeakHashMap<>();

    @SubscribeEvent
    public static void updateWarnings(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) return;
        CamouflageDetection.tick(player);
        if (player.connection == null || (player.tickCount + player.getId()) % 4 != 0) return;
        var markers = CamouflageDetection.warningsEnabled(player) ? DetectionWarning.collect(player) : List.<DetectionWarning.Marker>of();
        var packet = new DetectionWarningPacket(player.level().dimension().location(), markers);
        var previous = LAST_WARNINGS.put(player, packet);
        if (!packet.equals(previous)) NetworkHandler.PACKET_HANDLER.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
