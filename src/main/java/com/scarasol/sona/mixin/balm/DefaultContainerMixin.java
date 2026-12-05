package com.scarasol.sona.mixin.balm;

import com.scarasol.sona.manager.RotTransactions;
import net.blay09.mods.balm.api.container.DefaultContainer;
import net.blay09.mods.balm.api.container.ImplementedContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = DefaultContainer.class, remap = false)
public abstract class DefaultContainerMixin implements ImplementedContainer {
    @Override
    public ItemStack getItem(int slot) {
        ItemStack stack = ImplementedContainer.super.getItem(slot);
        RotTransactions.recordContainerRead(this, slot, stack);
        return stack;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (getItems().get(slot) != stack || stack.getCount() > getMaxStackSize()) {
            RotTransactions.beforeContainerChange(this, slot);
        }
        ImplementedContainer.super.setItem(slot, stack);
        RotTransactions.recordContainerChange(this, slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        RotTransactions.beforeContainerChange(this, slot);
        ItemStack result = ImplementedContainer.super.removeItem(slot, amount);
        RotTransactions.recordContainerExtraction(this, slot, result);
        RotTransactions.recordContainerChange(this, slot);
        return result;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        RotTransactions.beforeContainerChange(this, slot);
        ItemStack result = ImplementedContainer.super.removeItemNoUpdate(slot);
        RotTransactions.recordContainerExtraction(this, slot, result);
        RotTransactions.recordContainerChange(this, slot);
        return result;
    }

    @Override
    public void clearContent() {
        for (int slot = 0; slot < getContainerSize(); slot++) RotTransactions.beforeContainerChange(this, slot);
        ImplementedContainer.super.clearContent();
        for (int slot = 0; slot < getContainerSize(); slot++) RotTransactions.recordContainerChange(this, slot);
    }
}
