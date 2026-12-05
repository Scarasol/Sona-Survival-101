package com.scarasol.sona.mixin;

import com.scarasol.sona.manager.RotManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CompoundTag.class)
public abstract class CompoundTagMixin implements Tag {

    @Inject(method = "equals", cancellable = true, at = @At("HEAD"))
    private void sona$compatibleEquals(Object object, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(object instanceof CompoundTag other
                && RotManager.tagsEqual((CompoundTag) (Object) this, other, true));
    }

    @Inject(method = "hashCode", cancellable = true, at = @At("HEAD"))
    private void sona$compatibleHash(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(RotManager.tagHash((CompoundTag) (Object) this, true));
    }
}
