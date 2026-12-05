package com.scarasol.sona.mixin;

import com.scarasol.sona.accessor.mixin.IRotInventoryView;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = CombinedInvWrapper.class, remap = false)
public abstract class CombinedInvWrapperMixin implements IRotInventoryView {
    @Shadow protected abstract int getIndexForSlot(int slot);
    @Shadow protected abstract IItemHandlerModifiable getHandlerFromIndex(int index);
    @Shadow protected abstract int getSlotFromIndex(int slot, int index);

    @Override
    public Object sona$rotInventory(int slot) {
        return getHandlerFromIndex(getIndexForSlot(slot));
    }

    @Override
    public int sona$rotSlot(int slot) {
        return getSlotFromIndex(slot, getIndexForSlot(slot));
    }
}
