package com.scarasol.sona.mixin.sophisticatedcore;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.p3pp3rf1y.sophisticatedcore.inventory.InventoryHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = InventoryHandler.class, remap = false)
public abstract class InventoryHandlerMixin {
    @WrapMethod(method = "insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;")
    private ItemStack sona$insert(int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        return RotTransactions.runInsert((IItemHandler) this, -1, stack, simulate,
                () -> original.call(slot, stack, simulate));
    }

    @WrapMethod(method = "insertItem(Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;")
    private ItemStack sona$insertAll(ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        return RotTransactions.runInsert((IItemHandler) this, -1, stack, simulate,
                () -> original.call(stack, simulate));
    }

    // This NBT is the saved slot snapshot, not a stacking key.
    @WrapOperation(method = "updateSlotNbt", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/nbt/CompoundTag;equals(Ljava/lang/Object;)Z"),
            require = 1, allow = 1)
    private boolean sona$persistentState(CompoundTag previous, Object current, Operation<Boolean> original) {
        return original.call(previous, current)
                && current instanceof CompoundTag tag && RotManager.tagsEqual(previous, tag, false);
    }
}
