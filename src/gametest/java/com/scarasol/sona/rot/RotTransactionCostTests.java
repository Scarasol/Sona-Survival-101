package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;

import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotTransactionCostTests {
    @GameTest(template = "rot_empty")
    public static void idleNativeInventoryTicksDoNotScanOrCopyInventory(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        for (int slot = 0; slot < 30; slot++) {
            ItemStack stack = food(helper, 32, 20);
            RotManager.getMultiplier(stack);
            player.inventory.setItem(slot, stack);
        }
        player.inventory.reads = 0;
        for (int tick = 0; tick < 100; tick++) player.inventory.tick();
        helper.assertTrue(player.inventory.reads == 0,
                "100 original inventory ticks with 30 foods must add zero inventory reads, got "
                        + player.inventory.reads);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void idleAndReadOnlyCallbacksLeaveRootDormant(GameTestHelper helper) {
        CountingContainer root = new CountingContainer(54);
        root.setItem(0, food(helper, 10, 80));
        CountingPlayer other = new CountingPlayer(helper);
        other.inventory.setItem(0, food(helper, 10, 20));
        for (int i = 0; i < 1000; i++) {
            RotTransactions.runAutomation(helper.getLevel(), root, () -> { });
        }
        RotTransactions.runAutomation(helper.getLevel(), root, () -> {
            other.inventory.getItem(0);
            other.inventory.getItem(0);
        });
        helper.assertTrue(root.reads == 0, "Idle and unrelated read-only accesses must not scan the root");
        helper.assertTrue(other.inventory.reads == 2,
                "Two read-only accesses must add zero snapshot reads, got " + other.inventory.reads);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void copiesAndTemporaryListsDoNotScanAnIdleInventory(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        player.inventory.setItem(0, food(helper, 10, 80));
        ItemStack template = food(helper, 2, 20);
        player.inventory.reads = 0;
        for (int i = 0; i < 1000; i++) {
            RotTransactions.runAutomation(player, () -> {
                ItemStack copy = template.copy();
                NonNullList<ItemStack> display = NonNullList.withSize(54, ItemStack.EMPTY);
                display.set(0, copy);
                display.set(0, ItemStack.EMPTY);
            });
        }
        helper.assertTrue(player.inventory.reads == 0,
                "Copies and unowned display lists must add zero inventory reads, got " + player.inventory.reads);
        check(helper, player.inventory.getItem(0), 10, 80);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void simulatedTransfersDoNotWakeAnIdleInventory(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        player.inventory.setItem(0, food(helper, 10, 80));
        ItemStackHandler target = new ItemStackHandler(1);
        target.setStackInSlot(0, food(helper, 60, 80));
        ItemStack input = food(helper, 10, 20);
        player.inventory.reads = 0;
        for (int i = 0; i < 1000; i++) {
            RotTransactions.runAutomation(player, () -> {
                ItemStack remainder = target.insertItem(0, input, true);
                helper.assertTrue(remainder.getCount() == 6, "Actual simulation returns partial remainder");
                target.extractItem(0, 3, true);
            });
        }
        helper.assertTrue(player.inventory.reads == 0,
                "Simulation and its temporary copy counts must add zero root reads, got " + player.inventory.reads);
        check(helper, target.getStackInSlot(0), 60, 80);
        check(helper, input, 10, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void directListReplacementWakesOnlyOnceAndKeepsOldSource(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        ItemStack source = food(helper, 4, 20);
        player.inventory.setItem(0, food(helper, 60, 80));
        player.inventory.setItem(1, source);
        player.inventory.reads = 0;
        RotTransactions.runAutomation(player, () -> {
            player.inventory.items.set(1, ItemStack.EMPTY);
            player.inventory.items.set(2, source);
            player.inventory.items.get(0).grow(4);
            source.shrink(4);
        });
        helper.assertTrue(player.inventory.reads < 100,
                "Actual list mutation captures the known inventory once, got " + player.inventory.reads);
        check(helper, player.inventory.getItem(0), 64, 76.25);
        helper.assertTrue(player.inventory.getItem(1).isEmpty() && player.inventory.getItem(2).isEmpty(),
                "Staged source is consumed once");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void zeroCountFoodCanWakeBeforeItIsRestored(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        ItemStack target = food(helper, 0, 80);
        ItemStack source = food(helper, 4, 20);
        player.inventory.items.set(0, target);
        player.inventory.items.set(1, source);
        RotTransactions.runAutomation(player, () -> {
            target.setCount(4);
            source.setCount(0);
        });
        check(helper, player.inventory.getItem(0), 4, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void originalPlayerEventKeepsIdleListenerDormant(GameTestHelper helper) throws Exception {
        CountingPlayer player = new CountingPlayer(helper);
        var field = RotTransactions.class.getDeclaredField("CURRENT");
        field.setAccessible(true);
        ThreadLocal<?> current = (ThreadLocal<?>) field.get(null);
        int[] calls = {0};
        Consumer<TickEvent.PlayerTickEvent> listener = event -> {
            if (event.player == player && event.phase == TickEvent.Phase.END) {
                calls[0]++;
                helper.assertTrue(current.get() == null, "Idle listener must not allocate an observation window");
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.PlayerTickEvent.class, listener);
        try {
            ForgeEventFactory.onPlayerPostTick(player);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
        }
        helper.assertTrue(calls[0] == 1, "Original event dispatcher must run the listener once");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void cachedStacksWakeBeforeTheirFirstCountMutation(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        ItemStack target = food(helper, 60, 80);
        ItemStack source = food(helper, 4, 20);
        player.inventory.setItem(0, target);
        player.inventory.setItem(1, source);
        RotTransactions.runAutomation(player, () -> {
            target.grow(4);
            source.setCount(0);
        });
        check(helper, player.inventory.getItem(0), 64, 76.25);
        helper.assertTrue(player.inventory.getItem(1).isEmpty(), "Cached source must be consumed");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void cachedCopyKeepsInternalSourceBeforeReplacement(GameTestHelper helper) {
        CountingPlayer player = new CountingPlayer(helper);
        ItemStack source = food(helper, 4, 20);
        player.inventory.setItem(0, food(helper, 60, 80));
        player.inventory.setItem(1, source);
        RotTransactions.runAutomation(player, () -> {
            ItemStack copy = source.copy();
            player.inventory.items.set(1, ItemStack.EMPTY);
            player.inventory.add(copy);
        });
        check(helper, player.inventory.getItem(0), 64, 76.25);
        helper.assertTrue(player.inventory.getItem(1).isEmpty(), "Copied internal source must not be counted twice");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void nestedDormantRootsWakeTogetherAndFinalizeOnce(GameTestHelper helper) {
        CountingContainer first = new CountingContainer(2);
        CountingContainer second = new CountingContainer(2);
        ItemStack source = food(helper, 4, 20);
        ItemStack target = food(helper, 60, 80);
        first.setItem(0, source);
        second.setItem(0, target);
        RotTransactions.runAutomation(helper.getLevel(), first, () ->
                RotTransactions.runAutomation(helper.getLevel(), second, () -> {
                    target.grow(4);
                    source.shrink(4);
                }));
        check(helper, second.getItem(0), 64, 76.25);
        helper.assertTrue(first.getItem(0).isEmpty(), "Both pending roots participate");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void failedDormantCallbackCannotLeakIntoTheNextOperation(GameTestHelper helper) {
        CountingContainer failed = new CountingContainer(2);
        IllegalStateException expected = new IllegalStateException("dormant fixture");
        try {
            RotTransactions.runAutomation(helper.getLevel(), failed, () -> { throw expected; });
            helper.fail("Original exception must propagate");
        } catch (IllegalStateException actual) {
            helper.assertTrue(actual == expected, "Preserve original callback exception");
        }
        ItemStackHandler later = new ItemStackHandler(1);
        later.setStackInSlot(0, food(helper, 10, 80));
        later.insertItem(0, food(helper, 2, 20), false);
        helper.assertTrue(failed.reads == 0, "Failed dormant root must remain untouched by later operations");
        check(helper, later.getStackInSlot(0), 12, 70);
        helper.succeed();
    }

    private static ItemStack food(GameTestHelper helper, int count, double rot) {
        ItemStack stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    private static void check(GameTestHelper helper, ItemStack stack, int count, double rot) {
        helper.assertTrue(stack.getCount() == count && Math.abs(RotManager.getRot(stack) - rot) < 1.0E-7,
                "Expected " + count + " at " + rot + ", got " + stack.getCount() + " at " + RotManager.getRot(stack));
    }

    private static final class CountingContainer extends SimpleContainer {
        int reads;

        CountingContainer(int size) {
            super(size);
        }

        @Override
        public ItemStack getItem(int slot) {
            reads++;
            return super.getItem(slot);
        }
    }

    private static final class CountingInventory extends Inventory {
        int reads;

        CountingInventory(ServerPlayer owner) {
            super(owner);
        }

        @Override
        public ItemStack getItem(int slot) {
            reads++;
            return super.getItem(slot);
        }
    }

    private static final class CountingPlayer extends ServerPlayer {
        final CountingInventory inventory;

        CountingPlayer(GameTestHelper helper) {
            super(helper.getLevel().getServer(), helper.getLevel(),
                    new GameProfile(UUID.randomUUID(), "rot-cost"));
            inventory = new CountingInventory(this);
        }

        @Override
        public Inventory getInventory() {
            return inventory == null ? super.getInventory() : inventory;
        }
    }
}
