package com.scarasol.sona.mixin.balm;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.manager.RotTransactions;
import net.blay09.mods.balm.api.container.ContainerUtils;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = ContainerUtils.class, remap = false)
public abstract class ContainerUtilsMixin {
    @WrapMethod(method = "insertItem(Lnet/minecraft/world/Container;ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;")
    private static ItemStack sona$insert(Container container, int slot, ItemStack input, boolean simulate,
                                         Operation<ItemStack> original) {
        if (simulate || container == null || slot < 0 || slot >= container.getContainerSize()) {
            return original.call(container, slot, input, simulate);
        }
        return RotTransactions.runContainerInsert(container, slot, input, null,
                () -> original.call(container, slot, input, false));
    }

    @WrapMethod(method = "extractItem")
    private static ItemStack sona$extract(Container container, int slot, int count, boolean simulate,
                                          Operation<ItemStack> original) {
        if (container == null || slot < 0 || slot >= container.getContainerSize()) {
            return original.call(container, slot, count, simulate);
        }
        if (!simulate) RotTransactions.beforeContainerChange(container, slot);
        ItemStack result = original.call(container, slot, count, simulate);
        if (!simulate) RotTransactions.recordContainerExtraction(container, slot, result);
        if (!simulate) RotTransactions.recordContainerChange(container, slot);
        return result;
    }
}
