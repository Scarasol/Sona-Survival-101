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
            buffer.writeVarInt(marker.state());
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
            int entityId = buffer.readVarInt();
            int state = buffer.readVarInt();
            if (state < 0 || state > DetectionWarning.NOTICING + DetectionWarning.MAX_NOTICING_PROGRESS) {
                throw new IllegalArgumentException("Invalid detection marker state: " + state);
            }
            markers.add(new DetectionWarning.Marker(entityId, state));
        }
        return new DetectionWarningPacket(dimension, markers);
    }

    static void handle(DetectionWarningPacket packet, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context reception = context.get();
        reception.enqueueWork(() -> DetectionWarningRenderer.update(packet.dimension, packet.markers));
        reception.setPacketHandled(true);
    }
}
