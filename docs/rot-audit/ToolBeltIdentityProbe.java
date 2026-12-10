package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.manager.RotManager;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class ToolBeltIdentityProbe {
    @GameTest(template = "rot_empty")
    public static void realToolBeltTickMenuCastAndNbtWriteback(GameTestHelper helper) throws Exception {
        var item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("toolbelt", "belt"));
        helper.assertTrue(item != null, "Published ToolBelt mod must be loaded in full");
        ItemStack belt = new ItemStack(item);
        belt.getOrCreateTag().putInt("Size", 5);
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "rot-toolbelt"));
        player.getInventory().setItem(0, belt);
        var capability = belt.getCapability(ForgeCapabilities.ITEM_HANDLER);
        Class<?> concrete = Class.forName("dev.gigaherz.toolbelt.belt.ToolBeltInventory");
        var handler = (IItemHandlerModifiable) concrete.cast(capability.orElseThrow(AssertionError::new));
        helper.assertTrue(belt.getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new) == handler,
                "Actual ToolBelt provider preserves concrete handler identity");
        item.inventoryTick(belt, helper.getLevel(), player, 0, false);
        Class<?> menuType = Class.forName("dev.gigaherz.toolbelt.common.BeltContainer");
        var menu = (AbstractContainerMenu) menuType.getConstructor(int.class, Inventory.class, int.class, ItemStack.class)
                .newInstance(2, player.getInventory(), 0, belt);
        helper.assertTrue(menuType.getField("beltSlots").getInt(menu) == 5,
                "Actual instanceof branch must use the five-slot original, not fallback two-slot storage");

        // Temporarily enable apples via ToolBelt's actual whitelist; its native defaults reject stackable food.
        var whitelist = Class.forName("dev.gigaherz.toolbelt.ConfigData").getDeclaredField("whiteList");
        whitelist.setAccessible(true);
        @SuppressWarnings("unchecked") Set<ItemStack> previous = (Set<ItemStack>) whitelist.get(null);
        var allowed = new HashSet<>(previous);
        allowed.add(new ItemStack(Items.APPLE));
        whitelist.set(null, allowed);
        try {
            handler.setStackInSlot(0, food(helper, 10, 80));
            var before = handler.getStackInSlot(0);
            helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), true).isEmpty(), "Simulated native merge accepts");
            check(helper, handler.extractItem(0, 3, true), 3, 80);
            helper.assertTrue(RotManager.sameFullStack(before, handler.getStackInSlot(0)), "Simulation leaves stored NBT unchanged");
            helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Native merge accepts");
            check(helper, handler.getStackInSlot(0), 12, 70);
            ItemStack serialized = ItemStack.of(belt.save(new net.minecraft.nbt.CompoundTag()));
            check(helper, serialized.getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new)
                    .getStackInSlot(0), 12, 70);
            check(helper, handler.extractItem(0, 4, false), 4, 70);
            check(helper, handler.getStackInSlot(0), 8, 70);
            item.inventoryTick(belt, helper.getLevel(), player, 0, false);
            helper.succeed();
        } finally {
            whitelist.set(null, previous);
        }
    }

    private static ItemStack food(GameTestHelper helper, int count, double rot) {
        var stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    private static void check(GameTestHelper helper, ItemStack stack, int count, double rot) {
        helper.assertTrue(stack.getCount() == count && Math.abs(RotManager.getRot(stack) - rot) < 1e-7,
                "Expected " + count + " @ " + rot + "; found " + stack.getCount() + " @ " + RotManager.getRot(stack));
    }
}
