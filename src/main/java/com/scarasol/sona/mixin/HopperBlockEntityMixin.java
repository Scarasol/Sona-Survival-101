package com.scarasol.sona.mixin;

import com.scarasol.sona.accessor.mixin.IBaseContainerBlockEntityAccessor;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(HopperBlockEntity.class)
public abstract class HopperBlockEntityMixin {
    @WrapMethod(method = "addItem(Lnet/minecraft/world/Container;Lnet/minecraft/world/Container;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/item/ItemStack;")
    private static ItemStack sona$insert(Container source, Container destination, ItemStack stack,
                                         Direction side, Operation<ItemStack> original) {
        Level level = destination instanceof BlockEntity block ? block.getLevel() : null;
        return RotTransactions.runContainerInsert(destination, stack, level,
                () -> original.call(source, destination, stack, side));
    }

    @Inject(method = "getSourceContainer", at = @At(value = "RETURN"), cancellable = true)
    private static void onGetContainerAt(Level level, Hopper hopper, CallbackInfoReturnable<Container> cir){
        if (cir.getReturnValue() != null && level.getBlockEntity(BlockPos.containing(hopper.getLevelX(), hopper.getLevelY() + 1.0D, hopper.getLevelZ())) instanceof IBaseContainerBlockEntityAccessor baseContainerBlockEntityAccessor && baseContainerBlockEntityAccessor.isLocked())
            cir.setReturnValue(null);

    }

}
