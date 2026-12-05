package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.CreativeRotTransfers;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.InventoryMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(CreativeModeInventoryScreen.class)
public abstract class CreativeModeInventoryScreenMixin {
    @WrapOperation(method = "slotClicked", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/CreativeModeInventoryScreen$ItemPickerMenu;clicked(IILnet/minecraft/world/inventory/ClickType;Lnet/minecraft/world/entity/player/Player;)V"),
            require = 1, allow = 1)
    private void sona$settlePickerClick(CreativeModeInventoryScreen.ItemPickerMenu menu,
                                       int slot, int button, ClickType type, Player player, Operation<Void> original) {
        CreativeRotTransfers.runClick(menu, button, type, player, () -> original.call(menu, slot, button, type, player));
    }

    @WrapOperation(method = "slotClicked", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/InventoryMenu;clicked(IILnet/minecraft/world/inventory/ClickType;Lnet/minecraft/world/entity/player/Player;)V"),
            require = 1, allow = 1)
    private void sona$settleInventoryClick(InventoryMenu menu, int slot, int button, ClickType type, Player player,
                                           Operation<Void> original) {
        CreativeRotTransfers.runClick(menu, button, type, player, () -> original.call(menu, slot, button, type, player));
    }
}
