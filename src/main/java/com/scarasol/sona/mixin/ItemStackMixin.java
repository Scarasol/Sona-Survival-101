package com.scarasol.sona.mixin;

import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.manager.ChatManager;
import com.scarasol.sona.manager.RotItemHandlerWrapper;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import com.scarasol.sona.manager.RustManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class ItemStackMixin extends net.minecraftforge.common.capabilities.CapabilityProvider<ItemStack> implements net.minecraftforge.common.extensions.IForgeItemStack {

    @Shadow public abstract boolean isEdible();

    @Shadow public abstract Item getItem();

    @Shadow(remap = false) @Final private Holder.Reference<Item> delegate;

    protected ItemStackMixin(Class<ItemStack> baseClass) {
        super(baseClass);
    }

    protected ItemStackMixin(Class<ItemStack> baseClass, boolean isLazy) {
        super(baseClass, isLazy);
    }

    @Unique
    private boolean init;

    @Unique
    private RotItemHandlerWrapper.Cache sona$rotCapabilities;

    @Override
    public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
        LazyOptional<T> original = super.getCapability(capability, side);
        if (capability != ForgeCapabilities.ITEM_HANDLER || !original.isPresent()) return original;
        if (sona$rotCapabilities == null) sona$rotCapabilities = RotItemHandlerWrapper.Cache.forItemCapabilities();
        return sona$rotCapabilities.wrap(capability, original);
    }

    @Inject(method = "setCount", at = @At("HEAD"))
    private void sona$beforeCount(int count, CallbackInfo ci) {
        RotTransactions.beforeStackCount((ItemStack) (Object) this,
                delegate == null ? null : delegate.get(), count);
    }

    @Inject(method = "<init>(Lnet/minecraft/world/level/ItemLike;ILnet/minecraft/nbt/CompoundTag;)V", at = @At("RETURN"))
    private void sona$observeBirth(CallbackInfo ci) {
        RotTransactions.recordStackBirth((ItemStack) (Object) this, true);
    }

    @Inject(method = "<init>(Lnet/minecraft/nbt/CompoundTag;)V", at = @At("RETURN"))
    private void sona$observeLoad(CallbackInfo ci) {
        RotTransactions.recordStackBirth((ItemStack) (Object) this, false);
    }

    @Inject(method = "setCount", at = @At("RETURN"))
    private void sona$observeCount(int count, CallbackInfo ci) {
        RotTransactions.recordStackCount((ItemStack) (Object) this);
    }

    @Inject(method = "copy", at = @At("RETURN"))
    private void sona$observeCopy(CallbackInfoReturnable<ItemStack> cir) {
        RotTransactions.recordStackCopy((ItemStack) (Object) this, cir.getReturnValue());
    }

    @Inject(method = "isSameItemSameTags", cancellable = true, at = @At("RETURN"))
    private static void OnIsSameItemSameTags(ItemStack itemStack1, ItemStack itemStack2, CallbackInfoReturnable<Boolean> cir){
        if (cir.getReturnValue() || !itemStack1.isEdible() || !itemStack2.isEdible())
            return;
        if (!itemStack1.is(itemStack2.getItem()) || !RotManager.isRotStackable())
            return;
        if (RotManager.sameGroup(itemStack1, itemStack2))
            cir.setReturnValue(true);
    }

    @Inject(method = "inventoryTick", at = @At("HEAD"))
    private void onInventoryTick(Level level, Entity entity, int slot, boolean selected, CallbackInfo ci){
        if (!init && ChatManager.isChatLimit()){
            ChatManager.setItemRange(this);
            init = true;
        }
        if (level.isClientSide())
            return;
        if (CommonConfig.ROT_OPEN.get())
            RotManager.rotTick((ItemStack) (Object) this, entity, slot);
        if (CommonConfig.RUST_OPEN.get())
            RustManager.changeRustModel(this);
    }

    @Inject(method = "useOn", at = @At("RETURN"))
    private void useOn(UseOnContext useOnContext, CallbackInfoReturnable<InteractionResult> cir){
        Player player = useOnContext.getPlayer();
        if (player == null || player.isSpectator() || player.isCreative())
            return;
        if (CommonConfig.RUST_OPEN.get() && (cir.getReturnValue() == InteractionResult.CONSUME || cir.getReturnValue() == InteractionResult.SUCCESS))
            RustManager.rustItem(this, player, useOnContext.getHand() == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
    }

    @Inject(method = "use", at = @At("RETURN"))
    private void use(Level level, Player player, InteractionHand interactionHand, CallbackInfoReturnable<InteractionResultHolder<ItemStack>> cir){
        if (player.isSpectator() || player.isCreative())
            return;
        if (CommonConfig.RUST_OPEN.get() && (cir.getReturnValue().getResult() == InteractionResult.CONSUME || cir.getReturnValue().getResult() == InteractionResult.SUCCESS))
            RustManager.rustItem(this, player, interactionHand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
    }

    @Inject(method = "interactLivingEntity", at = @At("RETURN"))
    private void onInteractLivingEntity(Player player, LivingEntity livingEntity, InteractionHand interactionHand, CallbackInfoReturnable<InteractionResult> cir){
        if (player.isSpectator() || player.isCreative())
            return;
        if (CommonConfig.RUST_OPEN.get() && (cir.getReturnValue() == InteractionResult.CONSUME || cir.getReturnValue() == InteractionResult.SUCCESS))
            RustManager.rustItem(this, player, interactionHand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
    }

    @Inject(method = "mineBlock", at = @At("RETURN"))
    private void onMineBlock(Level level, BlockState blockState, BlockPos blockPos, Player player, CallbackInfo ci){
        if (player.isSpectator() || player.isCreative())
            return;
        if (CommonConfig.RUST_OPEN.get())
            RustManager.rustItem(this, player, EquipmentSlot.MAINHAND);
    }

    @Inject(method = "hurtEnemy", at = @At("RETURN"))
    private void onHurtEnemy(LivingEntity livingEntity, Player player, CallbackInfo ci){
        if (player.isSpectator() || player.isCreative())
            return;
        if (CommonConfig.RUST_OPEN.get())
            RustManager.rustItem(this, player, player.getMainHandItem().equals(this) ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
    }

    @Inject(method = "getDestroySpeed", cancellable = true, at = @At("RETURN"))
    private void onGetDestroySpeed(BlockState blockState, CallbackInfoReturnable<Float> cir){
        float speed = cir.getReturnValue();
        if (!CommonConfig.RUST_OPEN.get() || !RustManager.canBeRust(this))
            return;
        if (RustManager.getRust(this) >= 75) {
            cir.setReturnValue(Math.max(1, speed * 0.85f));
        }else if (RustManager.getRust(this) >= 50) {
            cir.setReturnValue(Math.max(1, speed * 0.95f));
        }
    }
}
