package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import com.tiviacz.travelersbackpack.inventory.BackpackWrapper;
import com.tiviacz.travelersbackpack.capability.CapabilityUtils;
import com.tiviacz.travelersbackpack.config.TravelersBackpackConfig;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.registries.ForgeRegistries;
import org.violetmoon.quark.addons.oddities.inventory.slot.CachedItemHandlerSlot;
import org.violetmoon.quark.base.handler.ProxiedItemStackHandler;
import org.violetmoon.quark.addons.oddities.inventory.BackpackMenu;
import org.violetmoon.quark.addons.oddities.module.BackpackModule;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotAutomationTests {
    @GameTest(template = "rot_empty")
    public static void dynamicPlayerAndFirstHandlerRead(GameTestHelper helper) {
        ServerPlayer first = player(helper);
        ServerPlayer second = player(helper);
        second.getInventory().setItem(0, food(helper, 60, 80));
        ItemStackHandler hidden = new ItemStackHandler(1);
        hidden.setStackInSlot(0, food(helper, 4, 20));
        RotTransactions.runAutomation(first, () -> {
            ItemStack source = hidden.getStackInSlot(0);
            second.getInventory().getItem(0).grow(4);
            source.shrink(4);
        });
        check(helper, second.getInventory().getItem(0), 64, 76.25);
        helper.assertTrue(hidden.getStackInSlot(0).isEmpty(), "Actual hidden source consumed");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void firstWriteAndUnknownSource(GameTestHelper helper) {
        ServerPlayer root = player(helper);
        ServerPlayer other = player(helper);
        ItemStackHandler hidden = new ItemStackHandler(1);
        hidden.setStackInSlot(0, food(helper, 4, 20));
        RotTransactions.runAutomation(root, () -> {
            ItemStack extracted = hidden.extractItem(0, 4, false);
            other.getInventory().setItem(0, extracted);
        });
        check(helper, other.getInventory().getItem(0), 4, 20);
        RotTransactions.runAutomation(root, () -> other.getInventory().getItem(0).grow(2));
        check(helper, other.getInventory().getItem(0), 6, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void externalInputAndInternalLossHaveZeroNetChange(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler storage = new ItemStackHandler(2);
        storage.setStackInSlot(0, food(helper, 10, 80));
        storage.setStackInSlot(1, food(helper, 2, 100));
        Menu menu = new Menu(storage, false);
        RotTransactions.runMenu(player, menu, () -> {
            ItemHandlerHelper.insertItemStacked(storage, food(helper, 2, 20), false);
            menu.getSlot(1).set(ItemStack.EMPTY);
        });
        check(helper, storage.getStackInSlot(0), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void copiedInternalInputIsNotExternal(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler storage = new ItemStackHandler(2);
        storage.setStackInSlot(0, food(helper, 10, 80));
        storage.setStackInSlot(1, food(helper, 2, 20));
        Menu menu = new Menu(storage, false);
        RotTransactions.runMenu(player, menu, () -> {
            ItemStack input = storage.getStackInSlot(1).copy();
            menu.getSlot(1).set(ItemStack.EMPTY);
            storage.insertItem(0, input, false);
        });
        check(helper, storage.getStackInSlot(0), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void voidInputCannotPolluteAnUnrelatedInternalMove(GameTestHelper helper) {
        ItemStackHandler storage = new ItemStackHandler(2);
        storage.setStackInSlot(0, food(helper, 10, 20));
        storage.setStackInSlot(1, food(helper, 2, 80));
        ItemStackHandler sink = new ItemStackHandler(1) {
            @Override public ItemStack insertItem(int slot, ItemStack input, boolean simulate) {
                return ItemStack.EMPTY;
            }
        };
        RotTransactions.runMenu(player(helper), new Menu(storage, false), () -> {
            ItemHandlerHelper.insertItem(sink, food(helper, 4, 0), false);
            ItemStack input = storage.getStackInSlot(1).copy();
            storage.setStackInSlot(1, ItemStack.EMPTY);
            storage.insertItem(0, input, false);
        });
        check(helper, storage.getStackInSlot(0), 12, 30);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void forgeGiveOverflowIsAnOutputAndKeepsInternalMass(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
        player.setPos(pos.getX(), pos.getY(), pos.getZ());
        for (int slot = 0; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
        ItemStackHandler storage = new ItemStackHandler(2);
        storage.setStackInSlot(0, food(helper, 10, 20));
        storage.setStackInSlot(1, food(helper, 2, 80));
        RotTransactions.runMenu(player, new Menu(storage, false), () -> {
            ItemHandlerHelper.giveItemToPlayer(player, food(helper, 2, 0));
            ItemStack input = storage.getStackInSlot(1).copy();
            storage.setStackInSlot(1, ItemStack.EMPTY);
            storage.insertItem(0, input, false);
        });
        check(helper, storage.getStackInSlot(0), 12, 30);
        helper.assertTrue(player.getInventory().countItem(Items.APPLE) == 0, "Full player inventory forces original overflow");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void changingProxyMappingCannotBeGuessedFromEqualContent(GameTestHelper helper) {
        ItemStackHandler storage = new ItemStackHandler(2);
        storage.setStackInSlot(0, food(helper, 10, 80));
        storage.setStackInSlot(1, food(helper, 10, 80));
        boolean[] reversed = {false};
        IItemHandlerModifiable proxy = new IItemHandlerModifiable() {
            private int mapped(int slot) { return reversed[0] ? 1 - slot : slot; }
            @Override public int getSlots() { return 2; }
            @Override public ItemStack getStackInSlot(int slot) { return storage.getStackInSlot(mapped(slot)); }
            @Override public void setStackInSlot(int slot, ItemStack input) { storage.setStackInSlot(mapped(slot), input); }
            @Override public ItemStack insertItem(int slot, ItemStack input, boolean simulate) {
                return storage.insertItem(mapped(slot), input, simulate);
            }
            @Override public ItemStack extractItem(int slot, int count, boolean simulate) {
                return storage.extractItem(mapped(slot), count, simulate);
            }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack input) { return true; }
        };
        RotTransactions.runMenu(player(helper), new Menu(proxy, false), () -> {
            reversed[0] = true;
            storage.insertItem(0, food(helper, 2, 20), false);
        });
        check(helper, storage.getStackInSlot(0), 12, 80);
        check(helper, storage.getStackInSlot(1), 10, 80);
        storage.insertItem(0, food(helper, 2, 20), false);
        check(helper, storage.getStackInSlot(0), 14, 1000.0 / 14);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void getterFailurePreservesExceptionAndClearsWindow(GameTestHelper helper) {
        IllegalStateException expected = new IllegalStateException("getter fixture");
        boolean[] armed = {false};
        ItemStackHandler broken = new ItemStackHandler(1) {
            @Override public ItemStack getStackInSlot(int slot) {
                if (armed[0]) throw expected;
                return super.getStackInSlot(slot);
            }
        };
        Menu menu = new Menu(broken, false);
        armed[0] = true;
        try {
            RotTransactions.runMenu(player(helper), menu, () -> helper.fail("Action must not run"));
            helper.fail("Getter must fail");
        } catch (IllegalStateException actual) {
            helper.assertTrue(actual == expected, "Preserve the actual getter failure, including self-rethrow");
        }
        ItemStackHandler later = new ItemStackHandler(1);
        later.setStackInSlot(0, food(helper, 10, 80));
        later.insertItem(0, food(helper, 2, 20), false);
        check(helper, later.getStackInSlot(0), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void equalIndependentInventoriesAndReindexedProxy(GameTestHelper helper) {
        ItemStackHandler first = new ItemStackHandler(2);
        ItemStackHandler second = new ItemStackHandler(2);
        first.setStackInSlot(1, food(helper, 10, 80));
        second.setStackInSlot(1, food(helper, 10, 80));
        ServerPlayer player = player(helper);
        Menu menu = new Menu(new Reindexed(first), false);
        RotTransactions.runMenu(player, menu, () -> {
            first.insertItem(1, food(helper, 2, 20), false);
            second.insertItem(1, food(helper, 2, 20), false);
        });
        check(helper, first.getStackInSlot(1), 12, 70);
        check(helper, second.getStackInSlot(1), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void emptyProxyFirstWrite(GameTestHelper helper) {
        ItemStackHandler storage = new ItemStackHandler(2);
        ServerPlayer player = player(helper);
        Menu menu = new Menu(new Reindexed(storage), false);
        RotTransactions.runMenu(player, menu, () -> {
            storage.insertItem(1, food(helper, 2, 20), false);
            storage.insertItem(1, food(helper, 2, 80), false);
        });
        check(helper, storage.getStackInSlot(1), 4, 50);
        helper.assertTrue(storage.getStackInSlot(0).isEmpty(), "EMPTY cannot alias distinct slots");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void travelersMemoryAndAllCapabilitySides(GameTestHelper helper) {
        var blockId = new ResourceLocation("travelersbackpack", "standard");
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, ForgeRegistries.BLOCKS.getValue(blockId));
        var block = (com.tiviacz.travelersbackpack.blockentity.BackpackBlockEntity) helper.getBlockEntity(pos);
        block.setBackpack(new ItemStack(ForgeRegistries.ITEMS.getValue(blockId)));
        var bag = block.getWrapper();
        bag.setMemorySlots(List.of(Pair.of(7, Pair.of(new ItemStack(Items.APPLE), false))));
        for (Direction side : Direction.values()) {
            bag.getStorage().setStackInSlot(7, food(helper, 10, 80));
            IItemHandler handler = block.getCapability(ForgeCapabilities.ITEM_HANDLER, side)
                    .orElseThrow(() -> new AssertionError("Actual sided capability"));
            ServerPlayer player = player(helper);
            Menu menu = new Menu(handler, false);
            RotTransactions.runMenu(player, menu, () -> handler.insertItem(0, food(helper, 2, 20), false));
            check(helper, bag.getStorage().getStackInSlot(7), 12, 70);
            helper.assertTrue(handler.getStackInSlot(0).isEmpty(), "Memory routing retained");
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void travelersActualRefillThroughPlayerEvent(GameTestHelper helper) {
        BackpackWrapper bag = BackpackWrapper.fromStack(new ItemStack(ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("travelersbackpack", "standard"))));
        bag.setLevel(helper.getLevel());
        bag.getUpgrades().setStackInSlot(0, new ItemStack(ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("travelersbackpack", "refill_upgrade"))));
        bag.getUpgradeManager().initializeUpgrades();
        var upgrade = bag.getUpgrade(com.tiviacz.travelersbackpack.inventory.upgrades.refill.RefillUpgrade.class)
                .orElseThrow(() -> new AssertionError("Actual refill upgrade"));
        bag.getStorage().setStackInSlot(0, food(helper, 4, 20));
        ServerPlayer player = player(helper);
        player.getInventory().setItem(0, food(helper, 60, 80));
        Consumer<TickEvent.PlayerTickEvent> listener = event -> {
            if (event.player == player && event.phase == TickEvent.Phase.END) {
                upgrade.refill(new InvWrapper(player.getInventory()), player, new ItemStack(Items.APPLE));
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.PlayerTickEvent.class, listener);
        try {
            ForgeEventFactory.onPlayerPostTick(player);
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
        }
        check(helper, player.getMainHandItem(), 64, 76.25);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void travelersOriginalEquippedEventChain(GameTestHelper helper) {
        var integration = TravelersBackpackConfig.SERVER.backpackSettings.backSlotIntegration;
        boolean previous = integration.get();
        integration.set(false);
        try {
            ServerPlayer player = player(helper);
            ItemStack stack = new ItemStack(ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("travelersbackpack", "standard")));
            CapabilityUtils.equipBackpack(player, stack);
            helper.assertTrue(CapabilityUtils.isWearingBackpack(player), "Original wearable capability discovers the bag");
            BackpackWrapper bag = CapabilityUtils.getBackpackWrapper(player);
            prepareTravelersUpgrade(bag);
            bag.getStorage().setStackInSlot(0, food(helper, 4, 20));
            player.getInventory().setItem(0, food(helper, 60, 80));
            // No test listener and no direct refill invocation.
            ForgeEventFactory.onPlayerPostTick(player);
            check(helper, player.getMainHandItem(), 64, 76.25);
            helper.assertTrue(bag.getStorage().getStackInSlot(0).isEmpty(), "Original upgrade consumed the source");
        } finally {
            integration.set(previous);
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    @SuppressWarnings("unchecked")
    public static void travelersOriginalPlacedTickChain(GameTestHelper helper) throws Exception {
        BlockPos relative = new BlockPos(1, 1, 1);
        var id = new ResourceLocation("travelersbackpack", "standard");
        helper.setBlock(relative, ForgeRegistries.BLOCKS.getValue(id));
        var block = (com.tiviacz.travelersbackpack.blockentity.BackpackBlockEntity) helper.getBlockEntity(relative);
        block.setBackpack(new ItemStack(ForgeRegistries.ITEMS.getValue(id)));
        BackpackWrapper bag = block.getWrapper();
        prepareTravelersUpgrade(bag);
        bag.getStorage().setStackInSlot(0, food(helper, 4, 20));
        ServerPlayer player = player(helper);
        BlockPos pos = block.getBlockPos();
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        player.getInventory().setItem(0, food(helper, 60, 80));
        helper.getLevel().addNewPlayer(player);
        try {
            var state = block.getBlockState();
            BlockEntityTicker<BlockEntity> callback = state.getTicker(helper.getLevel(),
                    (net.minecraft.world.level.block.entity.BlockEntityType<BlockEntity>) block.getType());
            helper.assertTrue(callback != null, "Original backpack block supplies its ticker");
            dispatchTick(helper, block, callback);
            check(helper, player.getMainHandItem(), 64, 76.25);
        } finally {
            player.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void actualBoundTickerDiscoversTwoPlayers(GameTestHelper helper) throws Exception {
        ServerPlayer first = player(helper);
        ServerPlayer second = player(helper);
        first.getInventory().setItem(0, food(helper, 60, 80));
        second.getInventory().setItem(0, food(helper, 60, 40));
        ItemStackHandler source = new ItemStackHandler(2);
        source.setStackInSlot(0, food(helper, 4, 20));
        source.setStackInSlot(1, food(helper, 4, 0));
        BlockPos relative = new BlockPos(1, 1, 1);
        helper.setBlock(relative, Blocks.CHEST);
        BlockEntity block = helper.getBlockEntity(relative);
        boolean[] called = {false};
        BlockEntityTicker<BlockEntity> callback = (level, pos, state, entity) -> {
            called[0] = true;
            first.getInventory().getItem(0).grow(source.extractItem(0, 4, false).getCount());
            second.getInventory().getItem(0).grow(source.extractItem(1, 4, false).getCount());
        };
        // Construct the actual private dispatcher, rather than testing runAutomation alone.
        dispatchTick(helper, block, callback);
        helper.assertTrue(called[0], "Real BoundTickingBlockEntity must invoke its ticker");
        check(helper, first.getMainHandItem(), 64, 76.25);
        check(helper, second.getMainHandItem(), 64, 37.5);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkCachedUiKeepsPartitionsAndPersists(GameTestHelper helper) {
        ItemStack backing = new ItemStack(Items.SHULKER_BOX);
        ProxiedItemStackHandler first = new ProxiedItemStackHandler(backing, "First", 2);
        ProxiedItemStackHandler second = new ProxiedItemStackHandler(backing, "Second", 2);
        first.setStackInSlot(0, food(helper, 10, 80));
        second.setStackInSlot(0, food(helper, 10, 40));
        ServerPlayer player = player(helper);
        Menu menu = new Menu(first, true);
        menu.setCarried(food(helper, 2, 20));
        RotTransactions.runMenu(player, menu, () -> {
            CachedItemHandlerSlot.cache(menu);
            menu.clicked(0, 0, ClickType.PICKUP, player);
            CachedItemHandlerSlot.applyCache(menu);
            // This mod's direct insert replaces the old contents; preserve that original behavior.
            second.insertItem(0, food(helper, 2, 60), false);
        });
        check(helper, new ProxiedItemStackHandler(backing, "First", 2).getStackInSlot(0), 12, 70);
        check(helper, new ProxiedItemStackHandler(backing, "Second", 2).getStackInSlot(0), 2, 60);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkOriginalMenuPacketAndCapabilityShareOneTarget(GameTestHelper helper) {
        helper.assertTrue(BackpackModule.backpack != null, "Actual Quark Oddities backpack is enabled");
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(BackpackModule.backpack);
        player.getInventory().setItem(38, backpack);
        IItemHandlerModifiable capability = (IItemHandlerModifiable) backpack
                .getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(
                        () -> new AssertionError("Original Quark item capability"));
        capability.setStackInSlot(0, food(helper, 10, 80));
        BackpackMenu menu = new BackpackMenu(2, player);
        player.containerMenu = menu;
        menu.setCarried(food(helper, 2, 20));
        int clicked = -1;
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.getSlot(i) instanceof SlotItemHandler slot
                    && slot.getItemHandler() instanceof org.violetmoon.quark.base.util.InventoryIIH
                    && slot.getContainerSlot() == 0) clicked = i;
        }
        helper.assertTrue(clicked >= 0, "Original InventoryIIH menu slot exists");
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId,
                menu.getStateId(), clicked, 0, ClickType.PICKUP, ItemStack.EMPTY, new Int2ObjectOpenHashMap<>()));
        check(helper, capability.getStackInSlot(0), 12, 70);
        RotTransactions.runMenu(player, menu, () ->
                ItemHandlerHelper.insertItem(capability, food(helper, 2, 60), false));
        check(helper, capability.getStackInSlot(0), 2, 60);
        check(helper, menu.getSlot(clicked).getItem(), 2, 60);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkRejectedCapabilityThenUiDoesNotDuplicateSlot(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(BackpackModule.backpack);
        player.getInventory().setItem(38, backpack);
        IItemHandlerModifiable capability = (IItemHandlerModifiable) backpack
                .getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
        capability.setStackInSlot(0, food(helper, 10, 80));
        for (int i = 1; i < capability.getSlots(); i++) {
            capability.setStackInSlot(i, new ItemStack(Items.STONE, 64));
        }
        BackpackMenu menu = new BackpackMenu(2, player);
        player.containerMenu = menu;
        menu.setCarried(food(helper, 2, 20));
        int clicked = -1;
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.getSlot(i) instanceof SlotItemHandler slot
                    && slot.getItemHandler() instanceof org.violetmoon.quark.base.util.InventoryIIH
                    && slot.getContainerSlot() == 0) clicked = i;
        }
        helper.assertTrue(clicked >= 0, "Original backpack slot exists");
        int slot = clicked;
        RotTransactions.runMenu(player, menu, () -> {
            // A rejected helper call still enrolls this same slot through the capability view.
            ItemStack rejected = ItemHandlerHelper.insertItem(capability, new ItemStack(Items.CARROT, 2), false);
            helper.assertTrue(rejected.getCount() == 2, "Different food must be rejected");
            menu.clicked(slot, 0, ClickType.PICKUP, player);
        });
        check(helper, capability.getStackInSlot(0), 12, 70);
        check(helper, menu.getSlot(clicked).getItem(), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkEmptyCapabilityAndUiShareTheFirstWrittenSlot(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(BackpackModule.backpack);
        player.getInventory().setItem(38, backpack);
        IItemHandlerModifiable capability = (IItemHandlerModifiable) backpack
                .getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
        BackpackMenu menu = new BackpackMenu(2, player);
        int slot = quarkSlot(menu, 0);
        helper.assertTrue(slot >= 0, "Original empty backpack slot exists");
        menu.setCarried(food(helper, 2, 80));
        RotTransactions.runMenu(player, menu, () -> {
            capability.insertItem(0, food(helper, 2, 20), false);
            menu.clicked(slot, 0, ClickType.PICKUP, player);
        });
        check(helper, capability.getStackInSlot(0), 4, 50);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkFullExtractionAndLaterUiRefillPersist(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(BackpackModule.backpack);
        player.getInventory().setItem(38, backpack);
        player.getInventory().setItem(0, food(helper, 60, 80));
        IItemHandlerModifiable capability = (IItemHandlerModifiable) backpack
                .getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
        capability.setStackInSlot(0, food(helper, 4, 20));
        BackpackMenu menu = new BackpackMenu(2, player);
        int slot = quarkSlot(menu, 0);
        RotTransactions.runMenu(player, menu, () -> {
            ItemStack extracted = capability.extractItem(0, 4, false);
            player.getInventory().getItem(0).grow(extracted.getCount());
        });
        check(helper, player.getMainHandItem(), 64, 76.25);
        helper.assertTrue(capability.getStackInSlot(0).isEmpty(), "Actual source is empty after extraction");
        menu.setCarried(food(helper, 2, 20));
        player.containerMenu = menu;
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId,
                menu.getStateId(), slot, 0, ClickType.PICKUP, ItemStack.EMPTY, new Int2ObjectOpenHashMap<>()));
        check(helper, new ProxiedItemStackHandler(backpack, 27).getStackInSlot(0), 2, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkReplacingNbtListKeepsTheCapabilitySlotStable(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(BackpackModule.backpack);
        player.getInventory().setItem(38, backpack);
        IItemHandlerModifiable capability = (IItemHandlerModifiable) backpack
                .getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
        capability.setStackInSlot(0, food(helper, 10, 80));
        BackpackMenu menu = new BackpackMenu(2, player);
        int slot = quarkSlot(menu, 0);
        menu.setCarried(food(helper, 2, 20));
        RotTransactions.runMenu(player, menu, () -> {
            backpack.getOrCreateTag().put("Inventory", backpack.getTag().getList("Inventory", 10).copy());
            ItemHandlerHelper.insertItem(capability, new ItemStack(Items.CARROT, 64), true);
            menu.clicked(slot, 0, ClickType.PICKUP, player);
        });
        check(helper, new ProxiedItemStackHandler(backpack, 27).getStackInSlot(0), 12, 70);
        helper.succeed();
    }

    private static int quarkSlot(BackpackMenu menu, int index) {
        for (int i = 0; i < menu.slots.size(); i++) {
            if (menu.getSlot(i) instanceof SlotItemHandler slot
                    && slot.getItemHandler() instanceof org.violetmoon.quark.base.util.InventoryIIH
                    && slot.getContainerSlot() == index) return i;
        }
        return -1;
    }

    private static void prepareTravelersUpgrade(BackpackWrapper bag) {
        bag.getUpgrades().setStackInSlot(0, new ItemStack(ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("travelersbackpack", "refill_upgrade"))));
        bag.getUpgradeManager().initializeUpgrades();
        var upgrade = bag.getUpgrade(com.tiviacz.travelersbackpack.inventory.upgrades.refill.RefillUpgrade.class)
                .orElseThrow(() -> new AssertionError("Original refill upgrade initialized"));
        SlotItemHandler filter = (SlotItemHandler) upgrade.getUpgradeSlots(null, bag, 0, 0).get(0);
        ((IItemHandlerModifiable) filter.getItemHandler()).setStackInSlot(0, new ItemStack(Items.APPLE));
        upgrade.setCooldown(1);
        bag.setUpgradeTickInterval(1);
    }

    private static <T extends BlockEntity> void dispatchTick(GameTestHelper helper, T block,
            BlockEntityTicker<T> callback) throws Exception {
        Class<?> type = Class.forName("net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity");
        var constructor = type.getDeclaredConstructor(LevelChunk.class, BlockEntity.class, BlockEntityTicker.class);
        constructor.setAccessible(true);
        TickingBlockEntity ticker = (TickingBlockEntity) constructor.newInstance(
                helper.getLevel().getChunkAt(block.getBlockPos()), block, callback);
        ticker.tick();
    }

    @SuppressWarnings("unchecked")
    static void tickOriginalBlock(GameTestHelper helper, BlockEntity block) throws Exception {
        BlockEntityTicker<BlockEntity> ticker = block.getBlockState().getTicker(helper.getLevel(),
                (net.minecraft.world.level.block.entity.BlockEntityType<BlockEntity>) block.getType());
        helper.assertTrue(ticker != null, "Original block ticker is available");
        dispatchTick(helper, block, ticker);
    }

    private static ItemStack food(GameTestHelper helper, int count, double rot) {
        ItemStack stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    private static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "rot-automation"));
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { }
        };
        new ServerGamePacketListenerImpl(player.server, connection, player);
        return player;
    }

    private static void check(GameTestHelper helper, ItemStack stack, int count, double rot) {
        helper.assertTrue(stack.getCount() == count && Math.abs(RotManager.getRot(stack) - rot) < 1.0E-7,
                "Expected " + count + " at " + rot + ", got " + stack.getCount() + " at " + RotManager.getRot(stack));
    }

    private static final class Menu extends AbstractContainerMenu {
        Menu(IItemHandler storage, boolean cached) {
            super(MenuType.GENERIC_9x1, 2);
            for (int slot = 0; slot < storage.getSlots(); slot++) {
                addSlot(cached ? new CachedItemHandlerSlot(storage, slot, 0, 0)
                        : new SlotItemHandler(storage, slot, 0, 0));
            }
        }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) { return true; }
    }

    private record Reindexed(ItemStackHandler storage) implements IItemHandlerModifiable {
        @Override public int getSlots() { return storage.getSlots(); }
        @Override public ItemStack getStackInSlot(int slot) { return storage.getStackInSlot(1 - slot); }
        @Override public void setStackInSlot(int slot, ItemStack stack) { storage.setStackInSlot(1 - slot, stack); }
        @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            return storage.insertItem(1 - slot, stack, simulate);
        }
        @Override public ItemStack extractItem(int slot, int count, boolean simulate) {
            return storage.extractItem(1 - slot, count, simulate);
        }
        @Override public int getSlotLimit(int slot) { return storage.getSlotLimit(1 - slot); }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return storage.isItemValid(1 - slot, stack); }
    }
}
