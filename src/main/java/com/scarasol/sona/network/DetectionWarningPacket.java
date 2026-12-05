package com.scarasol.sona.network;

import com.scarasol.sona.client.renderer.DetectionWarningRenderer;
import com.scarasol.sona.stealth.DetectionWarning;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

public record DetectionWarningPacket(ResourceLocation dimension, List<DetectionWarning.Marker> markers) {
    public DetectionWarningPacket {
        markers = List.copyOf(markers);
    }

    static void encode(DetectionWarningPacket packet, FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(packet.dimension);
        buffer.writeVarInt(packet.markers.size());
        for (var marker : packet.markers) {
            buffer.writeVarInt(marker.entityId());
            buffer.writeByte(marker.state());
        }
    }

    static DetectionWarningPacket decode(FriendlyByteBuf buffer) {
        ResourceLocation dimension = buffer.readResourceLocation();
        int count = buffer.readVarInt();
        if (count < 0 || count > DetectionWarning.MAX_MARKERS || count > buffer.readableBytes() / 2) {
            throw new IllegalArgumentException("Invalid detection marker count: " + count);
        }
        var markers = new ArrayList<DetectionWarning.Marker>(count);
        for (int i = 0; i < count; i++) {
            markers.add(new DetectionWarning.Marker(buffer.readVarInt(), buffer.readUnsignedByte()));
        }
        return new DetectionWarningPacket(dimension, markers);
    }

    static void handle(DetectionWarningPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context reception = context.get();
        reception.enqueueWork(() -> DetectionWarningRenderer.update(packet.dimension, packet.markers));
        reception.setPacketHandled(true);
    }
}
