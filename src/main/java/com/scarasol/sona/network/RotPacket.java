package com.scarasol.sona.network;

import com.scarasol.sona.manager.RotManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

public class RotPacket{

    private final double rotValue;
    private final int slotInt;
    private final boolean isInventory;

    public RotPacket(double rotValue, int slotInt, boolean isInventory) {
        this.rotValue = rotValue;
        this.slotInt = slotInt;
        this.isInventory = isInventory;
    }

    public static RotPacket decode(FriendlyByteBuf buf) {
        return new RotPacket(buf.readDouble(), buf.readInt(), buf.readBoolean());
    }

    public static void encode(RotPacket msg, FriendlyByteBuf buf) {
        buf.writeDouble(msg.rotValue);
        buf.writeInt(msg.slotInt);
        buf.writeBoolean(msg.isInventory);
    }

    public double getRotValue() {
        return this.rotValue;
    }

    public int getSlotInt() {
        return slotInt;
    }

    public boolean isInventory() {
        return isInventory;
    }

    public static void handler(RotPacket msg, Supplier<NetworkEvent.Context> context) {
        NetworkEvent.Context ctx = context.get();
        if (!ctx.getDirection().getReceptionSide().isServer()) {
            ctx.enqueueWork(() -> {
                var player = Minecraft.getInstance().player;
                if (player == null) return;
                ItemStack stack;
                if (msg.isInventory()) {
                    Inventory inventory = player.getInventory();
                    int index = msg.getSlotInt();
                    if (index < 0 || index >= inventory.getContainerSize()) return;
                    stack = inventory.getItem(index);
                } else {
                    var menu = player.containerMenu;
                    int index = msg.getSlotInt();
                    if (index < 0 || index >= menu.slots.size()) return;
                    stack = menu.slots.get(index).getItem();
                    menu.slots.get(index).setChanged();
                }
                if (!stack.isEmpty()) RotManager.putRot(stack, msg.getRotValue());
            });
        }
        ctx.setPacketHandled(true);
    }
}
