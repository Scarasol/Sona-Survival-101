package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ItemHandlerHelper.class, remap = false)
public abstract class ItemHandlerHelperMixin {
    @WrapMethod(method = {"insertItem", "insertItemStacked"})
    private static ItemStack sona$insert(IItemHandler handler, ItemStack stack, boolean simulate,
                                         Operation<ItemStack> original) {
        if (handler == null) return original.call(handler, stack, simulate);
        return RotTransactions.runInsert(handler, -1, stack, simulate,
                () -> original.call(handler, stack, simulate));
    }

    @WrapMethod(method = "giveItemToPlayer(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;I)V")
    private static void sona$give(Player player, ItemStack stack, int preferredSlot, Operation<Void> original) {
        if (player instanceof ServerPlayer serverPlayer) {
            RotTransactions.give(serverPlayer, stack, () -> original.call(player, stack, preferredSlot));
        } else original.call(player, stack, preferredSlot);
    }

    @WrapOperation(method = "giveItemToPlayer(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;I)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z",
                    remap = true))
    private static boolean sona$giveOverflow(Level level, Entity entity, Operation<Boolean> original) {
        boolean added = original.call(level, entity);
        if (added && entity instanceof ItemEntity item) RotTransactions.recordOutput(item);
        return added;
    }

    @Inject(method = "canItemStacksStack", at = @At("RETURN"), cancellable = true)
    private static void sona$stackable(ItemStack first, ItemStack second, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValue() && RotManager.isRotTracked(first) && RotManager.isRotTracked(second)
                && first.getItem() == second.getItem() && RotManager.isRotStackable()
                && RotManager.sameGroup(first, second)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "canItemStacksStackRelaxed", at = @At("RETURN"), cancellable = true)
    private static void sona$stackableRelaxed(ItemStack first, ItemStack second, CallbackInfoReturnable<Boolean> cir) {
        if (first.isStackable()) sona$stackable(first, second, cir);
    }
}
