package com.scarasol.sona.util;

import com.scarasol.sona.network.NetworkHandler;
import com.scarasol.sona.network.PositionIndicatorPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.PacketDistributor;
import java.util.UUID;
import javax.annotation.Nullable;

public final class ServerRenderEmitter {

    private ServerRenderEmitter() {
    }

    public static void emitPositionIndicator(Level level, Vec3 pos, double renderRange, int duration) {
        emitPositionIndicator(level, pos, renderRange, duration, UUID.randomUUID(), 0);
    }

    public static void emitPositionIndicator(Level level, Vec3 pos, double renderRange, int duration, UUID source, int amplifier) {
        emitPositionIndicator(level, pos, renderRange, duration, source, amplifier, null);
    }

    public static void emitPositionIndicator(Level level, Vec3 pos, double renderRange, int duration, UUID source, int amplifier, @Nullable UUID owner) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        double broadcastRange = Math.max(renderRange + 16.0D, 96.0D);
        NetworkHandler.PACKET_HANDLER.send(
                PacketDistributor.NEAR.with(() -> new PacketDistributor.TargetPoint(
                        owner == null ? null : serverLevel.getServer().getPlayerList().getPlayer(owner),
                        pos.x, pos.y, pos.z, broadcastRange, serverLevel.dimension())),
                new PositionIndicatorPacket(serverLevel.dimension().location(), source, 1 + Math.min(2, Math.max(0, amplifier)),
                        pos.x, pos.y, pos.z, renderRange, duration)
        );
    }
}
