package com.scarasol.sona.accessor.mixin;

import net.minecraft.world.inventory.Slot;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

public interface IRotLiveMenu {
    @Nullable BlockEntity sona$rotLiveOwner(Slot slot, ItemStack stack);

    void sona$syncData(ServerPlayer player);
}
