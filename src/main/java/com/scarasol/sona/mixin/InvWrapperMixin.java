package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = InvWrapper.class, remap = false)
public abstract class InvWrapperMixin {
    @WrapMethod(method = "insertItem")
    private ItemStack sona$insert(int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        return RotTransactions.runInsert((IItemHandler) this, slot, stack, simulate,
                () -> original.call(slot, stack, simulate));
    }
}
