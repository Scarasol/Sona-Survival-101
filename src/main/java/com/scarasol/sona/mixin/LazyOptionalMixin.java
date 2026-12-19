package com.scarasol.sona.mixin;

import com.scarasol.sona.accessor.mixin.IRotItemHandlerOptional;
import com.scarasol.sona.manager.RotHandlerObservation;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import org.apache.commons.lang3.mutable.Mutable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LazyOptional.class, remap = false)
public abstract class LazyOptionalMixin<T> implements IRotItemHandlerOptional {
    @Shadow @Final private Object lock;
    @Shadow private Mutable<T> resolved;
    @Shadow private boolean isValid;
    @Unique private volatile boolean sona$itemHandler;
    @Unique private volatile boolean sona$registrationDone;

    @Override
    public void sona$markItemHandler() {
        if (sona$registrationDone) return;
        synchronized (lock) {
            if (!isValid) return;
            sona$itemHandler = true;
            if (resolved != null && resolved.getValue() instanceof IItemHandler handler) {
                RotHandlerObservation.register(handler);
                sona$registrationDone = true;
            }
        }
    }

    @Inject(method = "getValue", at = @At("RETURN"))
    private void sona$registerItemHandler(CallbackInfoReturnable<T> cir) {
        if (!sona$registrationDone && sona$itemHandler && isValid && cir.getReturnValue() instanceof IItemHandler handler) {
            RotHandlerObservation.register(handler);
            sona$registrationDone = true;
        }
    }
}
