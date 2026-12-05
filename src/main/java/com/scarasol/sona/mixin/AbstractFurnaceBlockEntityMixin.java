package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractFurnaceBlockEntity.class)
public abstract class AbstractFurnaceBlockEntityMixin {
    @WrapOperation(method = "burn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;grow(I)V"))
    private void sona$growRecipeOutput(ItemStack output, int count, Operation<Void> original,
                                      @Local(index = 6) ItemStack product) {
        RotTransactions.runRecipeOutput((AbstractFurnaceBlockEntity) (Object) this, 2, output, product, count, () -> {
            original.call(output, count);
            return null;
        });
    }

    @WrapOperation(method = "burn", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/core/NonNullList;set(ILjava/lang/Object;)Ljava/lang/Object;"))
    private Object sona$storeRecipeOutput(NonNullList<?> items, int slot, Object value, Operation<Object> original) {
        if (slot != 2 || !(value instanceof ItemStack product)) return original.call(items, slot, value);
        return RotTransactions.runRecipeOutput((AbstractFurnaceBlockEntity) (Object) this, slot, null,
                product, product.getCount(), () -> original.call(items, slot, value));
    }

    @WrapOperation(method = "burn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"))
    private void sona$consumeRecipeInput(ItemStack input, int count, Operation<Void> original) {
        RotTransactions.runRecipeConsumption((AbstractFurnaceBlockEntity) (Object) this, 0, input, count,
                () -> original.call(input, count));
    }
}
