package com.scarasol.sona.network;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.simple.SimpleChannel;

import static com.scarasol.sona.SonaMod.MODID;

public class NetworkHandler {
    private static final String PROTOCOL_VERSION = "2";
    public static final SimpleChannel PACKET_HANDLER = NetworkRegistry.newSimpleChannel(new ResourceLocation(MODID, MODID), () -> PROTOCOL_VERSION, PROTOCOL_VERSION::equals, PROTOCOL_VERSION::equals);
    private static int messageID = 0;

    public static <T> void addNetworkMessage() {
        PACKET_HANDLER.registerMessage(messageID++, RotPacket.class, RotPacket::encode, RotPacket::decode, RotPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, SoundDecoyPacket.class, SoundDecoyPacket::encode, SoundDecoyPacket::decode, SoundDecoyPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, SyncSoundPacket.class, SyncSoundPacket::encode, SyncSoundPacket::decode, SyncSoundPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, LockPacket.class, LockPacket::encode, LockPacket::decode, LockPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, SyncChatPacket.class, SyncChatPacket::encode, SyncChatPacket::decode, SyncChatPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, ChunkDataSyncPacket.class, ChunkDataSyncPacket::encode, ChunkDataSyncPacket::decode, ChunkDataSyncPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, SavedDataSyncPacket.class, SavedDataSyncPacket::encode, SavedDataSyncPacket::decode, SavedDataSyncPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, PositionIndicatorPacket.class, PositionIndicatorPacket::encode, PositionIndicatorPacket::decode, PositionIndicatorPacket::handler);
        PACKET_HANDLER.registerMessage(messageID++, DetectionWarningPacket.class, DetectionWarningPacket::encode, DetectionWarningPacket::decode,
                DetectionWarningPacket::handle, java.util.Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

}
