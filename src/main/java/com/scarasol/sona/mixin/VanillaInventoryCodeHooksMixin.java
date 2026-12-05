package com.scarasol.sona.mixin;

import com.scarasol.sona.accessor.mixin.IBaseContainerBlockEntityAccessor;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import org.apache.commons.lang3.tuple.Pair;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import java.util.Optional;

@Mixin(VanillaInventoryCodeHooks.class)
public abstract class VanillaInventoryCodeHooksMixin {
    @WrapMethod(method = "extractHook", remap = false)
    private static Boolean sona$extract(Level level, Hopper destination, Operation<Boolean> original) {
        return RotTransactions.runContainer(destination, level, () -> original.call(level, destination));
    }

    @WrapOperation(method = "lambda$extractHook$0", remap = false,
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/items/IItemHandler;extractItem(IIZ)Lnet/minecraft/world/item/ItemStack;", remap = false))
    private static ItemStack sona$source(IItemHandler handler, int slot, int count, boolean simulate,
                                         Operation<ItemStack> original) {
        ItemStack extracted = original.call(handler, slot, count, simulate);
        if (!simulate) RotTransactions.recordSource(extracted);
        return extracted;
    }

    @WrapMethod(method = "putStackInInventoryAllSlots", remap = false)
    private static ItemStack sona$insert(BlockEntity source, Object destination, IItemHandler handler,
                                         ItemStack stack, Operation<ItemStack> original) {
        return RotTransactions.runInsert(handler, -1, stack, false,
                () -> original.call(source, destination, handler, stack));
    }

    @Inject(method = "getItemHandler(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/block/entity/Hopper;Lnet/minecraft/core/Direction;)Ljava/util/Optional;", remap = false, cancellable = true, at = @At("RETURN"), locals = LocalCapture.CAPTURE_FAILSOFT)
    private static void onGetItemHandler(Level level, Hopper hopper, Direction hopperFacing, CallbackInfoReturnable<Optional<Pair<IItemHandler, Object>>> cir, double x, double y, double z){
        if (cir.getReturnValue().isPresent()){
            if (level.getBlockEntity(new BlockPos(Mth.floor(x), Mth.floor(y), Mth.floor(z))) instanceof IBaseContainerBlockEntityAccessor baseContainerBlockEntityAccessor && baseContainerBlockEntityAccessor.isLocked())
                cir.setReturnValue(Optional.empty());
        }
    }
}
