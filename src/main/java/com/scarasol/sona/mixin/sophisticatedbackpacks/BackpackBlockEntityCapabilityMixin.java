package com.scarasol.sona.mixin.sophisticatedbackpacks;

import com.scarasol.sona.accessor.mixin.IRotItemHandlerOptional;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BackpackBlockEntity.class, remap = false)
public abstract class BackpackBlockEntityCapabilityMixin {
    @Inject(method = "getCapability", at = @At("RETURN"))
    private <T> void sona$observeItemHandler(Capability<T> capability, Direction side, CallbackInfoReturnable<LazyOptional<T>> cir) {
        LazyOptional<T> original = cir.getReturnValue();
        if (capability == ForgeCapabilities.ITEM_HANDLER && original != null && original.isPresent()) {
            ((IRotItemHandlerOptional) (Object) original).sona$markItemHandler();
        }
    }
}
