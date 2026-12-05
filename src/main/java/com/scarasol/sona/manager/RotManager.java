package com.scarasol.sona.manager;

import com.scarasol.sona.accessor.mixin.IRotLiveMenu;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.init.SonaSounds;
import com.scarasol.sona.network.NetworkHandler;
import com.scarasol.sona.network.RotPacket;
import com.scarasol.sona.util.SonaBlockUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Random;
import java.util.HashSet;
import java.util.Set;

public class RotManager {
    private static volatile Boolean stackable;
    private static final ThreadLocal<InventoryTick> INVENTORY_TICK = new ThreadLocal<>();

    private record InventoryTick(Inventory inventory, ItemStack stack, int slot) {}

    public static void runInventoryTick(Inventory inventory, ItemStack stack, int slot, Runnable action) {
        InventoryTick previous = INVENTORY_TICK.get();
        INVENTORY_TICK.set(new InventoryTick(inventory, stack, slot));
        try {
            action.run();
        } finally {
            if (previous == null) INVENTORY_TICK.remove();
            else INVENTORY_TICK.set(previous);
        }
    }

    public static boolean isRotStackable() {
        Boolean value = stackable;
        if (value == null) {
            synchronized (RotManager.class) {
                value = stackable;
                if (value == null) {
                    try {
                        value = CommonConfig.ROT_STACKABLE.get();
                    } catch (IllegalStateException unavailable) {
                        value = CommonConfig.ROT_STACKABLE.getDefault();
                    }
                    stackable = value;
                }
            }
        }
        return value;
    }

    public static boolean isRotField(String name) {
        return "RotValue".equals(name) || "RotSaveTime".equals(name) || "RotMultiplier".equals(name);
    }

