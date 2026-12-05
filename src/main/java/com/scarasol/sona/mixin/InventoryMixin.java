package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Inventory.class)
public abstract class InventoryMixin {
    @Shadow @Final public Player player;
    @Shadow public int selected;

    @Inject(method = "getItem", at = @At("HEAD"))
    private void sona$beforeRead(int slot, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.beforeInventoryAccess((Inventory) (Object) this, slot);
    }

    @Inject(method = "getItem", at = @At("RETURN"))
    private void sona$rememberRead(int slot, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordInventoryRead((Inventory) (Object) this, slot, cir.getReturnValue());
    }

    @Inject(method = "getSelected", at = @At("HEAD"))
    private void sona$beforeSelected(CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.beforeInventoryAccess((Inventory) (Object) this, selected);
    }

    @Inject(method = "getSelected", at = @At("RETURN"))
    private void sona$rememberSelected(CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordInventoryRead((Inventory) (Object) this, selected, cir.getReturnValue());
    }

    @Inject(method = "removeItem(II)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"))
    private void sona$beforeRemove(int slot, int count, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.beforeInventoryChange((Inventory) (Object) this, slot);
    }

    @Inject(method = "removeItem(II)Lnet/minecraft/world/item/ItemStack;", at = @At("RETURN"))
    private void sona$afterRemove(int slot, int count, CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordInventoryChange((Inventory) (Object) this, slot);
    }

    @Inject(method = "setItem", at = @At("HEAD"))
    private void sona$beforeWrite(int slot, ItemStack stack, CallbackInfo ci) {
        RotTransactions.beforeInventoryChange((Inventory) (Object) this, slot);
    }

    @Inject(method = "setItem", at = @At("RETURN"))
    private void sona$afterWrite(int slot, ItemStack stack, CallbackInfo ci) {
        RotTransactions.recordInventoryChange((Inventory) (Object) this, slot);
    }

    @Inject(method = "add(ILnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"))
    private void sona$beforeAdd(int slot, ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        RotTransactions.beforeInventoryChange((Inventory) (Object) this, slot);
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;onInventoryTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;II)V",
            remap = false))
    private void sona$tickItem(ItemStack stack, Level level, Player owner,
                               int slot, int selected, Operation<Void> original) {
        if (owner instanceof ServerPlayer serverPlayer) {
            RotTransactions.runAutomation(serverPlayer, () -> RotManager.runInventoryTick(
                    (Inventory) (Object) this, stack, slot,
                    () -> original.call(stack, level, owner, slot, selected)));
        } else {
            RotManager.runInventoryTick((Inventory) (Object) this, stack, slot,
                    () -> original.call(stack, level, owner, slot, selected));
        }
    }

    @WrapMethod(method = "addResource(ILnet/minecraft/world/item/ItemStack;)I")
    private int sona$add(int slot, ItemStack input, Operation<Integer> original) {
        ItemStack source = input.copy();
        ItemStack remainder = RotTransactions.runContainerInsert((Inventory) (Object) this, slot, input,
                player.level(), () -> source.copyWithCount(original.call(slot, input)));
        return remainder.getCount();
    }
}
