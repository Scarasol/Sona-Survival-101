package com.scarasol.sona.rot;

import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.ItemStackHandler;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotSourceAccountingTests {
    @GameTest(template = "rot_empty")
    public static void explicitRewriteCannotUndoEarlierSettledMerge(GameTestHelper helper) {
        ItemStackHandler storage = new ItemStackHandler(5);
        storage.setStackInSlot(0, food(helper, 10, 100));
        storage.setStackInSlot(1, food(helper, 10, 0));
        storage.setStackInSlot(2, food(helper, 10, 5));
        storage.setStackInSlot(3, food(helper, 10, 20));
        storage.setStackInSlot(4, food(helper, 10, 80));
        var player = RotGameTests.player(helper);
        RotTransactions.runMenu(player, player.containerMenu, () -> {
            settleFirstMerge(storage);
            storage.getStackInSlot(2).shrink(2);
            RotManager.putRot(storage.getStackInSlot(3), 45);
            RotManager.putRotSaveTime(storage.getStackInSlot(3), 123);
            storage.getStackInSlot(4).grow(2);
        });
        check(helper, storage.getStackInSlot(1), 20, 50);
        check(helper, storage.getStackInSlot(3), 10, 45);
        helper.assertTrue(RotManager.getRotSaveTime(storage.getStackInSlot(3)) == 123,
                "Explicit save time must survive in the degraded segment");
        check(helper, storage.getStackInSlot(4), 12, 80);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void acceptedCopyOfUndiminishedTemplateSuppliesExternalRot(GameTestHelper helper) {
        checkCopyInsert(helper, 4, 0, false, 1);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void acceptedInternalCopyUsesLogicalRotBeforeOrAfterSourceDebit(GameTestHelper helper) {
        checkCopyInsert(helper, 4, 4, true, 1);
        checkCopyInsert(helper, 4, 4, false, 1);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void acceptedCopyOnlyDeductsObservedSourceQuantity(GameTestHelper helper) {
        checkCopyInsert(helper, 4, 2, true, 1);
        checkCopyInsert(helper, 4, 2, false, 1);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void repeatedAcceptedCopiesCannotReuseOneSourceDebit(GameTestHelper helper) {
        checkCopyInsert(helper, 2, 2, true, 2);
        checkCopyInsert(helper, 2, 2, false, 2);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void emptySlotInsertEvidenceStaysInItsObservedBatch(GameTestHelper helper) {
        ItemStackHandler storage = new ItemStackHandler(1);
        var player = RotGameTests.player(helper);
        RotTransactions.runMenu(player, player.containerMenu, () -> {
            helper.assertTrue(storage.insertItem(0, food(helper, 2, 20), false).isEmpty(),
                    "First real insertion must be accepted");
            helper.assertTrue(storage.insertItem(0, food(helper, 2, 80), false).isEmpty(),
                    "Second real insertion must be accepted");
        });
        check(helper, storage.getStackInSlot(0), 4, 50);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void directTransferDebitCannotBeBorrowedByAnIndependentTemplateCopy(GameTestHelper helper) {
        for (boolean directFirst : new boolean[]{true, false}) {
            ItemStackHandler storage = new ItemStackHandler(3);
            storage.setStackInSlot(0, food(helper, 10, 100));
            storage.setStackInSlot(1, food(helper, 10, 0));
            storage.setStackInSlot(2, food(helper, 10, 20));
            var player = RotGameTests.player(helper);
            RotTransactions.runMenu(player, player.containerMenu, () -> {
                ItemStack source = storage.getStackInSlot(0);
                ItemStack templateCopy = source.copyWithCount(2);
                Runnable directMove = () -> {
                    source.shrink(2);
                    storage.getStackInSlot(1).grow(2);
                };
                if (directFirst) directMove.run();
                helper.assertTrue(storage.insertItem(2, templateCopy, false).isEmpty(),
                        "Forge insertion must actually accept the copied template");
                if (!directFirst) directMove.run();
            });
            check(helper, storage.getStackInSlot(0), 8, 100);
            check(helper, storage.getStackInSlot(1), 12, 200.0 / 12);
            check(helper, storage.getStackInSlot(2), 12, 400.0 / 12);
        }
        helper.succeed();
    }

    private static void checkCopyInsert(GameTestHelper helper, int amount, int debit,
                                        boolean debitFirst, int insertions) {
        ItemStackHandler storage = new ItemStackHandler(3);
        storage.setStackInSlot(0, food(helper, 10, 100));
        storage.setStackInSlot(1, food(helper, 10, 0));
        storage.setStackInSlot(2, food(helper, 10, 80));
        var player = RotGameTests.player(helper);
        RotTransactions.runMenu(player, player.containerMenu, () -> {
            settleFirstMerge(storage);
            ItemStack source = storage.getStackInSlot(1);
            if (debitFirst) source.shrink(debit);
            for (int i = 0; i < insertions; i++) {
                ItemStack input = source.copyWithCount(amount);
                helper.assertTrue(storage.insertItem(2, input, false).isEmpty(),
                        "Forge insertion must actually accept the copied input");
            }
            if (!debitFirst) source.shrink(debit);
        });
        int targetCount = 10 + amount * insertions;
        check(helper, storage.getStackInSlot(1), 20 - debit, 50);
        check(helper, storage.getStackInSlot(2), targetCount, (800.0 + 50 * debit) / targetCount);
    }

    private static void settleFirstMerge(ItemStackHandler storage) {
        storage.getStackInSlot(0).shrink(10);
        storage.getStackInSlot(1).grow(10);
    }

    private static ItemStack food(GameTestHelper helper, int count, double rot) {
        ItemStack stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    private static void check(GameTestHelper helper, ItemStack stack, int count, double rot) {
        helper.assertTrue(stack.getCount() == count, "Expected count " + count + ", got " + stack.getCount());
        helper.assertTrue(Math.abs(RotManager.getRot(stack) - rot) < 1.0E-7,
                "Expected rot " + rot + ", got " + RotManager.getRot(stack));
    }
}
