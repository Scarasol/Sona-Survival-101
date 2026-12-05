package com.scarasol.sona.mixin;

import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NonNullList.class)
public abstract class NonNullListMixin<E> {
    @Shadow @Final private E defaultValue;

    @Inject(method = "get", at = @At("RETURN"))
    private void sona$identifyStorage(int slot, CallbackInfoReturnable<E> cir) {
        if (defaultValue instanceof ItemStack) {
            RotTransactions.recordListRead((NonNullList<?>) (Object) this, slot, cir.getReturnValue());
        }
    }

    @SuppressWarnings("unchecked")
    @Inject(method = "set", at = @At("RETURN"))
    private void sona$observeReplacement(int slot, E value, CallbackInfoReturnable<E> cir) {
        if (defaultValue instanceof ItemStack && value instanceof ItemStack stack
                && cir.getReturnValue() instanceof ItemStack previous) {
            RotTransactions.recordListReplacement((NonNullList<ItemStack>) (Object) this, slot, previous, stack);
        }
    }
}
