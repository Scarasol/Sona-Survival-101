package com.scarasol.sona.mixin;

import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.SlotItemHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SlotItemHandler.class, remap = false)
public abstract class SlotItemHandlerMixin {
    @Inject(method = "set", at = @At("RETURN"), remap = true)
    private void sona$set(ItemStack stack, CallbackInfo ci) {
        RotTransactions.recordSlotChange((Slot) (Object) this);
    }

    @Inject(method = "remove", at = @At("RETURN"), remap = true)
    private void sona$remove(int count, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordRemoved((Slot) (Object) this, cir.getReturnValue());
    }
}
