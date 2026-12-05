package com.scarasol.sona.mixin.zombiekit;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.scarasol.zombiekit.block.entity.VacuumPackagingMachineBlockEntity", remap = false)
public abstract class VacuumPackagingMachineBlockEntityMixin {
    @WrapMethod(method = "packageFood()V", remap = false, require = 0)
    private void sona$observePackaging(Operation<Void> original) {
        RotTransactions.runPackaging((Container) (Object) this, 0, 1, () -> original.call());
    }
}
