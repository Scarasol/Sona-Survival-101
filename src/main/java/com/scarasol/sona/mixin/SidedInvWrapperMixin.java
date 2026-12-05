package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.accessor.mixin.IRotInventoryView;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.Direction;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.wrapper.SidedInvWrapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = SidedInvWrapper.class, remap = false)
public abstract class SidedInvWrapperMixin implements IRotInventoryView {
    @Shadow @Final protected WorldlyContainer inv;
    @Shadow @Final protected Direction side;

    @Override
    public Object sona$rotInventory(int slot) {
        return inv;
    }

    @Override
    public int sona$rotSlot(int slot) {
        return SidedInvWrapper.getSlot(inv, slot, side);
    }

    @WrapMethod(method = "insertItem")
    private ItemStack sona$insert(int slot, ItemStack stack, boolean simulate, Operation<ItemStack> original) {
        return RotTransactions.runInsert((IItemHandler) this, slot, stack, simulate,
                () -> original.call(slot, stack, simulate));
    }
}
