package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.manager.CreativeRotTransfers;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.network.RotPacket;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.blay09.mods.cookingforblockheads.menu.OvenMenu;
import net.blay09.mods.cookingforblockheads.tile.OvenBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotInventoryLifecycleTests {
    private static final int PROCESSING_SLOT = 7;

    @GameTest(template = "rot_empty")
    public static void rotSetSendsTheNewValueForTheSelectedHotbarSlot(GameTestHelper helper) {
        List<Packet<?>> sent = new ArrayList<>();
        ServerPlayer player = player(helper, sent);
        Inventory inventory = player.getInventory();
        long now = helper.getLevel().getGameTime();
        inventory.setItem(4, chicken(1, 2, now));
        inventory.setItem(5, chicken(1, 2, now));
        inventory.selected = 5;

        player.server.getCommands().performPrefixedCommand(
                player.createCommandSourceStack().withPermission(2), "rot set 90");

        helper.assertTrue(RotManager.getRot(inventory.getItem(4)) == 2
                        && RotManager.getRot(inventory.getItem(5)) == 90,
                "The command must change only the selected stack");
        helper.assertTrue(rotPackets(sent).stream().anyMatch(update -> update.isInventory()
                        && update.getSlotInt() == 5 && update.getRotValue() == 90),
                "The command must send the new rot to the same client inventory slot");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativeHotbarPickupSettlesBeforeSendingTheResult(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        ServerPlayer server = creativePlayer(helper);
        long now = helper.getLevel().getGameTime();
        var menu = new CategoryProbe(local);
        int destination = menu.findSlot(local.getInventory(), 4).orElseThrow();
        int source = menu.findSlot(local.getInventory(), 5).orElseThrow();
        int serverDestination = server.inventoryMenu.findSlot(server.getInventory(), 4).orElseThrow();
        int serverSource = server.inventoryMenu.findSlot(server.getInventory(), 5).orElseThrow();
        local.getInventory().setItem(4, chicken(1, 2, now));
        local.getInventory().setItem(5, chicken(1, 90, now + 1));
        menu.clicked(source, 0, ClickType.PICKUP, local);
        menu.clicked(destination, 0, ClickType.PICKUP, local);
        ItemStack control = local.getInventory().getItem(4);
        helper.assertTrue(control.getCount() == 2 && RotManager.getRot(control) == 2
                        && menu.getCarried().isEmpty(),
                "The unwrapped click must reproduce the unchanged destination rot");

        local.getInventory().setItem(4, chicken(1, 2, now));
        local.getInventory().setItem(5, chicken(1, 90, now + 1));
        server.getInventory().setItem(4, local.getInventory().getItem(4).copy());
        server.getInventory().setItem(5, local.getInventory().getItem(5).copy());

        clickCreativeMenu(menu, source, 0, ClickType.PICKUP, local);
        submitCreativeSlot(server, serverSource, menu.getSlot(source).getItem());
        helper.assertTrue(local.getInventory().getItem(5).isEmpty() && menu.getCarried().getCount() == 1
                        && RotManager.getRot(menu.getCarried()) == 90,
                "Picking up must preserve the command-updated source");
        clickCreativeMenu(menu, destination, 0, ClickType.PICKUP, local);
        ItemStack result = local.getInventory().getItem(4);
        submitCreativeSlot(server, serverDestination, menu.getSlot(destination).getItem());

        helper.assertTrue(result.getCount() == 2 && menu.getCarried().isEmpty(),
                "Vanilla pickup must merge the two chickens");
        helper.assertTrue(RotManager.getRot(result) == 46 && RotManager.getRotSaveTime(result) == now,
                "The creative slot update must carry 2 @ 46; got rot " + RotManager.getRot(result));
        helper.assertTrue(server.getInventory().getItem(5).isEmpty()
                        && RotManager.sameFullStack(server.getInventory().getItem(4), result),
                "The normal creative packet must store the output of the local click");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativeHotbarPickupOnlyAveragesAcceptedItems(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        long now = helper.getLevel().getGameTime();
        for (AbstractContainerMenu menu : List.of(new CategoryProbe(local), local.inventoryMenu)) {
            int index = menu == local.inventoryMenu ? 20 : 4;
            Slot destination = menu.getSlot(menu.findSlot(local.getInventory(), index).orElseThrow());
            Slot empty = menu.getSlot(menu.findSlot(local.getInventory(), index + 1).orElseThrow());
            for (int button = 0; button <= 1; button++) {
                int initial = button == 0 ? 63 : 2;
                destination.set(chicken(initial, 2, now));
                empty.set(ItemStack.EMPTY);
                menu.setCarried(chicken(3, 90, now + 1));
                clickCreativeMenu(menu, destination.index, button, ClickType.PICKUP, local);
                assertStack(helper, destination.getItem(), initial + 1, (initial * 2.0 + 90) / (initial + 1), now);
                assertStack(helper, menu.getCarried(), 2, 90, now + 1);
                clickCreativeMenu(menu, empty.index, 0, ClickType.PICKUP, local);
                assertStack(helper, empty.getItem(), 2, 90, now + 1);
                helper.assertTrue(menu.getCarried().isEmpty(), "Moving to an empty slot should clear the cursor");
            }
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativeInventoryShiftUsesVanillaDestinationsAndBroadcastsSettledStacks(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        ServerPlayer server = creativePlayer(helper);
        var menu = local.inventoryMenu;
        long now = helper.getLevel().getGameTime();
        forwardSlotChanges(local, server);
        menu.getSlot(9).set(chicken(4, 90, now + 3));
        menu.getSlot(36).set(chicken(2, 2, now));
        clickCreativeMenu(menu, 9, 0, ClickType.QUICK_MOVE, local);
        menu.broadcastChanges();
        assertStack(helper, server.inventoryMenu.getSlot(36).getItem(), 6, 364.0 / 6, now);

        menu.getSlot(9).set(chicken(4, 90, now + 3));
        menu.getSlot(36).set(chicken(63, 2, now));
        menu.getSlot(37).set(chicken(62, 20, now + 1));
        menu.getSlot(38).set(ItemStack.EMPTY);
        clickCreativeMenu(menu, 9, 1, ClickType.QUICK_MOVE, local);
        menu.broadcastChanges();
        assertStack(helper, server.inventoryMenu.getSlot(36).getItem(), 64, 216.0 / 64, now);
        assertStack(helper, server.inventoryMenu.getSlot(37).getItem(), 64, 1420.0 / 64, now + 1);
        assertStack(helper, server.inventoryMenu.getSlot(38).getItem(), 1, 90, now + 3);
        helper.assertTrue(menu.getSlot(9).getItem().isEmpty(), "Shift must use up the source before normal broadcast");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativeDragsUseAcceptedCountsAndDoNotAverageCloneFill(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        long now = helper.getLevel().getGameTime();
        for (AbstractContainerMenu menu : List.of(new CategoryProbe(local), local.inventoryMenu)) {
            int base = menu == local.inventoryMenu ? 9 : 45;
            for (int mode = 0; mode <= 2; mode++) {
                menu.getSlot(base).set(chicken(63, 2, now));
                menu.getSlot(base + 1).set(chicken(2, 10, now + 1));
                menu.getSlot(base + 2).set(chicken(64, 30, now + 2));
                menu.setCarried(chicken(6, 90, now + 3));
                drag(local, menu, mode, base, base + 1, base + 2);
                if (mode == 2) {
                    assertStack(helper, menu.getSlot(base).getItem(), 64, 90, now + 3);
                    assertStack(helper, menu.getSlot(base + 1).getItem(), 64, 90, now + 3);
                    continue;
                }
                int accepted = mode == 0 ? 2 : 1;
                assertStack(helper, menu.getSlot(base).getItem(), 64, 216.0 / 64, now);
                assertStack(helper, menu.getSlot(base + 1).getItem(), 2 + accepted,
                        (20.0 + 90 * accepted) / (2 + accepted), now + 1);
                assertStack(helper, menu.getSlot(base + 2).getItem(), 64, 30, now + 2);
                assertStack(helper, menu.getCarried(), 5 - accepted, 90, now + 3);
            }
            menu.getSlot(base).set(chicken(1, 2, now));
            menu.setCarried(chicken(3, 90, now + 3));
            drag(local, menu, 1, base);
            assertStack(helper, menu.getSlot(base).getItem(), 2, 46, now);
            assertStack(helper, menu.getCarried(), 2, 90, now + 3);
        }
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativeDoubleClickCollectsIntoCursorWithoutTouchingCatalog(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        ServerPlayer server = creativePlayer(helper);
        long now = helper.getLevel().getGameTime();
        forwardSlotChanges(local, server);
        CategoryProbe category = new CategoryProbe(local);
        category.getSlot(0).set(chicken(5, 3, now));
        for (AbstractContainerMenu menu : List.of(category, local.inventoryMenu)) {
            int base = menu == local.inventoryMenu ? 9 : 45;
            local.getInventory().clearContent();
            menu.getSlot(base).set(chicken(64, 2, now));
            menu.getSlot(base + 1).set(chicken(2, 20, now + 1));
            menu.getSlot(base + 2).set(ItemStack.EMPTY);
            local.inventoryMenu.broadcastChanges();
            menu.setCarried(chicken(60, 90, now + 3));
            clickCreativeMenu(menu, base + 2, 0, ClickType.PICKUP_ALL, local);
            local.inventoryMenu.broadcastChanges();
            assertStack(helper, menu.getCarried(), 64, 5444.0 / 64, now);
            assertStack(helper, menu.getSlot(base).getItem(), 62, 2, now);
            int serverSlot = menu == category ? 36 : base;
            assertStack(helper, server.inventoryMenu.getSlot(serverSlot).getItem(), 62, 2, now);
            helper.assertTrue(menu.getSlot(base + 1).getItem().isEmpty()
                            && server.inventoryMenu.getSlot(serverSlot + 1).getItem().isEmpty(),
                    "Collection must debit the actual slots and broadcast them");
        }
        assertStack(helper, category.getSlot(0).getItem(), 5, 3, now);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativePickupCanMergeAnOutputIntoTheCursor(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        long now = helper.getLevel().getGameTime();
        var menu = local.inventoryMenu;
        menu.getSlot(0).set(chicken(3, 90, now));
        menu.setCarried(chicken(1, 2, now + 1));
        clickCreativeMenu(menu, 0, 0, ClickType.PICKUP, local);
        assertStack(helper, menu.getCarried(), 4, 68, now);
        helper.assertTrue(menu.getSlot(0).getItem().isEmpty(), "Output must be taken by the vanilla click");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void creativeDeleteSwapAndCloneKeepTheirVanillaSemantics(GameTestHelper helper) {
        ServerPlayer local = creativePlayer(helper);
        long now = helper.getLevel().getGameTime();
        var menu = new CategoryProbe(local);
        menu.getSlot(45).set(chicken(2, 2, now));
        menu.getSlot(46).set(chicken(5, 90, now + 1));
        menu.setCarried(chicken(4, 50, now + 2));
        clickCreativeMenu(menu, 45, 0, ClickType.QUICK_MOVE, local);
        helper.assertTrue(menu.getSlot(45).getItem().isEmpty(), "Shift deletes on category-page hotbars");
        assertStack(helper, menu.getSlot(46).getItem(), 5, 90, now + 1);
        assertStack(helper, menu.getCarried(), 4, 50, now + 2);

        menu.getSlot(45).set(chicken(2, 2, now));
        clickCreativeMenu(menu, 45, 1, ClickType.SWAP, local);
        assertStack(helper, menu.getSlot(45).getItem(), 5, 90, now + 1);
        assertStack(helper, menu.getSlot(46).getItem(), 2, 2, now);
        menu.setCarried(ItemStack.EMPTY);
        clickCreativeMenu(menu, 46, 2, ClickType.CLONE, local);
        assertStack(helper, menu.getCarried(), 64, 2, now);
        assertStack(helper, menu.getSlot(46).getItem(), 2, 2, now);
        menu.setCarried(ItemStack.EMPTY);
        clickCreativeMenu(menu, 46, 0, ClickType.THROW, local);
        assertStack(helper, menu.getSlot(46).getItem(), 1, 2, now);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void normalChestClickOnlyUsesItsServerSettlementEvenInCreative(GameTestHelper helper) {
        ServerPlayer player = player(helper, new ArrayList<>());
        long now = helper.getLevel().getGameTime();
        for (GameType mode : List.of(GameType.SURVIVAL, GameType.CREATIVE)) {
            player.gameMode.changeGameModeForPlayer(mode);
            var container = new SimpleContainer(27);
            var menu = ChestMenu.threeRows(1, player.getInventory(), container);
            player.containerMenu = menu;
            container.setItem(0, chicken(1, 2, now));
            menu.setCarried(chicken(1, 90, now + 1));
            player.connection.handleContainerClick(new ServerboundContainerClickPacket(menu.containerId,
                    menu.getStateId(), 0, 0, ClickType.PICKUP, ItemStack.EMPTY, new Int2ObjectOpenHashMap<>()));
            assertStack(helper, container.getItem(0), 2, 46, now);
            helper.assertTrue(menu.getCarried().isEmpty(), "Chest still uses its normal inventory click");
        }
        helper.succeed();
    }

    private static void assertStack(GameTestHelper helper, ItemStack stack, int count, double rot, long saved) {
        helper.assertTrue(stack.is(Items.COOKED_CHICKEN) && stack.getCount() == count
                        && Math.abs(RotManager.getRot(stack) - rot) < 1e-9 && RotManager.getRotSaveTime(stack) == saved,
                "Expected " + count + " chicken @ " + rot + " at " + saved + "; got "
                        + stack + " @ " + RotManager.getRot(stack) + " at " + RotManager.getRotSaveTime(stack));
    }

    private static void drag(ServerPlayer player, AbstractContainerMenu menu, int mode, int... slots) {
        clickCreativeMenu(menu, -999, AbstractContainerMenu.getQuickcraftMask(0, mode), ClickType.QUICK_CRAFT, player);
        for (int slot : slots) {
            clickCreativeMenu(menu, slot, AbstractContainerMenu.getQuickcraftMask(1, mode), ClickType.QUICK_CRAFT, player);
        }
        clickCreativeMenu(menu, -999, AbstractContainerMenu.getQuickcraftMask(2, mode), ClickType.QUICK_CRAFT, player);
    }

    private static void clickCreativeMenu(AbstractContainerMenu menu, int slot, int button, ClickType type, ServerPlayer player) {
        CreativeRotTransfers.runClick(menu, button, type, player, () -> menu.clicked(slot, button, type, player));
    }

    private static ServerPlayer creativePlayer(GameTestHelper helper) {
        ServerPlayer result = player(helper, new ArrayList<>());
        result.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
        return result;
    }

    private static void submitCreativeSlot(ServerPlayer server, int slot, ItemStack stack) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new ServerboundSetCreativeModeSlotPacket(slot, stack).write(buf);
            server.connection.handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket(buf));
        } finally {
            buf.release();
        }
    }

    private static void forwardSlotChanges(ServerPlayer local, ServerPlayer server) {
        local.inventoryMenu.addSlotListener(new ContainerListener() {
            @Override
            public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
                submitCreativeSlot(server, slot, stack);
            }

            @Override
            public void dataChanged(AbstractContainerMenu menu, int index, int value) {
            }
        });
    }

    // The dedicated test process cannot load the client-only ItemPickerMenu.
    private static final class CategoryProbe extends AbstractContainerMenu {
        private final SimpleContainer catalog = new SimpleContainer(45);
        private final AbstractContainerMenu inventoryMenu;

        CategoryProbe(ServerPlayer player) {
            super(MenuType.GENERIC_9x6, 0);
            inventoryMenu = player.inventoryMenu;
            for (int i = 0; i < 45; i++) addSlot(new Slot(catalog, i, 0, 0));
            for (int i = 0; i < 9; i++) addSlot(new Slot(player.getInventory(), i, 0, 0));
        }

        @Override
        public boolean stillValid(Player player) {
            return true;
        }

        @Override
        public ItemStack quickMoveStack(Player player, int slot) {
            if (slot >= 45 && slot < slots.size()) getSlot(slot).setByPlayer(ItemStack.EMPTY);
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canTakeItemForPickAll(ItemStack carried, Slot slot) {
            return slot.container != catalog;
        }

        @Override
        public boolean canDragTo(Slot slot) {
            return slot.container != catalog;
        }

        @Override
        public ItemStack getCarried() {
            return inventoryMenu.getCarried();
        }

        @Override
        public void setCarried(ItemStack stack) {
            inventoryMenu.setCarried(stack);
        }
    }

    private static ItemStack chicken(int count, double rot, long time) {
        ItemStack stack = new ItemStack(Items.COOKED_CHICKEN, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, time);
        return stack;
    }

    @GameTest(template = "rot_empty")
    public static void offhandInventoryTickSynchronizesItsActualSlot(GameTestHelper helper) {
        List<Packet<?>> sent = new ArrayList<>();
        Inventory inventory = player(helper, sent).getInventory();
        int offhand = inventory.items.size() + inventory.armor.size();
        long now = helper.getLevel().getGameTime();
        inventory.setItem(0, beef(7, 11, now));
        inventory.setItem(offhand, beef(3, 20, now - 1));

        inventory.tick();

        ItemStack hotbar = inventory.getItem(0);
        ItemStack held = inventory.getItem(offhand);
        helper.assertTrue(hotbar.getCount() == 7 && RotManager.getRot(hotbar) == 11,
                "Ticking the offhand must not alter the hotbar sentinel");
        helper.assertTrue(held.is(Items.BEEF) && held.getCount() == 3 && RotManager.getRot(held) > 20,
                "Actual inventory tick must advance offhand rot");
        List<RotPacket> updates = rotPackets(sent);
        helper.assertTrue(updates.stream().noneMatch(update -> update.isInventory() && update.getSlotInt() == 0),
                "Offhand rot must not send an update addressed to hotbar index zero");
        helper.assertTrue(updates.stream().anyMatch(update -> update.isInventory() && update.getSlotInt() == offhand
                        && update.getRotValue() == RotManager.getRot(held))
                        || hasSlotUpdate(sent, -2, offhand, held),
                "Offhand rot must synchronize in the same inventory slot that advanced on the server");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void offhandInventoryTickReplacesOnlySpoiledOffhand(GameTestHelper helper) {
        List<Packet<?>> sent = new ArrayList<>();
        ServerPlayer player = player(helper, sent);
        Inventory inventory = player.getInventory();
        int offhand = inventory.items.size() + inventory.armor.size();
        long now = helper.getLevel().getGameTime();
        ItemStack sentinel = beef(7, 11, now);
        inventory.setItem(0, sentinel);
        inventory.setItem(offhand, beef(3, 100, now));
        player.initInventoryMenu();
        sent.clear();

        inventory.tick();
        player.inventoryMenu.broadcastChanges();

        helper.assertTrue(inventory.getItem(0) == sentinel && sentinel.getCount() == 7
                        && RotManager.getRot(sentinel) == 11,
                "Spoiling the offhand must not replace the hotbar sentinel");
        ItemStack replacement = inventory.getItem(offhand);
        helper.assertTrue(replacement.is(Items.ROTTEN_FLESH) && replacement.getCount() == 3,
                "Actual inventory tick must replace the offhand with its configured decay product");
        helper.assertTrue(hasSlotUpdate(sent, -2, offhand, replacement)
                        || hasSlotUpdate(sent, player.inventoryMenu.containerId, 45, replacement),
                "The replacement must synchronize to the offhand");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void clientCloseSettlesChestWithoutSendingClosedMenuSlots(GameTestHelper helper) {
        List<Packet<?>> sent = new ArrayList<>();
        ServerPlayer player = player(helper, sent);
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, Blocks.CHEST);
        ChestBlockEntity chest = (ChestBlockEntity) helper.getBlockEntity(pos);
        int id = player.openMenu(chest).orElseThrow();
        long now = helper.getLevel().getGameTime();
        chest.setItem(26, beef(3, 20, now - 1));
        sent.clear();

        player.connection.handleContainerClose(new ServerboundContainerClosePacket(id));

        helper.assertTrue(player.containerMenu == player.inventoryMenu, "The actual close packet leaves the inventory menu active");
        helper.assertTrue(RotManager.getRot(chest.getItem(26)) > 20
                        && RotManager.getRotSaveTime(chest.getItem(26)) == now,
                "Closing a menu must still settle the server-side inventory");
        helper.assertTrue(rotPackets(sent).stream().noneMatch(update -> !update.isInventory()),
                "Close must not send a Sona rot update for a slot in the old menu");
        helper.assertTrue(sent.stream().noneMatch(packet ->
                        packet instanceof ClientboundContainerSetSlotPacket slot && slot.getContainerId() == id
                                || packet instanceof ClientboundContainerSetContentPacket all && all.getContainerId() == id),
                "Close must not send vanilla slot contents to the discarded menu either");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void openingOvenKeepsProgressAndSynchronizesSettledStack(GameTestHelper helper) {
        List<Packet<?>> sent = new ArrayList<>();
        ServerPlayer player = player(helper, sent);
        OvenBlockEntity oven = oven(helper);
        Container storage = oven.getInternalContainer();
        long now = helper.getLevel().getGameTime();
        ItemStack processing = beef(1, 20, now - 1);
        storage.setItem(PROCESSING_SLOT, processing);
        oven.getContainerData().set(2, 73);

        int id = player.openMenu(oven).orElseThrow();
        helper.assertTrue(player.containerMenu instanceof OvenMenu, "The actual oven menu is active");
        player.containerMenu.broadcastChanges();

        checkProcessing(helper, oven, processing, 73, now);
        helper.assertTrue(hasSlotUpdate(sent, id, PROCESSING_SLOT, processing)
                        || sent.stream().anyMatch(packet -> packet instanceof ClientboundContainerSetContentPacket all
                        && all.getContainerId() == id
                        && RotManager.sameFullStack(all.getItems().get(PROCESSING_SLOT), processing)),
                "Opening and broadcasting the active oven menu must sync both rot and its time baseline");
        int stackUpdate = packetIndex(sent, packet -> packet instanceof ClientboundContainerSetSlotPacket slot
                && slot.getContainerId() == id && slot.getSlot() == PROCESSING_SLOT);
        int progressUpdate = packetIndex(sent, stackUpdate + 1,
                packet -> packet instanceof ClientboundContainerSetDataPacket data
                        && data.getContainerId() == id && data.getId() == 2 && data.getValue() == 73);
        helper.assertTrue(stackUpdate >= 0 && progressUpdate > stackUpdate,
                "Settled stack sync must be followed by restoring the real oven cook-time data");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void closingOvenKeepsProgressAndPersistsSettledStack(GameTestHelper helper) {
        ServerPlayer player = player(helper, new ArrayList<>());
        OvenBlockEntity oven = oven(helper);
        int id = player.openMenu(oven).orElseThrow();
        Container storage = oven.getInternalContainer();
        long now = helper.getLevel().getGameTime();
        ItemStack processing = beef(1, 20, now - 1);
        storage.setItem(PROCESSING_SLOT, processing);
        oven.getContainerData().set(2, 73);

        player.connection.handleContainerClose(new ServerboundContainerClosePacket(id));

        checkProcessing(helper, oven, processing, 73, now);
        var saved = oven.saveWithoutMetadata();
        storage.clearContent();
        oven.load(saved);
        helper.assertTrue(oven.getContainerData().get(2) == 73
                        && RotManager.sameFullStack(storage.getItem(PROCESSING_SLOT), processing),
                "The actual oven save must preserve both the cooking progress and the settled rot tag");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void openingOvenReplacesSpoiledProcessingStack(GameTestHelper helper) {
        ServerPlayer player = player(helper, new ArrayList<>());
        OvenBlockEntity oven = oven(helper);
        Container storage = oven.getInternalContainer();
        storage.setItem(PROCESSING_SLOT, beef(1, 100, helper.getLevel().getGameTime()));
        oven.getContainerData().set(2, 73);

        player.openMenu(oven).orElseThrow();

        helper.assertTrue(storage.getItem(PROCESSING_SLOT).is(Items.ROTTEN_FLESH)
                        && oven.getContainerData().get(2) == 0,
                "An actual replacement must still invoke the oven setter and restart processing");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void copiedContainerGetterStillUsesItsSetter(GameTestHelper helper) {
        class CopyingContainer extends SimpleContainer {
            int writes;
            CopyingContainer() { super(1); }
            @Override public ItemStack getItem(int slot) { return super.getItem(slot).copy(); }
            @Override public void setItem(int slot, ItemStack stack) {
                writes++;
                super.setItem(slot, stack);
            }
        }
        ServerPlayer player = player(helper, new ArrayList<>());
        CopyingContainer container = new CopyingContainer();
        ItemStack stored = beef(1, 20, helper.getLevel().getGameTime() - 1);
        container.setItem(0, stored);
        container.writes = 0;
        RotManager.rotInContainer(player, List.of(new net.minecraft.world.inventory.Slot(container, 0, 0, 0)),
                1, helper.getLevel().getGameTime(), 1);
        helper.assertTrue(container.writes == 1, "A copied getter must use the real container setter exactly once");
        helper.assertTrue(RotManager.getRot(container.getItem(0)) > 20,
                "The copied-getter fallback must persist the rot tag through its setter");
        helper.succeed();
    }

    private static void checkProcessing(GameTestHelper helper, OvenBlockEntity oven,
                                        ItemStack processing, int progress, long now) {
        helper.assertTrue(oven.getContainerData().get(2) == progress,
                "Settling only metadata must not reset the oven's actual processing timer");
        ItemStack settled = oven.getInternalContainer().getItem(PROCESSING_SLOT);
        helper.assertTrue(settled == processing && RotManager.getRot(settled) > 20
                        && RotManager.getRotSaveTime(settled) == now,
                "The actual stored processing stack must retain its identity and advance rot and save time");
    }

    private static ItemStack beef(int count, double rot, long saved) {
        ItemStack stack = new ItemStack(Items.BEEF, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, saved);
        RotManager.putMultiplier(stack, 10000);
        return stack;
    }

    private static OvenBlockEntity oven(GameTestHelper helper) {
        var block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation("cookingforblockheads", "oven"));
        helper.assertTrue(block != null && block != Blocks.AIR, "The real kitchen mod must be installed");
        BlockPos pos = new BlockPos(1, 1, 1);
        helper.setBlock(pos, block);
        return (OvenBlockEntity) helper.getBlockEntity(pos);
    }

    private static ServerPlayer player(GameTestHelper helper, List<Packet<?>> sent) {
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "rot-lifecycle"));
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override
            public void send(Packet<?> packet, PacketSendListener listener) {
                sent.add(packet);
            }
        };
        new ServerGamePacketListenerImpl(player.server, connection, player);
        var pos = helper.absolutePos(new BlockPos(1, 1, 1));
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        return player;
    }

    private static List<RotPacket> rotPackets(List<Packet<?>> sent) {
        List<RotPacket> updates = new ArrayList<>();
        for (Packet<?> packet : sent) {
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.getIdentifier().equals(new ResourceLocation("sona", "sona"))) {
                FriendlyByteBuf data = new FriendlyByteBuf(payload.getInternalData().duplicate());
                if (data.readVarInt() == 0) updates.add(RotPacket.decode(data));
            }
        }
        return updates;
    }

    private static boolean hasSlotUpdate(List<Packet<?>> sent, int menu, int slot, ItemStack expected) {
        return sent.stream().anyMatch(packet -> packet instanceof ClientboundContainerSetSlotPacket update
                && update.getContainerId() == menu && update.getSlot() == slot
                && RotManager.sameFullStack(update.getItem(), expected));
    }

    private static int packetIndex(List<Packet<?>> sent, java.util.function.Predicate<Packet<?>> predicate) {
        return packetIndex(sent, 0, predicate);
    }

    private static int packetIndex(List<Packet<?>> sent, int from,
                                   java.util.function.Predicate<Packet<?>> predicate) {
        for (int index = Math.max(from, 0); index < sent.size(); index++) {
            if (predicate.test(sent.get(index))) return index;
        }
        return -1;
    }
}
