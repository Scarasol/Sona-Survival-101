package com.scarasol.sona.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.scarasol.sona.manager.CreativeRotTransfers;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin {
    @Shadow private int quickcraftType;

    @WrapOperation(method = "doClick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/Slot;safeInsert(Lnet/minecraft/world/item/ItemStack;I)Lnet/minecraft/world/item/ItemStack;"),
            require = 2, allow = 2)
    private ItemStack sona$creativeInsert(Slot slot, ItemStack source, int limit, Operation<ItemStack> original) {
        if (!CreativeRotTransfers.isActive((AbstractContainerMenu) (Object) this)) {
            return original.call(slot, source, limit);
        }
        ItemStack target = slot.getItem();
        int oldTarget = target.getCount();
        int oldSource = source.getCount();
        ItemStack remainder = original.call(slot, source, limit);
        CreativeRotTransfers.settleInsert(slot, target, oldTarget, source, oldSource, remainder);
        return remainder;
    }

    @WrapOperation(method = "doClick", slice = @Slice(from = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;getQuickCraftPlaceCount(Ljava/util/Set;ILnet/minecraft/world/item/ItemStack;)I"),
            to = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/ClickType;QUICK_MOVE:Lnet/minecraft/world/inventory/ClickType;")),
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/Slot;setByPlayer(Lnet/minecraft/world/item/ItemStack;)V"),
            require = 1, allow = 1)
    private void sona$creativeDrag(Slot slot, ItemStack proposed, Operation<Void> original) {
        original.call(slot, CreativeRotTransfers.settleDrag((AbstractContainerMenu) (Object) this,
                quickcraftType, slot, proposed));
    }

    @WrapOperation(method = "moveItemStackTo", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;setCount(I)V"), require = 3, allow = 3)
    private void sona$creativeShiftCount(ItemStack target, int count, Operation<Void> original, ItemStack source) {
        boolean settle = target != source && CreativeRotTransfers.isActive((AbstractContainerMenu) (Object) this);
        int oldCount = settle ? target.getCount() : 0;
        original.call(target, count);
        if (settle) CreativeRotTransfers.settleShift(target, oldCount, source);
    }

    @Inject(method = "doClick", slice = @Slice(from = @At(value = "FIELD",
            target = "Lnet/minecraft/world/inventory/ClickType;PICKUP_ALL:Lnet/minecraft/world/inventory/ClickType;")),
            at = @At(value = "INVOKE_ASSIGN", target = "Lnet/minecraft/world/inventory/Slot;safeTake(IILnet/minecraft/world/entity/player/Player;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1, allow = 1)
    private void sona$creativeCollect(int slot, int button, ClickType type, Player player, CallbackInfo ci,
                                     @Local(index = 7) ItemStack cursor, @Local(index = 14) ItemStack taken) {
        CreativeRotTransfers.collect((AbstractContainerMenu) (Object) this, cursor, taken);
    }

    @Inject(method = "lambda$doClick$4(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/inventory/Slot;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"))
    private static void sona$creativeCollectOutput(ItemStack cursor, Slot slot, Player player, ItemStack taken, CallbackInfo ci) {
        CreativeRotTransfers.collectFromOutput(cursor, taken);
    }

    @Inject(method = "setCarried", at = @At("RETURN"))
    private void sona$recordCarried(ItemStack itemStack, CallbackInfo ci) {
        RotTransactions.recordCarriedChange((AbstractContainerMenu) (Object) this);
    }

    @WrapOperation(method = {"triggerSlotListeners", "synchronizeSlotToRemote", "synchronizeCarriedToRemote"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;matches(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean sona$fullState(ItemStack first, ItemStack second, Operation<Boolean> original) {
        return original.call(first, second) && RotManager.sameFullStack(first, second);
    }

    @WrapOperation(method = "synchronizeSlotToRemote", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;equals(Lnet/minecraft/world/item/ItemStack;Z)Z", remap = false))
    private boolean sona$sharedState(ItemStack first, ItemStack second, boolean shareTags, Operation<Boolean> original) {
        return original.call(first, second, shareTags) && RotManager.sameSharedStack(first, second);
    }
}
