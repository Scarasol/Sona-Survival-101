package com.scarasol.sona.network;

import com.scarasol.sona.client.renderer.ClientRenderDispatcher;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;
import java.util.UUID;

public record PositionIndicatorPacket(ResourceLocation dimension, UUID source, int tier,
                                      double x, double y, double z, double renderRange, int duration) {

    public static PositionIndicatorPacket decode(FriendlyByteBuf buf) {
        return new PositionIndicatorPacket(buf.readResourceLocation(), buf.readUUID(), buf.readUnsignedByte(),
                buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readInt());
    }

    public static void encode(PositionIndicatorPacket msg, FriendlyByteBuf buf) {
        buf.writeResourceLocation(msg.dimension);
        buf.writeUUID(msg.source);
        buf.writeByte(msg.tier);
        buf.writeDouble(msg.x);
        buf.writeDouble(msg.y);
        buf.writeDouble(msg.z);
        buf.writeDouble(msg.renderRange);
        buf.writeInt(msg.duration);
    }

    public static void handler(PositionIndicatorPacket msg, Supplier<NetworkEvent.Context> context) {
        context.get().enqueueWork(() -> {
            if (!context.get().getDirection().getReceptionSide().isServer()) {
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientRenderDispatcher.handlePositionIndicator(msg));
            }
        });
        context.get().setPacketHandled(true);
    }

}
