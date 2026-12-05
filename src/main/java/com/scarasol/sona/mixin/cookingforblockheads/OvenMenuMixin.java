package com.scarasol.sona.mixin.cookingforblockheads;

import com.scarasol.sona.accessor.mixin.IRotLiveMenu;
import net.blay09.mods.balm.api.container.ImplementedContainer;
import net.blay09.mods.cookingforblockheads.tile.OvenBlockEntity;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "net.blay09.mods.cookingforblockheads.menu.OvenMenu", remap = false)
public abstract class OvenMenuMixin implements IRotLiveMenu {
    @Shadow public abstract OvenBlockEntity getOven();

    @Override
    public @Nullable BlockEntity sona$rotLiveOwner(Slot slot, ItemStack stack) {
        OvenBlockEntity oven = getOven();
        // getInternalContainer is also the menu storage when automation is disabled.
        if (!(slot instanceof SlotItemHandler) && slot.container == oven.getInternalContainer()
                && slot.container instanceof ImplementedContainer storage
                && storage.getItems().get(slot.getContainerSlot()) == stack) {
            return oven;
        }
        return null;
    }

    @Override
    public void sona$syncData(ServerPlayer player) {
        OvenBlockEntity oven = getOven();
        var data = oven.getContainerData();
        int count = data.getCount();
        for (int index = 0; index < count; index++) {
            player.connection.send(new ClientboundContainerSetDataPacket(((net.minecraft.world.inventory.AbstractContainerMenu) (Object) this).containerId,
                    index, data.get(index)));
        }
    }
}
