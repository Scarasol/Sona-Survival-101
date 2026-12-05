package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ItemStackHandler.class, remap = false)
public abstract class ItemStackHandlerMixin {
    @Inject(method = "getStackInSlot", at = @At("HEAD"))
    private void sona$beforeRead(int slot, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.beforeHandlerAccess((IItemHandler) this, slot);
    }

    @Inject(method = "getStackInSlot", at = @At("RETURN"))
    private void sona$identifyRead(int slot, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordHandlerRead((IItemHandler) this, slot, cir.getReturnValue());
    }

    @Inject(method = "setStackInSlot", at = @At("HEAD"))
    private void sona$beforeWrite(int slot, ItemStack stack, CallbackInfo ci) {
        RotTransactions.beforeHandlerChange((IItemHandler) this, slot);
    }

    @Inject(method = "setStackInSlot", at = @At("RETURN"))
    private void sona$afterWrite(int slot, ItemStack stack, CallbackInfo ci) {
        RotTransactions.recordHandlerChange((IItemHandler) this, slot);
    }

    @Inject(method = "extractItem", at = @At("HEAD"))
    private void sona$beforeExtract(int slot, int count, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (simulate) RotTransactions.beforeHandlerAccess((IItemHandler) this, slot);
        else RotTransactions.beforeHandlerChange((IItemHandler) this, slot);
    }

    @Inject(method = "extractItem", at = @At("RETURN"))
    private void sona$afterExtract(int slot, int count, boolean simulate, CallbackInfoReturnable<ItemStack> cir) {
        if (!simulate) RotTransactions.recordExtraction((IItemHandler) this, slot, cir.getReturnValue());
        if (!simulate) RotTransactions.recordHandlerChange((IItemHandler) this, slot);
    }

    @WrapMethod(method = "insertItem")
    private ItemStack sona$insert(int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        return RotTransactions.runInsert((IItemHandler) this, slot, stack, simulate,
                () -> original.call(slot, stack, simulate));
    }
}
