package com.scarasol.sona.rot;

import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.blay09.mods.balm.api.container.DefaultContainer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotObservationTests {
    @GameTest(template = "rot_empty")
    public static void finalSnapshotOrderDoesNotInventTransfers(GameTestHelper helper) {
        Random random = new Random(0xF1A15CAAL);
        var player = RotGameTests.player(helper);
        for (int iteration = 0; iteration < 120; iteration++) {
            ArrayInventory storage = new ArrayInventory();
            storage.values[0] = food(helper, 10, 0);
            storage.values[2] = food(helper, 10, 100);
            List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
            Collections.shuffle(order, random);
            Menu menu = new Menu(storage, order);
            RotTransactions.runMenu(player, menu, () -> {
                // Deliberately bypass count/list/slot hooks: only the final snapshot sees this move.
                storage.values[1] = storage.values[0];
                storage.values[0] = ItemStack.EMPTY;
                storage.values[3] = storage.values[2];
                storage.values[2] = ItemStack.EMPTY;
            });
            check(helper, storage.values[1], 50);
            check(helper, storage.values[3], 50);
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void finalSnapshotPreservesExplicitRotAtEqualAndChangedCounts(GameTestHelper helper) {
        var player = RotGameTests.player(helper);
        for (boolean changeCount : new boolean[]{false, true}) {
            ArrayInventory storage = new ArrayInventory();
            storage.values[0] = food(helper, 10, 20);
            storage.values[1] = food(helper, 10, 80);
            RotTransactions.runMenu(player, new Menu(storage, List.of(0, 1)), () -> {
                if (changeCount) storage.values[0].grow(2);
                RotManager.putRot(storage.values[0], 45);
                RotManager.putRotSaveTime(storage.values[0], 123);
            });
            check(helper, storage.values[0], 45);
            helper.assertTrue(RotManager.getRotSaveTime(storage.values[0]) == 123,
                    "Final explicit time rewrite must survive sampling");
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void aBorrowedRecipeViewCannotAddInventoryMass(GameTestHelper helper) {
        ArrayInventory storage = new ArrayInventory();
        storage.values[0] = food(helper, 10, 0);
        storage.values[1] = food(helper, 10, 100);
        DefaultContainer recipeView = new DefaultContainer(1);
        RotTransactions.runMenu(RotGameTests.player(helper), new Menu(storage, List.of(0, 1, 2)), () -> {
            recipeView.setItem(0, storage.values[0]);
            storage.values[0] = ItemStack.EMPTY;
            storage.values[1] = ItemStack.EMPTY;
            storage.values[2] = food(helper, 20, 0);
        });
        check(helper, storage.values[2], 50);
        helper.assertTrue(recipeView.getItem(0).getCount() == 10,
                "Excluded recipe view must retain its original reference");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void overflowingOneItemJournalKeepsOtherItemsReconciled(GameTestHelper helper) {
        ArrayInventory storage = new ArrayInventory();
        storage.values[0] = food(helper, 1, 10);
        storage.values[1] = new ItemStack(Items.CARROT, 1);
        storage.values[2] = new ItemStack(Items.CARROT, 10);
        RotManager.putRot(storage.values[1], 20);
        RotManager.putRot(storage.values[2], 80);
        RotManager.putRotSaveTime(storage.values[1], helper.getLevel().getGameTime());
        RotManager.putRotSaveTime(storage.values[2], helper.getLevel().getGameTime());
        RotTransactions.runMenu(RotGameTests.player(helper), new Menu(storage, List.of(0, 1, 2)), () -> {
            storage.values[1].setCount(0);
            storage.values[2].grow(1);
            for (int i = 0; i < 9000; i++) storage.values[0].setCount(1 + (i & 1));
        });
        check(helper, storage.values[2], 820.0 / 11);
        check(helper, storage.values[0], 10);
        helper.succeed();
    }

    private static ItemStack food(GameTestHelper helper, int count, double rot) {
        ItemStack stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    private static void check(GameTestHelper helper, ItemStack stack, double rot) {
        helper.assertTrue(Math.abs(RotManager.getRot(stack) - rot) < 1.0E-7,
                "Expected rot " + rot + ", got " + RotManager.getRot(stack));
    }

    private static final class ArrayInventory extends SimpleContainer {
        final ItemStack[] values = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};

        ArrayInventory() { super(4); }
        @Override public ItemStack getItem(int slot) { return values[slot]; }
        @Override public void setItem(int slot, ItemStack stack) { values[slot] = stack; }
    }

    private static final class Menu extends AbstractContainerMenu {
        Menu(ArrayInventory storage, List<Integer> order) {
            super(MenuType.GENERIC_9x1, 2);
            for (int slot : order) addSlot(new Slot(storage, slot, 0, 0));
        }
        @Override public boolean stillValid(Player player) { return true; }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
    }
}
