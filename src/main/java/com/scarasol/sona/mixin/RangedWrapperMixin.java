package com.scarasol.sona.mixin;

import com.scarasol.sona.accessor.mixin.IRotInventoryView;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.wrapper.RangedWrapper;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = RangedWrapper.class, remap = false)
public abstract class RangedWrapperMixin implements IRotInventoryView {
    @Shadow @Final private IItemHandlerModifiable compose;
    @Shadow @Final private int minSlot;

    @Override
    public Object sona$rotInventory(int slot) {
        return compose;
    }

    @Override
    public int sona$rotSlot(int slot) {
        return slot + minSlot;
    }
}
