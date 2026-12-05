package com.scarasol.sona.rot;

import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.blay09.mods.balm.api.container.BalmContainerProvider;
import net.blay09.mods.balm.api.container.ContainerUtils;
import net.blay09.mods.balm.api.container.DefaultContainer;
import net.blay09.mods.balm.api.container.SubContainer;
import net.blay09.mods.cookingforblockheads.menu.CounterMenu;
import net.blay09.mods.cookingforblockheads.menu.FridgeMenu;
import net.blay09.mods.cookingforblockheads.menu.FruitBasketMenu;
import net.blay09.mods.cookingforblockheads.menu.RecipeBookMenu;
import net.blay09.mods.cookingforblockheads.menu.SpiceRackMenu;
import net.blay09.mods.cookingforblockheads.network.message.CraftRecipeMessage;
import net.blay09.mods.cookingforblockheads.registry.FoodRecipeType;
import net.blay09.mods.cookingforblockheads.api.event.OvenCookedEvent;
import net.blay09.mods.cookingforblockheads.tile.CookingTableBlockEntity;
import net.blay09.mods.cookingforblockheads.tile.CounterBlockEntity;
import net.blay09.mods.cookingforblockheads.tile.FridgeBlockEntity;
import net.blay09.mods.cookingforblockheads.tile.FruitBasketBlockEntity;
import net.blay09.mods.cookingforblockheads.tile.OvenBlockEntity;
import net.blay09.mods.cookingforblockheads.tile.SpiceRackBlockEntity;
import net.blay09.mods.cookingforblockheads.tile.ToasterBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.resources.ResourceLocation;
import java.util.function.Consumer;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotKitchenTests {
    @GameTest(template = "rot_empty")
    public static void fridgeQuickMove(GameTestHelper helper) {
        RotGameTests.quickMoveCases(helper, player -> {
            FridgeBlockEntity fridge = place(helper, "fridge", new BlockPos(1, 1, 1), FridgeBlockEntity.class);
            position(player, fridge);
            return new RotGameTests.TransferMenu(new FridgeMenu(2, player.getInventory(), fridge),
                    new InvWrapper(fridge.getContainer()));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void doubleFridgeQuickMove(GameTestHelper helper) {
        RotGameTests.quickMoveCases(helper, player -> {
            FridgeBlockEntity lower = place(helper, "fridge", new BlockPos(1, 1, 1), FridgeBlockEntity.class);
            FridgeBlockEntity upper = place(helper, "fridge", new BlockPos(1, 2, 1), FridgeBlockEntity.class);
            position(player, lower);
            FridgeMenu menu = new FridgeMenu(2, player.getInventory(), upper);
            helper.assertTrue(menu.getNumRows() == 6, "Actual double fridge exposes both inventories");
            return new RotGameTests.TransferMenu(menu, new InvWrapper(upper.getCombinedContainer()));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void counterQuickMove(GameTestHelper helper) {
        RotGameTests.quickMoveCases(helper, player -> {
            CounterBlockEntity counter = place(helper, "counter", new BlockPos(1, 1, 1), CounterBlockEntity.class);
            position(player, counter);
            return new RotGameTests.TransferMenu(new CounterMenu(2, player.getInventory(), counter),
                    new InvWrapper(counter.getContainer()));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void cabinetQuickMove(GameTestHelper helper) {
        RotGameTests.quickMoveCases(helper, player -> {
            CounterBlockEntity cabinet = place(helper, "cabinet", new BlockPos(1, 1, 1), CounterBlockEntity.class);
            position(player, cabinet);
            return new RotGameTests.TransferMenu(new CounterMenu(2, player.getInventory(), cabinet),
                    new InvWrapper(cabinet.getContainer()));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void fruitBasketQuickMove(GameTestHelper helper) {
        RotGameTests.quickMoveCases(helper, player -> {
            FruitBasketBlockEntity basket = place(helper, "fruit_basket", new BlockPos(1, 1, 1),
                    FruitBasketBlockEntity.class);
            position(player, basket);
            return new RotGameTests.TransferMenu(new FruitBasketMenu(2, player.getInventory(), basket),
                    new InvWrapper(basket.getContainer()));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void spiceRackQuickMove(GameTestHelper helper) {
        RotGameTests.quickMoveCases(helper, player -> {
            SpiceRackBlockEntity rack = place(helper, "spice_rack", new BlockPos(1, 1, 1), SpiceRackBlockEntity.class);
            position(player, rack);
            return new RotGameTests.TransferMenu(new SpiceRackMenu(2, player.getInventory(), rack),
                    new InvWrapper(rack.getContainer()));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void allContainerCapabilitiesAndPersistence(GameTestHelper helper) {
        for (String name : new String[]{"fridge", "counter", "cabinet", "fruit_basket", "spice_rack"}) {
            BlockEntity block = place(helper, name, new BlockPos(1, 1, 1), BlockEntity.class);
            Container storage = ((BalmContainerProvider) block).getContainer();
            for (Direction side : Direction.values()) {
                storage.clearContent();
                storage.setItem(0, food(helper, Items.APPLE, 10, 80));
                IItemHandler handler = block.getCapability(ForgeCapabilities.ITEM_HANDLER, side)
                        .orElseThrow(() -> new AssertionError("Actual sided capability: " + name + " / " + side));
                CompoundTag before = block.saveWithoutMetadata();
                ItemStack simulated = ItemHandlerHelper.insertItemStacked(handler,
                        food(helper, Items.APPLE, 2, 20), true);
                helper.assertTrue(simulated.isEmpty(), "Original simulation accepts input");
                helper.assertTrue(RotManager.tagsEqual(before, block.saveWithoutMetadata(), false),
                        "Simulation cannot modify contents or rot: " + name + " / " + side);
                helper.assertTrue(ItemHandlerHelper.insertItemStacked(handler,
                        food(helper, Items.APPLE, 2, 20), false).isEmpty(), "Original insertion accepts input");
                check(helper, storage.getItem(0), 12, 70);
                CompoundTag saved = block.saveWithoutMetadata();
                storage.clearContent();
                block.load(saved);
                check(helper, storage.getItem(0), 12, 70);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void hopperExtractsThroughActualKitchenCapability(GameTestHelper helper) {
        FridgeBlockEntity fridge = place(helper, "fridge", new BlockPos(1, 2, 1), FridgeBlockEntity.class);
        helper.setBlock(new BlockPos(1, 1, 1), net.minecraft.world.level.block.Blocks.HOPPER);
        HopperBlockEntity hopper = (HopperBlockEntity) helper.getBlockEntity(new BlockPos(1, 1, 1));
        fridge.getContainer().setItem(0, food(helper, Items.APPLE, 2, 20));
        hopper.setItem(0, food(helper, Items.APPLE, 10, 80));
        helper.assertTrue(Boolean.TRUE.equals(VanillaInventoryCodeHooks.extractHook(helper.getLevel(), hopper)),
                "Actual Forge hopper hook extracts from fridge");
        check(helper, hopper.getItem(0), 11, 820.0 / 11);
        check(helper, fridge.getContainer().getItem(0), 1, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void forcedOpenFridgeAcceptsFoodThroughBlockInteraction(GameTestHelper helper) {
        FridgeBlockEntity fridge = place(helper, "fridge", new BlockPos(1, 1, 1), FridgeBlockEntity.class);
        ServerPlayer player = RotGameTests.player(helper);
        position(player, fridge);
        player.getInventory().selected = 0;
        player.setItemInHand(InteractionHand.MAIN_HAND, food(helper, Items.APPLE, 2, 20));
        fridge.getContainer().setItem(0, food(helper, Items.APPLE, 10, 80));
        fridge.getDoorAnimator().toggleForcedOpen();
        var state = fridge.getBlockState();
        Direction face = state.getValue(net.blay09.mods.cookingforblockheads.block.FridgeBlock.FACING);
        var hit = new BlockHitResult(Vec3.atCenterOf(fridge.getBlockPos()), face, fridge.getBlockPos(), false);
        state.use(helper.getLevel(), player, InteractionHand.MAIN_HAND, hit);
        helper.assertTrue(player.getMainHandItem().isEmpty(), "Actual open-fridge interaction accepts held input");
        check(helper, fridge.getContainer().getItem(0), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void normalPlayerInteractionSharesHeldRemainderWithTheOven(GameTestHelper helper) {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        ServerPlayer player = RotGameTests.player(helper);
        position(player, oven);
        player.setItemInHand(InteractionHand.MAIN_HAND, food(helper, Items.BEEF, 10, 20));
        oven.getInputContainer().setItem(0, food(helper, Items.BEEF, 60, 80));
        oven.getInputContainer().setItem(1, new ItemStack(Items.STONE, 64));
        oven.getInputContainer().setItem(2, new ItemStack(Items.STONE, 64));
        oven.getFuelContainer().setItem(0, new ItemStack(Items.STONE, 64));
        oven.getDoorAnimator().toggleForcedOpen();
        Direction facing = oven.getBlockState().getValue(net.blay09.mods.cookingforblockheads.block.OvenBlock.FACING);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(oven.getBlockPos()), facing,
                oven.getBlockPos(), false);
        player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(),
                InteractionHand.MAIN_HAND, hit);
        check(helper, oven.getInputContainer().getItem(0), 64, 76.25);
        check(helper, player.getMainHandItem(), 6, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void cookingTableSmeltingMovesAndReturnsPartialInput(GameTestHelper helper) throws Exception {
        CookingTableBlockEntity table = place(helper, "cooking_table", new BlockPos(1, 1, 1),
                CookingTableBlockEntity.class);
        FridgeBlockEntity fridge = place(helper, "fridge", new BlockPos(2, 1, 1), FridgeBlockEntity.class);
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 2), OvenBlockEntity.class);
        ServerPlayer player = RotGameTests.player(helper);
        position(player, table);
        fridge.getContainer().setItem(0, food(helper, Items.BEEF, 10, 20));
        oven.getInputContainer().setItem(0, food(helper, Items.BEEF, 60, 80));
        oven.getInputContainer().setItem(1, new ItemStack(Items.STONE, 64));
        oven.getInputContainer().setItem(2, new ItemStack(Items.STONE, 64));
        RecipeBookMenu menu = (RecipeBookMenu) table.createMenu(2, player.getInventory(), player);
        player.containerMenu = menu;
        CraftRecipeMessage message = new CraftRecipeMessage(new ItemStack(Items.COOKED_BEEF), FoodRecipeType.SMELTING,
                NonNullList.of(ItemStack.EMPTY, new ItemStack(Items.BEEF)), true);
        RotGameTests.forgeWork(player, () -> CraftRecipeMessage.handle(player, message));
        check(helper, oven.getInputContainer().getItem(0), 64, 76.25);
        check(helper, fridge.getContainer().getItem(0), 6, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void ovenTickerMergesItsInternalOutput(GameTestHelper helper) throws Exception {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        Container storage = oven.getInternalContainer();
        storage.setItem(4, food(helper, Items.COOKED_BEEF, 10, 80));
        storage.setItem(7, food(helper, Items.COOKED_BEEF, 2, 20));
        oven.slotCookTime[0] = -1;
        tick(helper, oven);
        check(helper, storage.getItem(4), 12, 70);
        helper.assertTrue(storage.getItem(7).isEmpty(), "Actual oven ticker consumed completed processing stack");
        CompoundTag saved = oven.saveWithoutMetadata();
        oven.load(saved);
        check(helper, storage.getItem(4), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void doubleFridgeMenuAndCapabilityShareOneLocation(GameTestHelper helper) throws Exception {
        FridgeBlockEntity lower = place(helper, "fridge", new BlockPos(1, 1, 1), FridgeBlockEntity.class);
        FridgeBlockEntity upper = place(helper, "fridge", new BlockPos(1, 2, 1), FridgeBlockEntity.class);
        for (boolean empty : new boolean[]{false, true}) {
            ServerPlayer player = RotGameTests.player(helper);
            position(player, lower);
            lower.getContainer().clearContent();
            upper.getContainer().clearContent();
            if (!empty) upper.getContainer().setItem(0, food(helper, Items.APPLE, 10, 80));
            FridgeMenu menu = new FridgeMenu(2, player.getInventory(), lower);
            menu.setCarried(food(helper, Items.APPLE, 2, 20));
            player.containerMenu = menu;
            IItemHandler capability = upper.getCapability(ForgeCapabilities.ITEM_HANDLER)
                    .orElseThrow(AssertionError::new);
            RotGameTests.forgeWork(player, () -> {
                helper.assertTrue(ItemHandlerHelper.insertItemStacked(capability,
                        food(helper, Items.APPLE, 2, 80), false).isEmpty(), "Sided provider inserts real input");
                menu.clicked(0, 0, ClickType.PICKUP, player);
            });
            check(helper, upper.getContainer().getItem(0), empty ? 4 : 14, empty ? 50 : 1000.0 / 14);
            helper.assertTrue(menu.getCarried().isEmpty(), "Original menu consumed carried input");
            helper.assertTrue(lower.getContainer().isEmpty(), "Other fridge partition remains empty");
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void fullOvenReturnsUnchangedSource(GameTestHelper helper) throws Exception {
        CookingTableBlockEntity table = place(helper, "cooking_table", new BlockPos(1, 1, 1),
                CookingTableBlockEntity.class);
        FridgeBlockEntity fridge = place(helper, "fridge", new BlockPos(2, 1, 1), FridgeBlockEntity.class);
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 2), OvenBlockEntity.class);
        ServerPlayer player = RotGameTests.player(helper);
        fridge.getContainer().setItem(0, food(helper, Items.BEEF, 10, 20));
        for (int slot = 0; slot < 3; slot++) oven.getInputContainer().setItem(slot,
                food(helper, Items.BEEF, 64, 80));
        player.containerMenu = table.createMenu(2, player.getInventory(), player);
        ItemStack before = fridge.getContainer().getItem(0).copy();
        CraftRecipeMessage message = new CraftRecipeMessage(new ItemStack(Items.COOKED_BEEF), FoodRecipeType.SMELTING,
                NonNullList.of(ItemStack.EMPTY, new ItemStack(Items.BEEF)), true);
        RotGameTests.forgeWork(player, () -> CraftRecipeMessage.handle(player, message));
        helper.assertTrue(RotManager.sameFullStack(before, fridge.getContainer().getItem(0)),
                "Rejected smelting transfer returns the exact source and time");
        for (int slot = 0; slot < 3; slot++) check(helper, oven.getInputContainer().getItem(slot), 64, 80);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void cookingTableCraftingMergesFreshOutput(GameTestHelper helper) throws Exception {
        CookingTableBlockEntity table = place(helper, "cooking_table", new BlockPos(1, 1, 1),
                CookingTableBlockEntity.class);
        FridgeBlockEntity fridge = place(helper, "fridge", new BlockPos(2, 1, 1), FridgeBlockEntity.class);
        ServerPlayer player = RotGameTests.player(helper);
        fridge.getContainer().setItem(0, new ItemStack(Items.WHEAT, 6));
        player.getInventory().setItem(0, food(helper, Items.BREAD, 10, 80));
        player.containerMenu = table.createMenu(2, player.getInventory(), player);
        NonNullList<ItemStack> matrix = NonNullList.withSize(9, ItemStack.EMPTY);
        for (int slot = 0; slot < 3; slot++) matrix.set(slot, new ItemStack(Items.WHEAT));
        CraftRecipeMessage message = new CraftRecipeMessage(new ItemStack(Items.BREAD), FoodRecipeType.CRAFTING,
                matrix, false);
        RotGameTests.forgeWork(player, () -> CraftRecipeMessage.handle(player, message));
        check(helper, player.getInventory().getItem(0), 11, 800.0 / 11);
        helper.assertTrue(fridge.getContainer().getItem(0).getCount() == 3, "Actual remote ingredients consumed");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void ovenSplitsInputWithoutAveragingUnrelatedOutput(GameTestHelper helper) throws Exception {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        Container storage = oven.getInternalContainer();
        storage.setItem(0, food(helper, Items.BEEF, 4, 20));
        storage.setItem(4, food(helper, Items.COOKED_BEEF, 10, 80));
        tick(helper, oven);
        check(helper, storage.getItem(0), 3, 20);
        check(helper, storage.getItem(7), 1, 20);
        check(helper, storage.getItem(4), 10, 80);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void ovenFinishesRealRecipeBeforeOutputMerge(GameTestHelper helper) throws Exception {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        Container storage = oven.getInternalContainer();
        storage.setItem(4, food(helper, Items.COOKED_BEEF, 10, 80));
        storage.setItem(7, food(helper, Items.BEEF, 1, 20));
        oven.slotCookTime[0] = 199;
        oven.furnaceBurnTime = 2;
        tick(helper, oven);
        check(helper, storage.getItem(4), 11, 800.0 / 11);
        helper.assertTrue(storage.getItem(7).isEmpty(), "Original recipe completed and moved to output");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sharedBalmHelpersCorrectOnlyOnceAndKeepSimulationPure(GameTestHelper helper) {
        class CountingContainer extends DefaultContainer {
            int writes;
            int corrections;
            CountingContainer() { super(2); }
            @Override public void slotChanged(int slot) {
                writes++;
                if (RotManager.getRot(getItem(slot)) == 70) corrections++;
            }
        }
        CountingContainer storage = new CountingContainer();
        storage.setItem(0, food(helper, Items.APPLE, 10, 80));
        storage.writes = 0;
        RotTransactions.runAutomation(RotGameTests.player(helper), () -> {
            ItemHandlerHelper.insertItemStacked(new InvWrapper(storage), food(helper, Items.APPLE, 2, 20), false);
        });
        check(helper, storage.getItem(0), 12, 70);
        helper.assertTrue(storage.corrections == 1, "Nested Forge and Balm paths must correct once");
        ItemStack before = storage.getItem(0).copy();
        int writes = storage.writes;
        ContainerUtils.insertItemStacked(storage, food(helper, Items.APPLE, 2, 90), true);
        ContainerUtils.extractItem(storage, 0, 4, true);
        helper.assertTrue(RotManager.sameFullStack(before, storage.getItem(0)) && storage.writes == writes,
                "Balm simulations cannot change count, rot, time or callbacks");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void stagedInternalCopiesAndLiveMovesAreNotNewProduction(GameTestHelper helper) {
        for (boolean copy : new boolean[]{false, true}) {
            DefaultContainer storage = new DefaultContainer(3);
            storage.setItem(0, food(helper, Items.APPLE, 10, 20));
            storage.setItem(1, food(helper, Items.APPLE, 10, 80));
            RotTransactions.runAutomation(RotGameTests.player(helper), () -> {
                ItemStack moved = copy ? storage.getItem(0).copy() : storage.getItem(0);
                storage.setItem(0, ItemStack.EMPTY);
                storage.setItem(2, moved);
                ItemStack rest = ContainerUtils.insertItem(new SubContainer(storage, 1, 2),
                        storage.getItem(2), false);
                storage.setItem(2, rest);
            });
            check(helper, storage.getItem(1), 20, 50);
            helper.assertTrue(storage.getItem(0).isEmpty() && storage.getItem(2).isEmpty(),
                    "Internal staging must conserve the original quantity");
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void stagedProductBirthAndLaterInflowAreCountedSeparately(GameTestHelper helper) {
        DefaultContainer storage = new DefaultContainer(2);
        storage.setItem(0, food(helper, Items.BEEF, 1, 20));
        storage.setItem(1, food(helper, Items.COOKED_BEEF, 10, 80));
        RotTransactions.runAutomation(RotGameTests.player(helper), () -> {
            storage.setItem(0, food(helper, Items.COOKED_BEEF, 1, 0));
            ContainerUtils.insertItem(storage, 0, food(helper, Items.COOKED_BEEF, 1, 40), false);
            ItemStack rest = ContainerUtils.insertItem(storage, 1, storage.getItem(0), false);
            storage.setItem(0, rest);
        });
        check(helper, storage.getItem(1), 12, 70);
        helper.assertTrue(storage.getItem(0).isEmpty(), "Both original and later inputs move to output");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void productBirthWithoutAnInsertHelperIsReconciled(GameTestHelper helper) {
        DefaultContainer storage = new DefaultContainer(2);
        storage.setItem(0, food(helper, Items.BEEF, 1, 20));
        storage.setItem(1, food(helper, Items.COOKED_BEEF, 10, 80));
        RotTransactions.runAutomation(RotGameTests.player(helper), () -> {
            ItemStack product = food(helper, Items.COOKED_BEEF, 1, 35);
            storage.setItem(0, product);
            storage.getItem(1).grow(product.getCount());
            storage.setItem(0, ItemStack.EMPTY);
        });
        check(helper, storage.getItem(1), 11, 835.0 / 11);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void processingTimersSurviveCorrection(GameTestHelper helper) throws Exception {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        Container storage = oven.getInternalContainer();
        storage.setItem(4, food(helper, Items.COOKED_BEEF, 10, 80));
        storage.setItem(7, food(helper, Items.BEEF, 1, 20));
        storage.setItem(8, food(helper, Items.BEEF, 1, 40));
        oven.slotCookTime[0] = 199;
        oven.slotCookTime[1] = 73;
        oven.furnaceBurnTime = 2;
        tick(helper, oven);
        check(helper, storage.getItem(4), 11, 800.0 / 11);
        helper.assertTrue(oven.slotCookTime[1] == 74,
                "Rot correction cannot reset an unrelated processing timer");
        CompoundTag saved = oven.saveWithoutMetadata();
        oven.load(saved);
        check(helper, storage.getItem(4), 11, 800.0 / 11);
        helper.assertTrue(oven.slotCookTime[1] == 74, "Processing timer and corrected rot must persist");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void realRecipeEventCanChangeRotBeforeTheProductIsMerged(GameTestHelper helper) throws Exception {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        Container storage = oven.getInternalContainer();
        storage.setItem(4, food(helper, Items.COOKED_BEEF, 10, 80));
        storage.setItem(7, food(helper, Items.BEEF, 1, 20));
        oven.slotCookTime[0] = 199;
        oven.furnaceBurnTime = 2;
        int[] events = {0};
        Consumer<OvenCookedEvent> handler = event -> {
            if (event.getLevel() == helper.getLevel() && event.getPos().equals(oven.getBlockPos())) {
                events[0]++;
                RotManager.putRot(event.getResultItem(), 35);
                RotManager.putRotSaveTime(event.getResultItem(), helper.getLevel().getGameTime());
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, OvenCookedEvent.class, handler);
        try {
            tick(helper, oven);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(handler);
        }
        helper.assertTrue(events[0] == 1, "Actual recipe event must run once");
        check(helper, storage.getItem(4), 11, 835.0 / 11);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void productWithSeveralCopiesAndLaterInputKeepsOneBirth(GameTestHelper helper) {
        DefaultContainer storage = new DefaultContainer(3);
        storage.setItem(0, food(helper, Items.BEEF, 1, 20));
        storage.setItem(2, food(helper, Items.COOKED_BEEF, 10, 80));
        RotTransactions.runAutomation(RotGameTests.player(helper), () -> {
            ItemStack product = food(helper, Items.COOKED_BEEF, 1, 0);
            storage.setItem(0, product);
            ItemStack copy = product.copy().copy().copy();
            storage.setItem(0, ItemStack.EMPTY);
            storage.setItem(1, copy);
            ContainerUtils.insertItem(storage, 1, food(helper, Items.COOKED_BEEF, 1, 40), false);
            ItemStack remainder = ContainerUtils.insertItem(storage, 2, storage.getItem(1), false);
            storage.setItem(1, remainder);
        });
        check(helper, storage.getItem(2), 12, 70);
        helper.assertTrue(storage.getItem(0).isEmpty() && storage.getItem(1).isEmpty(),
                "Copies and later inflow cannot duplicate the produced quantity");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void cookedProductRemainsFreshWhenOutputRejectsIt(GameTestHelper helper) throws Exception {
        OvenBlockEntity oven = place(helper, "oven", new BlockPos(1, 1, 1), OvenBlockEntity.class);
        Container storage = oven.getInternalContainer();
        for (int slot = 4; slot < 7; slot++) storage.setItem(slot, food(helper, Items.COOKED_BEEF, 64, 80));
        storage.setItem(7, food(helper, Items.BEEF, 1, 20));
        oven.slotCookTime[0] = 199;
        oven.furnaceBurnTime = 2;
        tick(helper, oven);
        check(helper, storage.getItem(7), 1, 0);
        helper.assertTrue(storage.getItem(7).is(Items.COOKED_BEEF), "Recipe still completes while output is full");
        for (int slot = 4; slot < 7; slot++) check(helper, storage.getItem(slot), 64, 80);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void idleBalmReadsDoNotWakeOrScanRoot(GameTestHelper helper) {
        class CountingRoot extends SimpleContainer {
            int reads;
            CountingRoot() { super(54); }
            @Override public ItemStack getItem(int slot) { reads++; return super.getItem(slot); }
        }
        class CountingContainer extends DefaultContainer {
            int reads;
            CountingContainer() { super(54); }
            @Override public NonNullList<ItemStack> getItems() { reads++; return super.getItems(); }
        }
        CountingRoot root = new CountingRoot();
        root.setItem(0, food(helper, Items.APPLE, 10, 80));
        CountingContainer empty = new CountingContainer();
        for (int i = 0; i < 1000; i++) RotTransactions.runAutomation(helper.getLevel(), root, () -> empty.getItem(0));
        helper.assertTrue(root.reads == 0 && empty.reads == 1000,
                "Empty Balm reads must add no root or container reads: " + root.reads + " / " + empty.reads);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void toasterPreservesRotOnItsOriginalItemEntityOutput(GameTestHelper helper) throws Exception {
        ToasterBlockEntity toaster = place(helper, "toaster", new BlockPos(1, 1, 1), ToasterBlockEntity.class);
        toaster.getContainer().setItem(0, food(helper, Items.BREAD, 1, 20));
        CompoundTag state = toaster.saveWithoutMetadata();
        state.putBoolean("Active", true);
        state.putInt("ToastTicks", 1);
        toaster.load(state);
        tick(helper, toaster);
        var outputs = helper.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(toaster.getBlockPos()).inflate(1),
                entity -> entity.getItem().is(Items.BREAD));
        helper.assertTrue(outputs.size() == 1, "Original toaster emits one bread entity");
        check(helper, outputs.get(0).getItem(), 1, 20);
        helper.assertTrue(outputs.get(0).getItem().getOrCreateTag().getBoolean("CookingForBlockheadsToasted"),
                "Original toaster output metadata is preserved");
        helper.assertTrue(toaster.getContainer().isEmpty(), "Original toaster source is consumed");
        helper.succeed();
    }

    private static <T extends BlockEntity> T place(GameTestHelper helper, String name, BlockPos pos, Class<T> type) {
        var block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("cookingforblockheads", name));
        helper.assertTrue(block != null && block != net.minecraft.world.level.block.Blocks.AIR,
                "Actual kitchen block is installed: " + name);
        helper.setBlock(pos, block);
        return type.cast(helper.getBlockEntity(pos));
    }

    private static void position(ServerPlayer player, BlockEntity block) {
        player.setPos(block.getBlockPos().getX() + 0.5, block.getBlockPos().getY() + 0.5,
                block.getBlockPos().getZ() + 0.5);
    }

    private static ItemStack food(GameTestHelper helper, Item item, int count, double rot) {
        ItemStack stack = new ItemStack(item, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    private static void check(GameTestHelper helper, ItemStack stack, int count, double rot) {
        helper.assertTrue(stack.getCount() == count && Math.abs(RotManager.getRot(stack) - rot) < 1.0E-7,
                "Expected " + count + " at " + rot + ", got " + stack.getCount() + " at "
                        + RotManager.getRot(stack));
    }


    @SuppressWarnings("unchecked")
    private static void tick(GameTestHelper helper, BlockEntity block) throws Exception {
        BlockEntityTicker<BlockEntity> callback = (BlockEntityTicker<BlockEntity>) block.getBlockState()
                .getTicker(helper.getLevel(), block.getType());
        helper.assertTrue(callback != null, "Actual kitchen block supplies its ticker");
        Class<?> type = Class.forName("net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity");
        var constructor = type.getDeclaredConstructor(LevelChunk.class, BlockEntity.class, BlockEntityTicker.class);
        constructor.setAccessible(true);
        TickingBlockEntity ticker = (TickingBlockEntity) constructor.newInstance(
                helper.getLevel().getChunkAt(block.getBlockPos()), block, callback);
        ticker.tick();
    }
}
