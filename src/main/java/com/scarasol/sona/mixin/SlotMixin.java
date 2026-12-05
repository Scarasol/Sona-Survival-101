package com.scarasol.sona.mixin;

import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Slot.class)
public abstract class SlotMixin {

    @Inject(method = "set", at = @At("RETURN"))
    private void sona$recordSet(ItemStack itemStack, CallbackInfo ci) {
        RotTransactions.recordSlotChange((Slot) (Object) this);
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void sona$recordRemove(int amount, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordRemoved((Slot) (Object) this, cir.getReturnValue());
    }

    @Inject(method = "setChanged", at = @At("HEAD"))
    private void sona$recordChanged(CallbackInfo ci) {
        RotTransactions.recordSlotChange((Slot) (Object) this);
    }
}