    public static boolean tagsEqual(Tag first, Tag second, boolean relaxed) {
        if (first == second) return true;
        if (first == null || second == null || first.getId() != second.getId()) return false;
        if (first instanceof CompoundTag a && second instanceof CompoundTag b) {
            int count = 0;
            for (String key : a.getAllKeys()) {
                if (relaxed && isRotField(key) && isRotStackable()) continue;
                if (!b.contains(key) || !tagsEqual(a.get(key), b.get(key), relaxed)) return false;
                count++;
            }
            int otherCount = 0;
            for (String key : b.getAllKeys()) {
                if (!(relaxed && isRotField(key) && isRotStackable())) otherCount++;
            }
            return count == otherCount;
        }
        if (first instanceof ListTag a && second instanceof ListTag b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) {
                if (!tagsEqual(a.get(i), b.get(i), relaxed)) return false;
            }
            return true;
        }
        return first.equals(second);
    }

    public static int tagHash(Tag tag, boolean relaxed) {
        if (tag == null) return 0;
        if (tag instanceof CompoundTag compound) {
            int hash = 0;
            for (String key : compound.getAllKeys()) {
                if (relaxed && isRotField(key) && isRotStackable()) continue;
                hash += key.hashCode() ^ tagHash(compound.get(key), relaxed);
            }
            return hash;
        }
        if (tag instanceof ListTag list) {
            int hash = 1;
            for (Tag child : list) hash = 31 * hash + tagHash(child, relaxed);
            return hash;
        }
        return tag.hashCode();
    }

    public static boolean sameFullStack(ItemStack first, ItemStack second) {
        if (first == second) return true;
        if (first.isEmpty() || second.isEmpty()) return first.isEmpty() && second.isEmpty();
        return first.getItem() == second.getItem() && first.getCount() == second.getCount()
                && tagsEqual(first.getTag(), second.getTag(), false) && first.areCapsCompatible(second);
    }

    public static boolean sameSharedStack(ItemStack first, ItemStack second) {
        if (first.isEmpty() || second.isEmpty()) return first.isEmpty() && second.isEmpty();
        return first.getItem() == second.getItem() && first.getCount() == second.getCount()
                && tagsEqual(first.getShareTag(), second.getShareTag(), false);
    }

    public static boolean sameGroup(ItemStack first, ItemStack second) {
        if (first.isEmpty() || second.isEmpty() || first.getItem() != second.getItem()
                || !first.areCapsCompatible(second)) return false;
        CompoundTag a = first.getTag();
        CompoundTag b = second.getTag();
        boolean relaxed = isRotStackable() && isRotTracked(first) && isRotTracked(second);
        if (a != null && a.getAllKeys().stream().allMatch(key -> relaxed && isRotField(key))) a = null;
        if (b != null && b.getAllKeys().stream().allMatch(key -> relaxed && isRotField(key))) b = null;
        return tagsEqual(a, b, relaxed);
    }

    public static void applyMergedRot(ItemStack targetStack, ItemStack targetBeforeStack, ItemStack sourceStack, int acceptedCount) {
        if (!CommonConfig.ROT_OPEN.get() || acceptedCount <= 0 || !isRotTracked(targetStack) || !isRotTracked(sourceStack)) {
            return;
        }
        applyMergedRot(targetStack, targetBeforeStack, targetBeforeStack.getCount(), sourceStack, acceptedCount);
    }

    // ZombieKit 2.1.8 still links this signature; its packaging transaction accounts for the result.
    public static void rotWhenStack(ItemStack stack, double oldRot, double inputRot, int oldCount, int accepted, long gameTime) {
    }

    static void applyMergedRot(ItemStack target, ItemStack previous, int previousCount, ItemStack source, int accepted) {
        if (previousCount <= 0) {
            putRot(target, getRot(source));
            putRotSaveTime(target, Math.max(getRotSaveTime(source), 0));
            return;
        }
        double rot = (getRot(previous) * previousCount + getRot(source) * accepted) / (previousCount + accepted);
        long time = mergeRotSaveTime(getRotSaveTime(previous), getRotSaveTime(source));
        putRot(target, rot);
        putRotSaveTime(target, time);
    }

    public static long mergeRotSaveTime(long first, long second) {
        if (first <= 0) {
            return Math.max(second, 0);
        }
        if (second <= 0) {
            return first;
        }
        return Math.min(first, second);
    }

    public static boolean isRotTracked(ItemStack itemStack) {
        return !itemStack.isEmpty() && itemStack.isEdible() && canBeRotten(itemStack);
    }

    public static boolean isRotTracked(Item item) {
        return item != null && item.isEdible() && canBeRotten(item);
    }

    public static void putRot(ItemStack itemStack, double rotValue) {
        itemStack.getOrCreateTag().putDouble("RotValue", rotValue);
        RotTransactions.recordExplicitRot(itemStack);
    }

    public static double getRot(ItemStack itemStack) {
        return itemStack.getTag() == null ? 0 : itemStack.getTag().getDouble("RotValue");
    }

    public static void addRot(ItemStack itemStack, double addition) {
        if (addition > 0)
            addition = addition * CommonConfig.ROT_WEIGHT.get().floatValue();
        addActualRot(itemStack, addition);
    }

    public static void addActualRot(ItemStack itemStack, double addition) {
        double rot = addition > 0 ? Math.min(100, addition + getRot(itemStack)) : Math.max(0, addition + getRot(itemStack));
        putRot(itemStack, rot);
    }

    public static void putMultiplier(ItemStack itemStack, double rotMultiplier) {
        itemStack.getOrCreateTag().putDouble("RotMultiplier", rotMultiplier);
    }

    public static double getMultiplier(ItemStack itemStack) {
        double multiplier = itemStack.getOrCreateTag().getDouble("RotMultiplier");
        if (multiplier == 0) {
            multiplier = initMultiplier(itemStack);
            putMultiplier(itemStack, multiplier);
        }
        if (isWarped(itemStack)) {
            multiplier = multiplier * CommonConfig.WARPED_WEIGHT.get();
        }
        return multiplier;
    }

    private static double observedMultiplier(ItemStack stack) {
        double multiplier = stack.getTag() == null ? 0 : stack.getTag().getDouble("RotMultiplier");
        if (multiplier == 0) multiplier = initMultiplier(stack);
        return isWarped(stack) ? multiplier * CommonConfig.WARPED_WEIGHT.get() : multiplier;
    }

    public static double observedRate(ItemStack stack, Object owner, Inventory inventory, Level level) {
        if (inventory != null) {
            double temperature = CommonConfig.ROT_TEMPERATURE.get()
                    ? inventory.player.level().getBiome(inventory.player.getOnPos()).value().getBaseTemperature() / 2 + 0.6
                    : 1;
            return rotRate(stack, temperature, 1);
        }
        if (owner instanceof BlockEntity block && block.getLevel() != null) {
            return rotRate(stack, containerTemperature(block.getLevel(), block.getBlockPos()),
                    getContainerMultiplier(block.getLevel(), block.getBlockPos()));
        }
        if (owner instanceof PlayerEnderChestContainer && level != null) {
            return rotRate(stack, 1, getContainerMultiplier(level, null));
        }
        return Double.NaN;
    }

    private static double rotRate(ItemStack stack, double temperature, double containerMultiplier) {
        if (containerMultiplier <= 0) return 0;
        int cycle = Math.max((int) (1680 / temperature / observedMultiplier(stack) / containerMultiplier), 1);
        return CommonConfig.ROT_WEIGHT.get() / cycle;
    }

    private static double containerTemperature(Level level, BlockPos pos) {
        BlockEntity block = level.getBlockEntity(pos);
        if (block == null || !CommonConfig.ROT_TEMPERATURE.get()
                || CommonConfig.findIndex(ForgeRegistries.BLOCK_ENTITY_TYPES.getKey(block.getType()).toString(),
                CommonConfig.ROT_TEMPERATURE_WHITELIST.get()) != -1) return 1;
        double height = pos.getY() < 0 ? 0.5 : pos.getY() < 30 ? 0.7 : pos.getY() < 60 ? 0.9 : 1;
        return height * (level.getBiome(pos).value().getBaseTemperature() / 2 + 0.6);
    }

    public static void putRotSaveTime(ItemStack itemStack, long gameTime) {
        itemStack.getOrCreateTag().putLong("RotSaveTime", gameTime);
        RotTransactions.recordExplicitRot(itemStack);
    }

    public static long getRotSaveTime(ItemStack itemStack) {
        return itemStack.getTag() == null ? 0 : itemStack.getTag().getLong("RotSaveTime");
    }

    public static void putWarp(ItemStack itemStack, boolean warped) {
        itemStack.getOrCreateTag().putBoolean("Warped", warped);
    }

    public static boolean isWarped(ItemStack itemStack) {
        return itemStack.getTag() != null && itemStack.getTag().getBoolean("Warped");
    }

    public static double initMultiplier(ItemStack itemStack) {
        int index = Math.max(CommonConfig.findIndex(ForgeRegistries.ITEMS.getKey(itemStack.getItem()).toString(), CommonConfig.ROT_DETAIL.get()), CommonConfig.tagSearch(itemStack, CommonConfig.ROT_DETAIL.get()));
        double rate = 1;
        if (index == -1) {
            ResourceLocation resourceLocation = ForgeRegistries.ITEMS.getKey(itemStack.getItem());
            if ("zombiekit".equals(resourceLocation.getNamespace())) {
                if ("chocolate".equals(resourceLocation.getPath())) {
                    rate = 0.02;
                } else if ("compressed_biscuit".equals(resourceLocation.getPath())) {
                    rate = 0.01;
                }
            }
            return rate;
        }
        String[] str = CommonConfig.ROT_DETAIL.get().get(index).split(",");
        if (str.length < 3) {
            return rate;
        }
        if (Double.parseDouble(str[1].trim()) <= 0) {
            return rate;
        }
        rate = Double.parseDouble(str[1].trim());
        return rate;
    }

    public static void eatRotFood(LivingEntity livingEntity, ItemStack itemStack) {
        double rotValue = getRot(itemStack);
        if (rotValue >= 90) {
            livingEntity.addEffect(new MobEffectInstance(MobEffects.POISON, 600, 0, false, false));
            livingEntity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 400, 0, false, false));
        } else if (rotValue >= 70 && livingEntity.level().getRandom().nextDouble() > 0.75) {
            livingEntity.addEffect(new MobEffectInstance(MobEffects.POISON, 600, 0, false, false));
            livingEntity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 400, 0, false, false));
        } else if (rotValue >= 40 && livingEntity.level().getRandom().nextDouble() > 0.9) {
            livingEntity.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 400, 0, false, false));
        }
    }

    public static boolean warpFood(ItemStack food, ItemStack warpItem, LivingEntity livingEntity) {
        if (!canBeRotten(food) || !food.isEdible())
            return false;
        if (!CommonConfig.WARPED_ITEMS.get().contains(ForgeRegistries.ITEMS.getKey(warpItem.getItem()).toString()))
            return false;
        int warpCount = Math.min(warpItem.getCount(), food.getCount());
        ItemStack warpedFood = food.copy();
        putWarp(warpedFood, true);
        warpedFood.setCount(warpCount);
        if (livingEntity instanceof Player player)
            ItemHandlerHelper.giveItemToPlayer(player, warpedFood);
        warpItem.shrink(warpCount);
        food.shrink(warpCount);
        rotParticle(livingEntity.level(), new Random(), livingEntity.getX(), livingEntity.getY(), livingEntity.getZ());
        return true;
    }

    public static void rotParticle(Level level, Random random, double x, double y, double z) {
        SimpleParticleType particleType = ParticleTypes.COMPOSTER;
        SoundEvent soundEvent = SonaSounds.SLIDER_ZIPPER_BAG.get();
        for (int i = 0; i < 10; ++i) {
            double d4 = random.nextGaussian() * 0.02;
            double d5 = random.nextGaussian() * 0.02;
            double d6 = random.nextGaussian() * 0.02;
            double d = 0.95;
            level.addParticle(particleType, x + 0.13124999403953552 + 0.737500011920929 * (double) random.nextFloat(), y + d + (double) random.nextFloat() * (1.0 - d), z + 0.13124999403953552 + 0.737500011920929 * (double) random.nextFloat(), d4, d5, d6);
            level.playSound(null, x, y, z, soundEvent, SoundSource.PLAYERS, 1, 1);
        }
    }

    public static double getContainerMultiplier(Level level, @Nullable BlockPos blockPos) {
        int index = -1;
        if (blockPos == null)
            index = CommonConfig.findIndex("minecraft:ender_chest", CommonConfig.ROT_CONTAINER.get());
        else {
            BlockEntity blockEntity = level.getBlockEntity(blockPos);
            if (blockEntity != null)
                index = CommonConfig.findIndex(ForgeRegistries.BLOCK_ENTITY_TYPES.getKey(blockEntity.getType()).toString(), CommonConfig.ROT_CONTAINER.get());
            if (index == -1)
                index = CommonConfig.findIndex(ForgeRegistries.BLOCKS.getKey(level.getBlockState(blockPos).getBlock()).toString(), CommonConfig.ROT_CONTAINER.get());
        }
        if (index != -1) {
            String[] str = CommonConfig.ROT_CONTAINER.get().get(index).split(",");
            if (str.length >= 2) {
                return Double.parseDouble(str[1].trim());
            }
        }
        return 1;
    }

    public static void syncRotValue(double rotValue, int slot, boolean flag, ServerPlayer player) {
        NetworkHandler.PACKET_HANDLER.send(PacketDistributor.PLAYER.with(() -> player), new RotPacket(rotValue, slot, flag));
    }

    public static void containerOpen(Player player, AbstractContainerMenu menu) {
        if (player instanceof ServerPlayer serverPlayer) {
            boolean metadataWrite = settleMenu(serverPlayer, menu, true);
            if (serverPlayer.containerMenu == menu) {
                // The receiving oven menu applies slot stacks through setters, so restore its data afterward.
                menu.broadcastChanges();
                if (metadataWrite && menu instanceof IRotLiveMenu liveMenu) liveMenu.sona$syncData(serverPlayer);
            }
        }
    }

    public static void containerClose(Player player, AbstractContainerMenu menu) {
        // Forge still exposes the closing menu here, after the client has discarded it.
        if (player instanceof ServerPlayer serverPlayer) settleMenu(serverPlayer, menu, false);
    }

    private static boolean settleMenu(ServerPlayer player, AbstractContainerMenu menu, boolean syncMenu) {
        if (menu.slots.isEmpty()) return false;
        Level level = player.level();
        BlockPos pos = SonaBlockUtil.tryFindContainerBlockPos(menu);
        boolean hasEnvironment = pos != null || menu.slots.get(0).container instanceof PlayerEnderChestContainer;
        double multiplier = hasEnvironment ? getContainerMultiplier(level, pos) : 1;
        double temperature = pos == null ? 1 : containerTemperature(level, pos);
        return rotInContainer(player, menu.slots, multiplier, level.getGameTime(), temperature,
                menu instanceof IRotLiveMenu liveMenu ? liveMenu : null,
                syncMenu && player.containerMenu == menu);
    }

    public static void rotInContainer(ServerPlayer serverPlayer, List<Slot> slots,
                                     double containerMultiplier, long gameTime, double temperature) {
        rotInContainer(serverPlayer, slots, containerMultiplier, gameTime, temperature, null, false);
    }

    private static boolean rotInContainer(ServerPlayer serverPlayer, List<Slot> slots, double containerMultiplier,
                                          long gameTime, double temperature, @Nullable IRotLiveMenu liveMenu,
                                          boolean syncMenu) {
        Set<Object> seen = new HashSet<>();
        boolean metadataWrite = false;
        for (Slot slot : slots) {
            if (slot.container instanceof ResultContainer || RotTransactions.isPlayerSlot(slot, serverPlayer.getInventory())
                    || !seen.add(RotTransactions.physicalSlot(slot))) continue;
            ItemStack stack = slot.getItem();
            if (!isRotTracked(stack)) continue;
            long saved = getRotSaveTime(stack);
            double addition = saved <= 0 ? 0
                    : Math.max(0, gameTime - saved) * rotRate(stack, temperature, containerMultiplier);
            if (getRot(stack) + addition >= 100) {
                slot.set(rottenResult(stack));
            } else {
                // A metadata edit is not an item replacement. Require backing-storage identity, not a repeated getter.
                BlockEntity owner = liveMenu == null ? null : liveMenu.sona$rotLiveOwner(slot, stack);
                ItemStack settled = owner == null ? stack.copy() : stack;
                putRotSaveTime(settled, gameTime);
                addActualRot(settled, addition);
                if (owner != null) {
                    slot.setChanged();
                    owner.setChanged();
                    metadataWrite = true;
                } else slot.set(settled);
                if (syncMenu) syncRotValue(getRot(settled), slot.index, false, serverPlayer);
            }
        }
        return metadataWrite;
    }

    private static ItemStack rottenResult(ItemStack stack) {
        int index = Math.max(CommonConfig.findIndex(ForgeRegistries.ITEMS.getKey(stack.getItem()).toString(),
                CommonConfig.ROT_DETAIL.get()), CommonConfig.tagSearch(stack, CommonConfig.ROT_DETAIL.get()));
        Item item = null;
        if (index != -1) {
            String[] detail = CommonConfig.ROT_DETAIL.get().get(index).split(",");
            if (detail.length >= 3) item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(detail[2].trim()));
        }
        if (item == null)
            item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(CommonConfig.ROT_RESULT.get()));
        return item == null ? ItemStack.EMPTY : new ItemStack(item, stack.getCount());
    }

    public static boolean canBeRotten(ItemStack itemStack) {
        return canBeRotten(itemStack.getItem());
    }

    private static boolean canBeRotten(Item item) {
        ResourceLocation resourceLocation = ForgeRegistries.ITEMS.getKey(item);
        if (resourceLocation == null) return false;
        if ("zombiekit".equals(resourceLocation.getNamespace())) {
            if (resourceLocation.getPath().contains("canned")) {
                return false;
            }
        }
        return !CommonConfig.ROT_WHITELIST.get().contains(resourceLocation.toString());
    }

    public static void rotInventoryTick(Inventory inventory, ItemStack stack, int index) {
        if (!CommonConfig.ROT_OPEN.get() || !isRotTracked(stack)) return;
        boolean changed = advanceTickRot(stack, inventory.player);
        ItemStack current = stack;
        if (getRot(stack) >= 100) {
            current = rottenResult(stack);
            stack.setCount(0);
            inventory.setItem(index, current);
            changed = true;
        }
        if (changed && inventory.player instanceof ServerPlayer player) {
            // -2 addresses Inventory directly, even when the active menu does not expose this slot.
            player.connection.send(new ClientboundContainerSetSlotPacket(-2, 0, index, current));
        }
    }

    public static void rotTick(ItemStack stack, Entity entity, int slot) {
        if (!isRotTracked(stack)) return;
        InventoryTick inventoryTick = INVENTORY_TICK.get();
        if (entity instanceof Player player && inventoryTick != null
                && inventoryTick.stack == stack && inventoryTick.inventory.player == player) {
            rotInventoryTick(inventoryTick.inventory, stack, inventoryTick.slot);
            return;
        }
        advanceTickRot(stack, entity);
        if (getRot(stack) >= 100) {
            if (entity instanceof Player) return;
            ItemStack replacement = rottenResult(stack);
            stack.setCount(0);
            entity.getSlot(slot).set(replacement);
        }
    }

    private static boolean advanceTickRot(ItemStack stack, Entity entity) {
        double temperature = CommonConfig.ROT_TEMPERATURE.get()
                ? entity.level().getBiome(entity.getOnPos()).value().getBaseTemperature() / 2 + 0.6 : 1;
        int cycle = Math.max((int) (1680 / temperature / getMultiplier(stack)), 1);
        long now = entity.level().getGameTime();
        long saved = getRotSaveTime(stack);
        if (saved <= 0) {
            putRotSaveTime(stack, now);
        } else if (now - saved >= cycle) {
            long cycles = (now - saved) / cycle;
            addRot(stack, cycles);
            putRotSaveTime(stack, saved + cycles * cycle);
            return true;
        }
        return false;
    }

    public static void tooltipInsert(List<Component> toolTip, ItemStack itemStack) {
        double rotValue = getRot(itemStack);
        if (rotValue < 40) {
            toolTip.add(Math.min(1, toolTip.size()), Component.translatable("tooltip.sona.rot.fresh").withStyle(ChatFormatting.DARK_GREEN));
        } else if (rotValue < 70) {
            toolTip.add(Math.min(1, toolTip.size()), Component.translatable("tooltip.sona.rot.slightly_spoiled").withStyle(ChatFormatting.DARK_AQUA));
        } else if (rotValue < 90) {
            toolTip.add(Math.min(1, toolTip.size()), Component.translatable("tooltip.sona.rot.spoiled").withStyle(ChatFormatting.YELLOW));
        } else {
            toolTip.add(Math.min(1, toolTip.size()), Component.translatable("tooltip.sona.rot.heavily_spoiled").withStyle(ChatFormatting.RED));
        }
        if (isWarped(itemStack))
            toolTip.add(Math.min(2, toolTip.size()), Component.translatable("tooltip.sona.rot.warped").withStyle(ChatFormatting.ITALIC).withStyle(ChatFormatting.DARK_GREEN));
    }


}
