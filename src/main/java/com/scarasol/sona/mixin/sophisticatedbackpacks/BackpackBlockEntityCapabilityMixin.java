package com.scarasol.sona.mixin.sophisticatedbackpacks;

import com.scarasol.sona.manager.RotItemHandlerWrapper;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BackpackBlockEntity.class, remap = false)
public abstract class BackpackBlockEntityCapabilityMixin {
    @Unique
    private final RotItemHandlerWrapper.Cache sona$rotCapabilities = new RotItemHandlerWrapper.Cache();

    @Inject(method = "getCapability", at = @At("RETURN"), cancellable = true)
    private <T> void sona$wrapItemHandlerCapability(Capability<T> capability, Direction side, CallbackInfoReturnable<LazyOptional<T>> cir) {
        cir.setReturnValue(sona$rotCapabilities.wrap(capability, cir.getReturnValue()));
    }
}
