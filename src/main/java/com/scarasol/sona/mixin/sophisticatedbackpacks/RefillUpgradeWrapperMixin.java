package com.scarasol.sona.mixin.sophisticatedbackpacks;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.refill.RefillUpgradeItem;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.refill.RefillUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedcore.api.IStorageWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.UpgradeWrapperBase;
import org.spongepowered.asm.mixin.Mixin;

import java.util.function.Consumer;

@Mixin(value = RefillUpgradeWrapper.class, remap = false)
public abstract class RefillUpgradeWrapperMixin extends UpgradeWrapperBase<RefillUpgradeWrapper, RefillUpgradeItem> {
    protected RefillUpgradeWrapperMixin(IStorageWrapper storage, ItemStack upgrade, Consumer<ItemStack> save) {
        super(storage, upgrade, save);
    }

    @WrapMethod(method = "refillItemFor")
    private void sona$observeRefill(Entity entity, Operation<Void> original) {
        if (entity instanceof ServerPlayer player) {
            // Filter templates lose source rot; observe the real inventories around the whole refill.
            RotTransactions.runInventory(player, storageWrapper.getInventoryForUpgradeProcessing(),
                    () -> original.call(entity));
        } else {
            original.call(entity);
        }
    }
}
