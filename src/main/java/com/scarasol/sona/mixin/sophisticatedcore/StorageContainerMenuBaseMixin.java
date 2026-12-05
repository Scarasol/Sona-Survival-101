package com.scarasol.sona.mixin.sophisticatedcore;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.RotManager;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedcore.common.gui.StorageContainerMenuBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = StorageContainerMenuBase.class, remap = false)
public abstract class StorageContainerMenuBaseMixin {
    @WrapOperation(method = {"triggerSlotListeners", "synchronizeSlotToRemote"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;matches(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
                    remap = true),
            require = 2, allow = 2)
    private boolean sona$fullState(ItemStack first, ItemStack second, Operation<Boolean> original) {
        return original.call(first, second) && RotManager.sameFullStack(first, second);
    }

    @WrapOperation(method = "triggerSlotListeners", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;equals(Lnet/minecraft/world/item/ItemStack;Z)Z"),
            require = 1, allow = 1)
    private boolean sona$sharedState(ItemStack first, ItemStack second, boolean shareTags, Operation<Boolean> original) {
        return original.call(first, second, shareTags) && RotManager.sameSharedStack(first, second);
    }
}
