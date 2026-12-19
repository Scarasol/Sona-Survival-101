package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.manager.RotHandlerObservation;
import com.scarasol.sona.manager.RotItemHandlerWrapper;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import com.tiviacz.travelersbackpack.inventory.BackpackWrapper;
import com.tiviacz.travelersbackpack.inventory.sorter.ContainerSorter;
import com.tiviacz.travelersbackpack.inventory.sorter.SortSelector;
import com.tiviacz.travelersbackpack.inventory.menu.BackpackItemMenu;
import com.tiviacz.travelersbackpack.util.ItemStackUtils;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.core.NonNullList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.SlotItemHandler;
import net.minecraftforge.items.VanillaInventoryCodeHooks;
import net.minecraftforge.items.wrapper.SidedInvWrapper;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.registries.ForgeRegistries;
import net.p3pp3rf1y.sophisticatedcore.inventory.ItemStackKey;
import net.p3pp3rf1y.sophisticatedbackpacks.api.CapabilityBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackBlockEntity;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedbackpacks.upgrades.refill.RefillUpgradeWrapper;
import net.p3pp3rf1y.sophisticatedcore.upgrades.pickup.PickupUpgradeWrapper;
import noobanidus.mods.lootr.block.entities.LootrChestBlockEntity;
import noobanidus.mods.lootr.data.ChestData;
import org.violetmoon.quark.base.handler.ProxiedItemStackHandler;
import org.violetmoon.quark.base.handler.SortingHandler;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotGameTests {
    @GameTest(template = "rot_empty")
    public static void comparisons(GameTestHelper helper) {
        CompoundTag a = new CompoundTag();
        a.putDouble("RotMultiplier", 1);
        CompoundTag b = new CompoundTag();
        b.putDouble("RotValue", 0);
        CompoundTag c = new CompoundTag();
        c.putDouble("RotMultiplier", 2);
        helper.assertTrue(a.equals(b) && b.equals(c) && a.equals(c), "Rot equality must be transitive");
        helper.assertTrue(a.hashCode() == b.hashCode() && b.hashCode() == c.hashCode(), "Equal tags need equal hashes");
        var map = new HashMap<CompoundTag, String>();
        map.put(a, "present");
        helper.assertTrue("present".equals(map.get(c)), "Hash lookup must use the same comparison");
        helper.assertTrue(!RotManager.tagsEqual(a, c, false), "Strict comparison must see rot fields");
        ItemStack first = food(helper, 10, 20);
        ItemStack second = food(helper, 10, 80);
        helper.assertTrue(ItemStackUtils.isSameItemSameTags(first, second), "Travelers private comparison");
        ItemStackKey firstKey = ItemStackKey.of(first);
        ItemStackKey secondKey = ItemStackKey.of(second);
        helper.assertTrue(firstKey.equals(secondKey) && firstKey.hashCode() == secondKey.hashCode(), "Sophisticated sorting key");
        helper.assertTrue(!RotManager.sameFullStack(first, second), "Observation must see a rot-only change");
        helper.assertTrue(ItemHandlerHelper.canItemStacksStack(new ItemStack(Items.APPLE), first), "Missing rot tag compatibility");
        CompoundTag nestedA = new CompoundTag();
        nestedA.putDouble("RotValue", 1);
        CompoundTag nestedB = new CompoundTag();
        nestedB.putDouble("RotValue", 99);
        first.getOrCreateTag().put("Nested", nestedA);
        second.getOrCreateTag().put("Nested", nestedB);
        helper.assertTrue(first.getTag().equals(second.getTag())
                && first.getTag().hashCode() == second.getTag().hashCode(), "Nested projection must preserve hash equality");
        helper.assertTrue(RotManager.sameGroup(first, second), "Grouping must follow the stacking projection");
        helper.assertTrue(!RotManager.sameFullStack(first, second), "Strict nested observation");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void playerInventoryAddMergesDifferentRot(GameTestHelper helper) {
        boolean stackable = CommonConfig.ROT_STACKABLE.get();
        helper.assertTrue(RotManager.isRotStackable() == stackable,
                "Effective rot comparison mode must match the loaded config");
        for (boolean fullInventory : new boolean[]{false, true}) {
            var inventory = player(helper).getInventory();
            int targetCount = fullInventory ? 62 : 10;
            ItemStack target = food(helper, targetCount, 20);
            ItemStack input = food(helper, 4, 80);
            long inputTime = helper.getLevel().getGameTime() + 1;
            RotManager.putRotSaveTime(input, inputTime);
            inventory.setItem(0, target);
            if (fullInventory) {
                for (int slot = 1; slot < inventory.items.size(); slot++) {
                    inventory.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
                }
            }
            helper.assertTrue(ItemStack.isSameItemSameTags(target, input) == stackable,
                    "Vanilla comparator disagrees with Rot Stackable=" + stackable);

            boolean fullyAdded = inventory.add(input);
            int merged = stackable ? (fullInventory ? 2 : 4) : 0;
            int remaining = fullInventory ? 4 - merged : 0;
            ItemStack stored = inventory.getItem(0);
            helper.assertTrue(fullyAdded == (remaining == 0),
                    "Inventory.add must report false when its final attempt cannot place the remainder");
            helper.assertTrue(input.getCount() == remaining,
                    "Inventory.add retained the wrong input count (full=" + fullInventory
                            + ", stackable=" + stackable + ", remainder=" + input.getCount() + ")");
            helper.assertTrue(stored.getCount() == targetCount + merged,
                    "Inventory.add routed the wrong quantity to the existing player slot");
            checkRot(helper, stored, (targetCount * 20.0 + merged * 80.0) / (targetCount + merged));
            if (remaining > 0) {
                checkRot(helper, input, 80);
                helper.assertTrue(RotManager.getRotSaveTime(input) == inputTime,
                        "Inventory.add must preserve the unaccepted source's save time");
            }
            if (!fullInventory) {
                ItemStack spill = inventory.getItem(1);
                if (stackable) {
                    helper.assertTrue(spill.isEmpty(), "A complete merge must not spill into an empty slot");
                } else {
                    helper.assertTrue(spill.is(Items.APPLE) && spill.getCount() == 4,
                            "Non-stackable food must go into a separate slot");
                    checkRot(helper, spill, 80);
                }
            }
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void playerInventoryMenuClickMergesDifferentRot(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        var inventory = player.getInventory();
        var menu = player.inventoryMenu;
        int slot = menu.findSlot(inventory, 0).orElseThrow();
        inventory.setItem(0, food(helper, 10, 20));
        ItemStack carried = food(helper, 4, 80);
        RotManager.putRotSaveTime(carried, helper.getLevel().getGameTime() + 1);
        menu.setCarried(carried);

        boolean stackable = CommonConfig.ROT_STACKABLE.get();
        var prediction = new Int2ObjectOpenHashMap<ItemStack>();
        prediction.put(slot, stackable ? food(helper, 14, 20) : carried.copy());
        ItemStack predictedCarried = stackable ? ItemStack.EMPTY : inventory.getItem(0).copy();
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(
                menu.containerId, menu.getStateId(), slot, 0, ClickType.PICKUP, predictedCarried, prediction));
        if (stackable) {
            helper.assertTrue(inventory.getItem(0).getCount() == 14 && menu.getCarried().isEmpty(),
                    "InventoryMenu pickup must merge into the existing player slot");
            checkRot(helper, inventory.getItem(0), (10 * 20.0 + 4 * 80.0) / 14.0);
        } else {
            helper.assertTrue(inventory.getItem(0).getCount() == 4 && menu.getCarried().getCount() == 10,
                    "InventoryMenu pickup must swap incompatible stacks without mixing them");
            checkRot(helper, inventory.getItem(0), 80);
            checkRot(helper, menu.getCarried(), 20);
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void copyOnReadAndOneCommit(GameTestHelper helper) {
        CopyingHandler handler = new CopyingHandler();
        handler.setStackInSlot(0, food(helper, 10, 80));
        handler.writes = 0;
        IItemHandler wrapper = RotItemHandlerWrapper.wrap(handler);
        ItemStack remainder = ItemHandlerHelper.insertItemStacked(wrapper, food(helper, 2, 20), false);
        helper.assertTrue(remainder.isEmpty(), "Insertion accepted");
        checkRot(helper, handler.getStackInSlot(0), 70);
        helper.assertTrue(handler.writes == 1, "Helper, wrapper and implementation must correct once");
        ItemStackHandler reloaded = new ItemStackHandler(2);
        reloaded.deserializeNBT(handler.serializeNBT());
        checkRot(helper, reloaded.getStackInSlot(0), 70);
        long saved = RotManager.getRotSaveTime(handler.getStackInSlot(0));
        ItemHandlerHelper.insertItemStacked(wrapper, food(helper, 2, 10), true);
        checkRot(helper, handler.getStackInSlot(0), 70);
        helper.assertTrue(RotManager.getRotSaveTime(handler.getStackInSlot(0)) == saved, "Simulation must preserve time");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void capabilityLifecycle(GameTestHelper helper) {
        RotItemHandlerWrapper.Cache cache = new RotItemHandlerWrapper.Cache();
        LazyOptional<IItemHandler> original = LazyOptional.of(() -> new ItemStackHandler(1));
        LazyOptional<IItemHandler> first = cache.wrap(ForgeCapabilities.ITEM_HANDLER, original);
        helper.assertTrue(first == cache.wrap(ForgeCapabilities.ITEM_HANDLER, original), "Reuse capability optional");
        helper.assertTrue(first.isPresent(), "Wrapped handler available");
        original.invalidate();
        helper.assertTrue(!first.isPresent(), "Original invalidation must invalidate wrapper");
        LazyOptional<IItemHandler> rebuilt = LazyOptional.of(() -> new ItemStackHandler(1));
        helper.assertTrue(cache.wrap(ForgeCapabilities.ITEM_HANDLER, rebuilt).isPresent(), "Rebuilt provider usable");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void recursiveInventories(GameTestHelper helper) {
        ItemStackHandler child = new ItemStackHandler(1);
        child.setStackInSlot(0, food(helper, 10, 0));
        ItemStackHandler parent = new ItemStackHandler(1) {
            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (!simulate) child.insertItem(0, food(helper, 2, 60), false);
                return super.insertItem(slot, stack, simulate);
            }
        };
        parent.setStackInSlot(0, food(helper, 10, 80));
        ItemHandlerHelper.insertItem(parent, food(helper, 2, 20), false);
        checkRot(helper, parent.getStackInSlot(0), 70);
        checkRot(helper, child.getStackInSlot(0), 10);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void setterReentryAndExceptionCleanup(GameTestHelper helper) {
        ItemStackHandler child = new ItemStackHandler(1);
        child.setStackInSlot(0, food(helper, 10, 0));
        ItemStackHandler parent = new ItemStackHandler(1) {
            boolean fired;
            @Override
            public void setStackInSlot(int slot, ItemStack stack) {
                super.setStackInSlot(slot, stack);
                if (!fired && stack.getCount() == 12) {
                    fired = true;
                    child.insertItem(0, food(helper, 2, 60), false);
                }
            }
        };
        parent.setStackInSlot(0, food(helper, 10, 80));
        parent.insertItem(0, food(helper, 2, 20), false);
        checkRot(helper, parent.getStackInSlot(0), 70);
        helper.assertTrue(child.getStackInSlot(0).getCount() == 12, "Setter callback still executes its original action");
        checkRot(helper, child.getStackInSlot(0), 0);
        ServerPlayer player = player(helper);
        ItemStackHandler ui = new ItemStackHandler(2);
        ui.setStackInSlot(0, food(helper, 10, 0));
        ui.setStackInSlot(1, food(helper, 10, 100));
        TestMenu menu = new TestMenu(ui);
        IllegalStateException expected = new IllegalStateException("intentional audit failure");
        try {
            RotTransactions.runMenu(player, menu, () -> {
                ui.getStackInSlot(0).grow(10);
                menu.getSlot(1).set(ItemStack.EMPTY);
                menu.getSlot(0).setChanged();
                throw expected;
            });
            helper.fail("Operation must propagate its exception");
        } catch (IllegalStateException actual) {
            helper.assertTrue(actual == expected, "Original failure preserved");
        }
        checkRot(helper, ui.getStackInSlot(0), 50);
        ItemStackHandler later = new ItemStackHandler(1);
        later.setStackInSlot(0, food(helper, 10, 80));
        later.insertItem(0, food(helper, 2, 20), false);
        checkRot(helper, later.getStackInSlot(0), 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void commitPreservesSetterSideEffects(GameTestHelper helper) {
        class CallbackHandler extends ItemStackHandler {
            boolean armed;
            boolean fired;
            CallbackHandler() { super(2); }
            @Override
            public void setStackInSlot(int slot, ItemStack stack) {
                super.setStackInSlot(slot, stack);
                if (armed && !fired) {
                    fired = true;
                    RotManager.putRot(super.getStackInSlot(1 - slot), 77);
                }
            }
        }
        CallbackHandler handler = new CallbackHandler();
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        TestMenu menu = new TestMenu(handler);
        RotTransactions.runMenu(player(helper), menu, () -> {
            menu.getSlot(0).set(ItemStack.EMPTY);
            menu.getSlot(1).set(ItemStack.EMPTY);
            menu.getSlot(0).set(food(helper, 10, 0));
            menu.getSlot(1).set(food(helper, 10, 100));
            handler.armed = true;
        });
        double first = RotManager.getRot(handler.getStackInSlot(0));
        double second = RotManager.getRot(handler.getStackInSlot(1));
        helper.assertTrue((first == 50 && second == 77) || (first == 77 && second == 50),
                "A correction callback must preserve its explicit edit to the next slot");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void opaqueCopyingDelegate(GameTestHelper helper) {
        CopyingHandler stored = new CopyingHandler();
        stored.setStackInSlot(0, food(helper, 10, 80));
        IItemHandlerModifiable opaque = new IItemHandlerModifiable() {
            @Override public int getSlots() { return stored.getSlots(); }
            @Override public ItemStack getStackInSlot(int slot) { return stored.getStackInSlot(slot); }
            @Override public void setStackInSlot(int slot, ItemStack stack) { stored.setStackInSlot(slot, stack); }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return stored.insertItem(slot, stack, simulate);
            }
            @Override public ItemStack extractItem(int slot, int count, boolean simulate) {
                return stored.extractItem(slot, count, simulate);
            }
            @Override public int getSlotLimit(int slot) { return stored.getSlotLimit(slot); }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return stored.isItemValid(slot, stack); }
        };
        stored.writes = 0;
        ItemHandlerHelper.insertItem(opaque, food(helper, 2, 20), false);
        checkRot(helper, stored.getStackInSlot(0), 70);
        helper.assertTrue(stored.writes == 1, "Opaque delegate and common implementation must not both write");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void packetClickAndStrictSynchronization(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler handler = new ItemStackHandler(2);
        handler.setStackInSlot(0, food(helper, 10, 100));
        TestMenu menu = new TestMenu(handler);
        player.containerMenu = menu;
        menu.setCarried(food(helper, 10, 0));
        double[] sent = {-1, -1};
        menu.setSynchronizer(new ContainerSynchronizer() {
            @Override public void sendInitialData(AbstractContainerMenu source, NonNullList<ItemStack> slots,
                                                   ItemStack carried, int[] data) { }
            @Override public void sendSlotChange(AbstractContainerMenu source, int slot, ItemStack stack) {
                if (slot == 0) sent[0] = RotManager.getRot(stack);
            }
            @Override public void sendCarriedChange(AbstractContainerMenu source, ItemStack stack) {
                sent[1] = RotManager.getRot(stack);
            }
            @Override public void sendDataChange(AbstractContainerMenu source, int index, int value) { }
        });
        Int2ObjectOpenHashMap<ItemStack> prediction = new Int2ObjectOpenHashMap<>();
        prediction.put(0, food(helper, 20, 100));
        player.connection.handleContainerClick(new ServerboundContainerClickPacket(
                menu.containerId, menu.getStateId(), 0, 0, ClickType.PICKUP, ItemStack.EMPTY, prediction));
        checkRot(helper, handler.getStackInSlot(0), 50);
        helper.assertTrue(menu.getCarried().isEmpty(), "Click merges the carried stack");
        helper.assertTrue(sent[0] == 50, "Corrected rot must survive remote prediction snapshots");
        RotManager.putRot(handler.getStackInSlot(0), 60);
        menu.setCarried(food(helper, 1, 20));
        menu.broadcastChanges();
        RotManager.putRot(menu.getCarried(), 30);
        menu.broadcastChanges();
        helper.assertTrue(sent[0] == 60 && sent[1] == 30, "Rot-only slot and carried changes must synchronize");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void travelersSortThroughForgeTask(GameTestHelper helper) throws Exception {
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("travelersbackpack", "standard")));
        BackpackWrapper wrapper = BackpackWrapper.fromStack(backpack);
        wrapper.setBackpackOwner(player);
        wrapper.setLevel(helper.getLevel());
        ItemStackHandler handler = wrapper.getStorage();
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        player.containerMenu = new TestMenu(wrapper.getStorageForInputOutput());
        forgeWork(player, () -> ContainerSorter.sortBackpack(wrapper, player, SortSelector.SortType.NAME, false));
        checkFoodMass(helper, handler, 20, 1000);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedSortThroughForgeTask(GameTestHelper helper) throws Exception {
        ServerPlayer player = player(helper);
        ItemStack backpack = new ItemStack(ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("sophisticatedbackpacks", "backpack")));
        var wrapper = new net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper(backpack);
        wrapper.onInit(helper.getLevel());
        var handler = wrapper.getInventoryHandler();
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        player.containerMenu = new TestMenu(handler);
        forgeWork(player, wrapper::sort);
        checkFoodMass(helper, handler, 20, 1000);
        handler.insertItem(food(helper, 2, 20), false);
        checkFoodMass(helper, handler, 22, 1040);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedPickupUpgrade(GameTestHelper helper) {
        for (int scenario = 0; scenario < 4; scenario++) {
            ServerPlayer player = player(helper);
            IBackpackWrapper bag = sophisticatedBag(helper, player, "pickup_upgrade");
            var handler = bag.getInventoryHandler();
            PickupUpgradeWrapper pickup = bag.getUpgradeHandler()
                    .getWrappersThatImplement(PickupUpgradeWrapper.class).get(0);
            pickup.getFilterLogic().setAllowList(false);
            int initial = scenario == 0 ? 10 : scenario == 1 ? 62 : 64;
            if (scenario > 0) {
                for (int slot = 0; slot < handler.getSlots(); slot++) {
                    handler.setStackInSlot(slot, new ItemStack(Items.STONE, 64));
                }
            }
            ItemStack existing = food(helper, initial, 80);
            RotManager.putRotSaveTime(existing, 0);
            handler.setStackInSlot(0, existing);
            if (scenario == 3) {
                pickup.getFilterLogic().setAllowList(true);
                pickup.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.CARROT));
            }
            ItemStack input = food(helper, 5, 20);
            long time = RotManager.getRotSaveTime(handler.getStackInSlot(0));
            pickup.pickup(helper.getLevel(), input, true);
            helper.assertTrue(handler.getStackInSlot(0).getCount() == initial
                    && RotManager.getRotSaveTime(handler.getStackInSlot(0)) == time, "Pickup simulation is read-only");
            ItemEntity entity = new ItemEntity(helper.getLevel(), player.getX(), player.getY(), player.getZ(), input);
            entity.setNoPickUpDelay();
            entity.playerTouch(player);
            int accepted = scenario == 0 ? 5 : scenario == 1 ? 2 : 0;
            helper.assertTrue(handler.getStackInSlot(0).getCount() == initial + accepted,
                    "Actual pickup upgrade accepted the expected quantity, scenario " + scenario);
            checkRot(helper, handler.getStackInSlot(0), (initial * 80.0 + accepted * 20) / (initial + accepted));
            helper.assertTrue(RotManager.getRotSaveTime(handler.getStackInSlot(0))
                    == (accepted > 0 ? helper.getLevel().getGameTime() : time),
                    "Accepted pickup establishes the baseline; rejection preserves it");
            if (scenario < 2) {
                helper.assertTrue(entity.getItem().getCount() == 5 - accepted,
                        "Upgrade must leave the unaccepted entity remainder");
            } else {
                helper.assertTrue(player.getInventory().countItem(Items.APPLE) == 5,
                        "Rejected upgrade falls back to the original player pickup");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedRefillAny(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        IBackpackWrapper bag = sophisticatedBag(helper, player, "refill_upgrade");
        var handler = bag.getInventoryHandler();
        handler.setStackInSlot(0, food(helper, 10, 20));
        handler.setStackInSlot(1, food(helper, 6, 100));
        RefillUpgradeWrapper refill = bag.getUpgradeHandler()
                .getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
        refill.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.APPLE));
        player.getInventory().setItem(0, food(helper, 60, 80));
        tickSophisticatedBag(helper, player, false);
        helper.assertTrue(player.getInventory().getItem(0).getCount() == 64, "Refill tops up the existing player stack");
        checkRot(helper, player.getInventory().getItem(0), (60 * 80.0 + 4 * 20) / 64);
        checkFoodMass(helper, new InvWrapper(player.getInventory()), 64, 4880);
        checkFoodMass(helper, handler, 12, 720);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedTargetedRefill(GameTestHelper helper) {
        for (var target : List.of(RefillUpgradeWrapper.TargetSlot.MAIN_HAND,
                RefillUpgradeWrapper.TargetSlot.OFF_HAND, RefillUpgradeWrapper.TargetSlot.TOOLBAR_3)) {
            for (boolean empty : List.of(false, true)) {
                ServerPlayer player = player(helper);
                IBackpackWrapper bag = sophisticatedBag(helper, player, "advanced_refill_upgrade");
                var handler = bag.getInventoryHandler();
                handler.setStackInSlot(0, food(helper, 10, 20));
                handler.setStackInSlot(1, food(helper, 6, 100));
                RefillUpgradeWrapper refill = bag.getUpgradeHandler()
                        .getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
                refill.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.APPLE));
                refill.setTargetSlot(0, target);
                int slot = target == RefillUpgradeWrapper.TargetSlot.OFF_HAND ? 40
                        : target == RefillUpgradeWrapper.TargetSlot.TOOLBAR_3 ? 2 : 0;
                player.getInventory().setItem(slot, empty ? ItemStack.EMPTY : food(helper, 60, 80));
                if (!empty) RotManager.putRotSaveTime(player.getInventory().getItem(slot), 0);
                tickSophisticatedBag(helper, player, false);
                ItemStack filled = player.getInventory().getItem(slot);
                helper.assertTrue(filled.getCount() == (empty ? 16 : 64), "Targeted refill quantity: " + target);
                checkRot(helper, filled, empty ? 50 : (60 * 80.0 + 4 * 20) / 64);
                helper.assertTrue(RotManager.getRotSaveTime(filled) == helper.getLevel().getGameTime(),
                        "Refill establishes the target baseline");
                checkFoodMass(helper, handler, empty ? 0 : 12, empty ? 0 : 720);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedWornRefill(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        IBackpackWrapper bag = sophisticatedBag(helper, player, "advanced_refill_upgrade");
        player.getInventory().setItem(38, player.getInventory().removeItemNoUpdate(8));
        bag.getInventoryHandler().setStackInSlot(0, food(helper, 4, 20));
        RefillUpgradeWrapper refill = bag.getUpgradeHandler()
                .getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
        refill.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.APPLE));
        refill.setTargetSlot(0, RefillUpgradeWrapper.TargetSlot.MAIN_HAND);
        player.getInventory().setItem(0, food(helper, 60, 80));
        tickSophisticatedBag(helper, player, true);
        checkRot(helper, player.getMainHandItem(), 76.25);
        helper.assertTrue(player.getMainHandItem().getCount() == 64, "Worn backpack refill");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedPlacedRefill(GameTestHelper helper) throws Exception {
        for (boolean targeted : List.of(false, true)) {
            BlockPos pos = new BlockPos(1, 1, 1);
            helper.setBlock(pos, ForgeRegistries.BLOCKS.getValue(
                    new ResourceLocation("sophisticatedbackpacks", "backpack")));
            BackpackBlockEntity block = (BackpackBlockEntity) helper.getBlockEntity(pos);
            block.setBackpack(new ItemStack(ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("sophisticatedbackpacks", "backpack"))));
            IBackpackWrapper bag = block.getBackpackWrapper();
            var capability = block.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.UP);
            IItemHandler nativeHandler = capability.orElseThrow(AssertionError::new);
            helper.assertTrue(!(nativeHandler instanceof RotItemHandlerWrapper)
                    && RotHandlerObservation.registered(nativeHandler), "Placed backpack retains its original handler");
            bag.getUpgradeHandler().setStackInSlot(0, new ItemStack(ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("sophisticatedbackpacks", targeted ? "advanced_refill_upgrade" : "refill_upgrade"))));
            var refill = bag.getUpgradeHandler().getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
            refill.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.APPLE));
            if (targeted) refill.setTargetSlot(0, RefillUpgradeWrapper.TargetSlot.MAIN_HAND);
            var handler = bag.getInventoryHandler();
            handler.setStackInSlot(0, food(helper, 4, 20));
            handler.setStackInSlot(1, food(helper, 4, 100));
            handler.setStackInSlot(2, food(helper, 6, 40));
            ServerPlayer first = player(helper);
            ServerPlayer second = player(helper);
            ServerPlayer distant = player(helper);
            BlockPos absolute = helper.absolutePos(pos);
            for (ServerPlayer player : List.of(first, second, distant)) {
                player.setPos(absolute.getX() + (player == distant ? 8.5 : 0.5),
                        absolute.getY() + 0.5, absolute.getZ() + 0.5);
                player.getInventory().setItem(0, food(helper, 60, 80));
                helper.getLevel().addNewPlayer(player);
            }
            try {
                RotAutomationTests.tickOriginalBlock(helper, block);
                double low = Math.min(RotManager.getRot(first.getMainHandItem()), RotManager.getRot(second.getMainHandItem()));
                double high = Math.max(RotManager.getRot(first.getMainHandItem()), RotManager.getRot(second.getMainHandItem()));
                helper.assertTrue(first.getMainHandItem().getCount() == 64 && second.getMainHandItem().getCount() == 64,
                        "Placed backpack must refill both nearby players");
                helper.assertTrue(Math.abs(low - 76.25) < 1.0E-7 && Math.abs(high - 81.25) < 1.0E-7,
                        "Each player must use its own actual extracted source, got " + low + " / " + high);
                checkFoodMass(helper, handler, 6, 240);
                helper.assertTrue(distant.getMainHandItem().getCount() == 60, "Outside the actual refill radius");
                checkRot(helper, distant.getMainHandItem(), 80);
            } finally {
                first.discard();
                second.discard();
                distant.discard();
            }
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedRefillAcrossSourcesWithOpenMenu(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        IBackpackWrapper bag = sophisticatedBag(helper, player, "refill_upgrade");
        bag.getInventoryHandler().setStackInSlot(0, food(helper, 10, 20));
        bag.getInventoryHandler().setStackInSlot(1, food(helper, 6, 100));
        RefillUpgradeWrapper refill = bag.getUpgradeHandler()
                .getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
        refill.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.APPLE));
        player.getInventory().setItem(0, food(helper, 48, 80));
        player.containerMenu = new BackpackContainer(2, player,
                new BackpackContext.Item(PlayerInventoryProvider.MAIN_INVENTORY, 8));
        tickSophisticatedBag(helper, player, false);
        checkRot(helper, player.getMainHandItem(), 72.5);
        checkFoodMass(helper, bag.getInventoryHandler(), 0, 0);
        checkFoodMass(helper, new InvWrapper(player.getInventory()), 64, 4640);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedRefillNoOpAndCooldown(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        IBackpackWrapper bag = sophisticatedBag(helper, player, "advanced_refill_upgrade");
        var handler = bag.getInventoryHandler();
        handler.setStackInSlot(0, food(helper, 4, 20));
        RefillUpgradeWrapper refill = bag.getUpgradeHandler()
                .getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
        refill.getFilterLogic().getFilterHandler().setStackInSlot(0, new ItemStack(Items.APPLE));
        refill.setTargetSlot(0, RefillUpgradeWrapper.TargetSlot.MAIN_HAND);
        player.getInventory().setItem(0, food(helper, 60, 80));
        tickSophisticatedBag(helper, player, false);
        checkRot(helper, player.getMainHandItem(), 76.25);
        player.getMainHandItem().shrink(1);
        handler.setStackInSlot(0, food(helper, 2, 20));
        long saved = RotManager.getRotSaveTime(player.getMainHandItem());
        tickSophisticatedBag(helper, player, false);
        helper.assertTrue(player.getMainHandItem().getCount() == 63
                && handler.getStackInSlot(0).getCount() == 2
                && RotManager.getRotSaveTime(player.getMainHandItem()) == saved, "Cooldown must preserve both inventories");
        for (boolean full : List.of(false, true)) {
            ServerPlayer other = player(helper);
            IBackpackWrapper otherBag = sophisticatedBag(helper, other, "advanced_refill_upgrade");
            otherBag.getInventoryHandler().setStackInSlot(0, food(helper, 4, 20));
            var otherRefill = otherBag.getUpgradeHandler().getWrappersThatImplement(RefillUpgradeWrapper.class).get(0);
            otherRefill.getFilterLogic().getFilterHandler().setStackInSlot(0,
                    new ItemStack(full ? Items.APPLE : Items.CARROT));
            otherRefill.setTargetSlot(0, RefillUpgradeWrapper.TargetSlot.MAIN_HAND);
            other.getInventory().setItem(0, food(helper, full ? 64 : 60, 80));
            // The real inventory tick also ticks the food itself; compare an already current baseline.
            RotManager.getMultiplier(other.getMainHandItem());
            ItemStack before = other.getMainHandItem().copy();
            tickSophisticatedBag(helper, other, false);
            helper.assertTrue(RotManager.sameFullStack(before, other.getMainHandItem()),
                    "Full target or absent filtered source cannot change rot or baseline: "
                            + before.getTag() + " -> " + other.getMainHandItem().getTag());
            checkFoodMass(helper, otherBag.getInventoryHandler(), 4, 80);
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void vanillaQuickMove(GameTestHelper helper) {
        quickMoveCases(helper, player -> {
            SimpleContainer storage = new SimpleContainer(27);
            return new TransferMenu(ChestMenu.threeRows(2, player.getInventory(), storage), new InvWrapper(storage));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sophisticatedQuickMove(GameTestHelper helper) {
        quickMoveCases(helper, player -> {
            IBackpackWrapper bag = sophisticatedBag(helper, player);
            BackpackContainer menu = new BackpackContainer(2, player,
                    new BackpackContext.Item(PlayerInventoryProvider.MAIN_INVENTORY, 8));
            return new TransferMenu(menu, bag.getInventoryHandler());
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void travelersQuickMove(GameTestHelper helper) {
        quickMoveCases(helper, player -> {
            ItemStack stack = new ItemStack(ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("travelersbackpack", "standard")));
            player.getInventory().setItem(8, stack);
            BackpackWrapper bag = new BackpackWrapper(stack, 1, player, helper.getLevel());
            bag.index = 8;
            return new TransferMenu(new BackpackItemMenu(2, player.getInventory(), bag), bag.getStorage());
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkQuickMove(GameTestHelper helper) {
        quickMoveCases(helper, player -> {
            ItemStack backpack = new ItemStack(org.violetmoon.quark.addons.oddities.module.BackpackModule.backpack);
            player.getInventory().setItem(38, backpack);
            IItemHandlerModifiable storage = (IItemHandlerModifiable) backpack
                    .getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
            return new TransferMenu(new org.violetmoon.quark.addons.oddities.inventory.BackpackMenu(2, player), storage);
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void mcreatorQuickMove(GameTestHelper helper) {
        quickMoveCases(helper, player -> {
            BlockPos pos = new BlockPos(1, 1, 1);
            var fridgeBlock = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("apocalypsenow", "marketfridge"));
            helper.setBlock(pos, fridgeBlock);
            var block = helper.getBlockEntity(pos);
            BlockPos absolute = helper.absolutePos(pos);
            player.setPos(absolute.getX() + 0.5, absolute.getY() + 0.5, absolute.getZ() + 0.5);
            return new TransferMenu(((MenuProvider) block).createMenu(2, player.getInventory(), player),
                    new InvWrapper((Container) block));
        });
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkSortThroughForgeTask(GameTestHelper helper) throws Exception {
        ServerPlayer player = player(helper);
        ItemStackHandler handler = new ItemStackHandler(4);
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(2, food(helper, 10, 100));
        player.containerMenu = new TestMenu(handler);
        forgeWork(player, () -> SortingHandler.sortInventory(handler, new int[0]));
        checkFoodMass(helper, handler, 20, 1000);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void mcreatorFridgeAllSidesAndMenu(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        var fridgeBlock = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("apocalypsenow", "marketfridge"));
        helper.assertTrue(fridgeBlock != null && fridgeBlock != Blocks.AIR, "Imported MCreator fridge is registered");
        helper.setBlock(pos, fridgeBlock);
        var block = helper.getBlockEntity(pos);
        Container container = (Container) block;
        for (Direction side : Direction.values()) {
            container.clearContent();
            container.setItem(0, food(helper, 10, 80));
            IItemHandler handler = block.getCapability(ForgeCapabilities.ITEM_HANDLER, side).orElseThrow(
                    () -> new AssertionError("Missing sided handler"));
            helper.assertTrue(ItemHandlerHelper.insertItem(handler, food(helper, 2, 20), false).isEmpty(),
                    "Fridge must accept input on " + side);
            checkRot(helper, container.getItem(0), 70);
        }
        ServerPlayer player = player(helper);
        var menu = ((MenuProvider) block).createMenu(2, player.getInventory(), player);
        player.containerMenu = menu;
        menu.setCarried(food(helper, 2, 20));
        RotTransactions.runMenu(player, menu, () -> menu.clicked(0, 0, ClickType.PICKUP, player));
        helper.assertTrue(container.getItem(0).getCount() == 14, "MCreator menu shares the physical inventory");
        checkRot(helper, container.getItem(0), (12 * 70.0 + 40) / 14);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void lootrSharedChestKeepsPlayerInventoriesSeparate(GameTestHelper helper) {
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, ForgeRegistries.BLOCKS.getValue(new ResourceLocation("lootr", "lootr_chest")));
        var chest = (LootrChestBlockEntity) helper.getBlockEntity(pos);
        var dimension = helper.getLevel().dimension();
        var storage = ChestData.id(dimension, chest.getBlockPos(), chest.getTileId()).get();
        var data = ChestData.unwrap(storage, chest.getTileId(), dimension, chest.getBlockPos(), chest.getContainerSize());
        ServerPlayer first = player(helper), second = player(helper);
        for (var owner : List.of(first, second)) {
            data.createInventory(owner, (player, inventory, table, seed) ->
                    inventory.setItem(0, food(helper, 2, player == first ? 80 : 20)), chest);
        }
        var a = data.getInventory(first);
        var b = data.getInventory(second);
        helper.assertTrue(a != b && a.getTileId().equals(b.getTileId()), "Two views of one Lootr chest");
        var firstView = new InvWrapper(a);
        var secondView = new InvWrapper(b);
        ItemStack low = food(helper, 2, 0), high = food(helper, 2, 100);
        data.setDirty(false);
        RotTransactions.runMenu(first, new TestMenu(firstView), () -> {
            helper.assertTrue(firstView.insertItem(0, low, false).isEmpty(), "First player insertion accepted");
            RotTransactions.runMenu(second, new TestMenu(secondView), () ->
                    helper.assertTrue(secondView.insertItem(0, high, false).isEmpty(), "Second player insertion accepted"));
        });
        helper.assertTrue(data.isDirty(), "Lootr storage marked dirty");
        var reloaded = ChestData.load(data.save(new CompoundTag()));
        helper.assertTrue(reloaded.getSize() == chest.getContainerSize(), "Lootr storage size persisted");
        ItemStack one = reloaded.getInventory(first).getItem(0);
        ItemStack two = reloaded.getInventory(second).getItem(0);
        helper.assertTrue(one.getCount() == 4 && two.getCount() == 4, "Separate quantities after reload");
        checkRot(helper, one, 40);
        checkRot(helper, two, 60);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void pairedTransfersDoNotPool(GameTestHelper helper) {
        ItemStackHandler handler = new ItemStackHandler(4);
        RotHandlerObservation.register(handler);
        handler.setStackInSlot(0, food(helper, 2, 80));
        handler.setStackInSlot(1, food(helper, 2, 20));
        handler.setStackInSlot(2, food(helper, 2, 0));
        handler.setStackInSlot(3, food(helper, 2, 0));
        RotTransactions.runMenu(player(helper), new TestMenu(handler), () -> {
            ItemStack first = handler.extractItem(0, 2, false);
            ItemStack second = handler.extractItem(1, 2, false);
            helper.assertTrue(handler.insertItem(2, first, false).isEmpty(), "First transfer accepted");
            helper.assertTrue(handler.insertItem(3, second, false).isEmpty(), "Second transfer accepted");
        });
        helper.assertTrue(handler.getStackInSlot(0).isEmpty() && handler.getStackInSlot(1).isEmpty()
                && handler.getStackInSlot(2).getCount() == 4 && handler.getStackInSlot(3).getCount() == 4,
                "Both transfers conserve quantity");
        checkRot(helper, handler.getStackInSlot(2), 40);
        checkRot(helper, handler.getStackInSlot(3), 10);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void capacityProbeKeepsIndependentCallback(GameTestHelper helper) {
        ItemStackHandler handler = new ItemStackHandler(3) {
            @Override public ItemStack getStackInSlot(int slot) { return super.getStackInSlot(slot).copy(); }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (simulate && slot == 0 && getStackInSlot(0).isEmpty()) {
                    setStackInSlot(1, ItemStack.EMPTY);
                    setStackInSlot(2, getStackInSlot(2).copyWithCount(6));
                }
                return super.insertItem(slot, stack, simulate);
            }
        };
        RotHandlerObservation.register(handler);
        handler.setStackInSlot(0, food(helper, 10, 80));
        handler.setStackInSlot(1, food(helper, 2, 20));
        handler.setStackInSlot(2, food(helper, 4, 50));
        TestMenu menu = new TestMenu(handler);
        ItemStack probe = food(helper, 1, 10);
        RotTransactions.runMenu(player(helper), menu, () -> menu.getSlot(0).getMaxStackSize(probe));
        helper.assertTrue(handler.getStackInSlot(0).getCount() == 10 && handler.getStackInSlot(1).isEmpty()
                && handler.getStackInSlot(2).getCount() == 6, "Probe restored, callback persisted");
        checkRot(helper, handler.getStackInSlot(0), 80);
        checkRot(helper, handler.getStackInSlot(2), 40);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void customUiMergeAndSplit(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler handler = new ItemStackHandler(2);
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        TestMenu menu = new TestMenu(handler);
        RotTransactions.runMenu(player, menu, () -> {
            ItemStack first = handler.getStackInSlot(0);
            first.grow(10);
            menu.getSlot(1).set(ItemStack.EMPTY);
            menu.getSlot(0).setChanged();
            menu.getSlot(0).setChanged();
            first.setCount(10);
            menu.getSlot(0).setChanged();
            menu.getSlot(1).set(first.copyWithCount(10));
        });
        checkRot(helper, handler.getStackInSlot(0), 50);
        checkRot(helper, handler.getStackInSlot(1), 50);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void customSort(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler handler = new ItemStackHandler(2);
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        TestMenu menu = new TestMenu(handler);
        ItemStack first = handler.getStackInSlot(0).copy();
        ItemStack second = handler.getStackInSlot(1).copy();
        RotTransactions.runMenu(player, menu, () -> {
            menu.getSlot(0).set(ItemStack.EMPTY);
            menu.getSlot(1).set(ItemStack.EMPTY);
            menu.getSlot(0).set(second);
            menu.getSlot(1).set(first);
        });
        checkRot(helper, handler.getStackInSlot(0), 50);
        checkRot(helper, handler.getStackInSlot(1), 50);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void mixedDropOutput(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler handler = new ItemStackHandler(2);
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        TestMenu menu = new TestMenu(handler);
        ItemEntity[] output = new ItemEntity[1];
        RotTransactions.runMenu(player, menu, () -> {
            handler.getStackInSlot(0).grow(10);
            menu.getSlot(1).set(ItemStack.EMPTY);
            menu.getSlot(0).setChanged();
            output[0] = player.drop(menu.getSlot(0).remove(5), false);
        });
        checkRot(helper, handler.getStackInSlot(0), 50);
        helper.assertTrue(output[0] != null, "Drop must produce an output entity");
        checkRot(helper, output[0].getItem(), 50);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void observedEntityMergeHasOneOwner(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        ItemStackHandler handler = new ItemStackHandler(2);
        handler.setStackInSlot(0, food(helper, 10, 0));
        handler.setStackInSlot(1, food(helper, 10, 100));
        TestMenu menu = new TestMenu(handler);
        ItemEntity[] output = new ItemEntity[1];
        RotTransactions.runMenu(player, menu, () -> {
            handler.getStackInSlot(0).grow(10);
            menu.getSlot(1).set(ItemStack.EMPTY);
            menu.getSlot(0).setChanged();
            output[0] = player.drop(menu.getSlot(0).remove(5), false);
            helper.assertTrue(output[0] != null, "Visible drop output");
            output[0].setItem(ItemEntity.merge(output[0].getItem(), food(helper, 5, 100), 64));
        });
        checkRot(helper, handler.getStackInSlot(0), 50);
        checkRot(helper, output[0].getItem(), 75);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void readOnlyRejectionAndVoid(GameTestHelper helper) {
        ItemStack[] stored = {food(helper, 10, 80)};
        IItemHandler readOnly = new IItemHandler() {
            @Override public int getSlots() { return 1; }
            @Override public ItemStack getStackInSlot(int slot) { return stored[0].copy(); }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                if (!simulate) stored[0].grow(stack.getCount());
                return ItemStack.EMPTY;
            }
            @Override public ItemStack extractItem(int slot, int count, boolean simulate) { return ItemStack.EMPTY; }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return true; }
        };
        ItemHandlerHelper.insertItem(RotItemHandlerWrapper.wrap(readOnly), food(helper, 2, 20), false);
        helper.assertTrue(stored[0].getCount() == 12, "Custom insertion accepted");
        checkRot(helper, stored[0], 80);
        ItemStackHandler full = new ItemStackHandler(1);
        full.setStackInSlot(0, food(helper, 64, 80));
        long originalTime = RotManager.getRotSaveTime(full.getStackInSlot(0));
        helper.assertTrue(!full.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Full inventory rejects input");
        checkRot(helper, full.getStackInSlot(0), 80);
        helper.assertTrue(RotManager.getRotSaveTime(full.getStackInSlot(0)) == originalTime,
                "Rejection cannot reset time");
        ItemStackHandler sink = new ItemStackHandler(1) {
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) { return ItemStack.EMPTY; }
        };
        sink.setStackInSlot(0, food(helper, 10, 80));
        ItemHandlerHelper.insertItem(sink, food(helper, 2, 20), false);
        checkRot(helper, sink.getStackInSlot(0), 80);
        helper.assertTrue(sink.getStackInSlot(0).getCount() == 10, "Consumed input must not be added to stored quantities");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkPersistence(GameTestHelper helper) {
        ItemStack backing = new ItemStack(Items.SHULKER_BOX);
        ProxiedItemStackHandler handler = new ProxiedItemStackHandler(backing, "RotAudit", 2);
        handler.setStackInSlot(0, food(helper, 10, 80));
        handler.insertItem(0, food(helper, 2, 20), false);
        ItemStack reloaded = new ProxiedItemStackHandler(backing, "RotAudit", 2).getStackInSlot(0);
        helper.assertTrue(reloaded.getCount() == 2, "Quark's original handler replaces the slot");
        checkRot(helper, reloaded, 20);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void hopperEntityAndForgeExtraction(GameTestHelper helper) {
        BlockPos hopperPos = new BlockPos(1, 1, 1);
        helper.setBlock(hopperPos, Blocks.HOPPER);
        helper.setBlock(hopperPos.above(), Blocks.CHEST);
        HopperBlockEntity hopper = (HopperBlockEntity) helper.getBlockEntity(hopperPos);
        hopper.setItem(0, food(helper, 10, 80));
        ItemEntity entity = new ItemEntity(helper.getLevel(), 0, 0, 0, food(helper, 2, 20));
        HopperBlockEntity.addItem(hopper, entity);
        checkRot(helper, hopper.getItem(0), 70);
        net.minecraft.world.Container chest = (net.minecraft.world.Container) helper.getBlockEntity(hopperPos.above());
        chest.setItem(0, food(helper, 2, 20));
        VanillaInventoryCodeHooks.extractHook(helper.getLevel(), hopper);
        checkRot(helper, hopper.getItem(0), (12 * 70.0 + 20) / 13);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void sidedSlotIdentity(GameTestHelper helper) {
        class SidedContainer extends SimpleContainer implements WorldlyContainer {
            SidedContainer() { super(2); }
            @Override public int[] getSlotsForFace(Direction side) { return new int[]{1, 0}; }
            @Override public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) { return true; }
            @Override public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) { return true; }
        }
        SidedContainer container = new SidedContainer();
        container.setItem(1, food(helper, 10, 80));
        SidedInvWrapper side = new SidedInvWrapper(container, Direction.NORTH);
        side.insertItem(0, food(helper, 2, 20), false);
        checkRot(helper, container.getItem(1), 70);
        helper.assertTrue(container.getItem(0).isEmpty(), "Sided index must map to the actual slot");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void timeAndMenuLayout(GameTestHelper helper) {
        ServerPlayer player = player(helper);
        SimpleContainer container = new SimpleContainer(2);
        ItemStack stored = food(helper, 10, 20);
        RotManager.putRotSaveTime(stored, 10000 - 1680);
        container.setItem(0, stored);
        player.getInventory().setItem(0, stored.copy());
        List<Slot> slots = List.of(new Slot(player.getInventory(), 0, 0, 0), new Slot(container, 0, 0, 0));
        RotManager.rotInContainer(player, slots, 1, 10000, 1);
        RotManager.rotInContainer(player, slots, 1, 10000, 1);
        checkRot(helper, container.getItem(0), 21);
        checkRot(helper, player.getInventory().getItem(0), 20);
        helper.assertTrue(RotManager.getRotSaveTime(container.getItem(0)) == 10000, "Advance settled baseline");
        helper.succeed();
    }

    private static ItemStack food(GameTestHelper helper, int count, double rot) {
        ItemStack stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, helper.getLevel().getGameTime());
        return stack;
    }

    static ServerPlayer player(GameTestHelper helper) {
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "rot-audit"));
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {
                // No remote client is attached to this fixture.
            }
        };
        ServerGamePacketListenerImpl listener = new ServerGamePacketListenerImpl(player.server, connection, player);
        connection.setListener(listener);
        return player;
    }

    private static void checkRot(GameTestHelper helper, ItemStack stack, double expected) {
        helper.assertTrue(Math.abs(RotManager.getRot(stack) - expected) < 1.0E-7,
                "Expected rot " + expected + ", got " + RotManager.getRot(stack));
    }

    private static void checkFoodMass(GameTestHelper helper, IItemHandler handler, int expectedCount, double expectedMass) {
        int count = 0;
        double mass = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack stack = handler.getStackInSlot(slot);
            if (!stack.is(Items.APPLE)) continue;
            count += stack.getCount();
            mass += stack.getCount() * RotManager.getRot(stack);
        }
        helper.assertTrue(count == expectedCount && Math.abs(mass - expectedMass) < 1.0E-6,
                "Expected " + expectedCount + " apples / mass " + expectedMass + ", got " + count + " / " + mass);
    }

    private static IBackpackWrapper sophisticatedBag(GameTestHelper helper, ServerPlayer player, String... upgrades) {
        ItemStack stack = new ItemStack(ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("sophisticatedbackpacks", "backpack")));
        player.getInventory().setItem(8, stack);
        IBackpackWrapper bag = stack.getCapability(CapabilityBackpackWrapper.getCapabilityInstance())
                .orElseThrow(() -> new AssertionError("Missing actual backpack capability"));
        bag.onInit(helper.getLevel());
        for (int slot = 0; slot < upgrades.length; slot++) {
            bag.getUpgradeHandler().setStackInSlot(slot, new ItemStack(ForgeRegistries.ITEMS.getValue(
                    new ResourceLocation("sophisticatedbackpacks", upgrades[slot]))));
        }
        return bag;
    }

    private static void tickSophisticatedBag(GameTestHelper helper, ServerPlayer player, boolean worn) {
        player.getInventory().tick();
    }

    record TransferMenu(AbstractContainerMenu menu, IItemHandlerModifiable storage) { }

    static void quickMoveCases(GameTestHelper helper, Function<ServerPlayer, TransferMenu> factory) {
        for (int scenario = 0; scenario < 8; scenario++) {
            ServerPlayer player = player(helper);
            TransferMenu view = factory.apply(player);
            AbstractContainerMenu menu = view.menu;
            IItemHandlerModifiable storage = view.storage;
            ItemStack bag = player.getInventory().getItem(8);
            for (int slot = 0; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
            if (!bag.isEmpty()) player.getInventory().setItem(8, bag);
            for (int slot = 0; slot < storage.getSlots(); slot++) storage.setStackInSlot(slot, new ItemStack(Items.STONE, 64));
            boolean toPlayer = scenario % 2 == 1;
            IItemHandlerModifiable playerInventory = new InvWrapper(player.getInventory());
            IItemHandlerModifiable source = toPlayer ? storage : playerInventory;
            IItemHandlerModifiable target = toPlayer ? playerInventory : storage;
            int sourceSlot = toPlayer ? 5 : 12;
            int targetSlot = toPlayer ? 3 : 2;
            int extraSlot = 7;
            source.setStackInSlot(sourceSlot, food(helper, 10, 20));
            int targetCount = scenario < 2 ? 10 : scenario < 4 || scenario >= 6 ? 60 : 64;
            target.setStackInSlot(targetSlot, food(helper, targetCount, 80));
            if (scenario >= 6) target.setStackInSlot(extraSlot, food(helper, 60, 40));
            int packetSlot = -1;
            for (int slot = 0; slot < menu.slots.size(); slot++) {
                Slot candidate = menu.getSlot(slot);
                if (candidate.getItem().is(Items.APPLE) && RotManager.getRot(candidate.getItem()) == 20) {
                    packetSlot = slot;
                    break;
                }
            }
            helper.assertTrue(packetSlot >= 0, "Real menu exposes the transfer source");
            player.containerMenu = menu;
            helper.assertTrue(menu.stillValid(player), "Real menu must pass its original validity check");
            player.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId,
                    menu.getStateId(), packetSlot, 0, ClickType.QUICK_MOVE, ItemStack.EMPTY,
                    new Int2ObjectOpenHashMap<>()));
            int accepted = scenario < 2 ? 10 : scenario < 4 ? 4 : scenario < 6 ? 0 : 8;
            helper.assertTrue(source.getStackInSlot(sourceSlot).getCount() == 10 - accepted,
                    "Quick move remainder, scenario " + scenario);
            ItemStack first = target.getStackInSlot(targetSlot);
            int firstAccepted = first.getCount() - targetCount;
            checkRot(helper, first, (targetCount * 80.0 + firstAccepted * 20) / first.getCount());
            if (scenario >= 6) {
                ItemStack extra = target.getStackInSlot(extraSlot);
                checkRot(helper, extra, (60 * 40.0 + (extra.getCount() - 60) * 20) / extra.getCount());
            }
            double expectedMass = 200 + targetCount * 80.0 + (scenario >= 6 ? 2400 : 0);
            double actualMass = 0;
            int count = 0;
            for (IItemHandler inventory : List.of(source, target)) {
                for (int slot = 0; slot < inventory.getSlots(); slot++) {
                    ItemStack stack = inventory.getStackInSlot(slot);
                    if (!stack.is(Items.APPLE)) continue;
                    count += stack.getCount();
                    actualMass += stack.getCount() * RotManager.getRot(stack);
                }
            }
            helper.assertTrue(count == 10 + targetCount + (scenario >= 6 ? 60 : 0)
                    && Math.abs(actualMass - expectedMass) < 1.0E-6,
                    "Quick move must conserve quantity and rot mass, scenario " + scenario);
            helper.assertTrue(menu.getCarried().isEmpty(), "Quick move must not change carried");
        }
    }

    static void forgeWork(ServerPlayer player, Runnable action) throws Exception {
        // Forge exposes no public constructor; this fixture only constructs an actual network context.
        var constructor = NetworkEvent.Context.class.getDeclaredConstructor(
                Connection.class, NetworkDirection.class, int.class);
        constructor.setAccessible(true);
        NetworkEvent.Context context = (NetworkEvent.Context) constructor.newInstance(
                player.connection.connection, NetworkDirection.PLAY_TO_SERVER, 0);
        if (context.getSender() != player) throw new AssertionError("Forge task sender must match its connection");
        context.enqueueWork(action).join();
    }

    private static final class CopyingHandler extends ItemStackHandler {
        int writes;
        CopyingHandler() { super(2); }
        @Override public ItemStack getStackInSlot(int slot) { return super.getStackInSlot(slot).copy(); }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            writes++;
            super.setStackInSlot(slot, stack);
        }
    }

    private static final class TestMenu extends AbstractContainerMenu {
        TestMenu(IItemHandler handler) {
            super(MenuType.GENERIC_9x1, 1);
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                addSlot(new SlotItemHandler(handler, slot, 0, 0));
            }
        }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) { return true; }
    }
}
