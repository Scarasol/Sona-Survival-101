package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.manager.RotManager;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerListener;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;
import net.p3pp3rf1y.sophisticatedbackpacks.api.CapabilityBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.BackpackStorage;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext;
import net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackSettingsContainerMenu;
import net.p3pp3rf1y.sophisticatedbackpacks.util.PlayerInventoryProvider;
import net.p3pp3rf1y.sophisticatedcore.common.gui.HighStackCountSynchronizer;
import net.p3pp3rf1y.sophisticatedcore.network.PacketHandler;
import net.p3pp3rf1y.sophisticatedcore.network.SyncContainerStacksMessage;
import net.p3pp3rf1y.sophisticatedcore.network.SyncSlotStackMessage;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class SophisticatedRotSyncTests {
    private static final String MOD = "sophisticatedbackpacks";
    private static final ResourceLocation CORE_CHANNEL = new ResourceLocation("sophisticatedcore", "channel");
    private static final int BAG = 0, BACKPACK_HOTBAR = 3;
    private static final int FRESH = 35, ROTTEN = 17, FIRST_OUTPUT = 33, SECOND_OUTPUT = 34;

    @GameTest(template = "rot_empty")
    public static void localBackpackClickSync(GameTestHelper helper) throws Exception {
        checkClickSequence(helper, false, 64);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void serializedBackpackClickSync(GameTestHelper helper) throws Exception {
        checkClickSequence(helper, true, 64);
        checkClickSequence(helper, true, 48);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void backpackMetadataOnlySync(GameTestHelper helper) throws Exception {
        Pair pair = new Pair(helper);
        BackpackContainer menu = pair.server.menu;
        int playerSlot = pair.server.slot(FRESH);
        menu.getSlot(BAG).set(apple(12, 2, 14));
        menu.getSlot(playerSlot).set(apple(12, 2, 14));
        menu.setCarried(apple(12, 2, 14));
        pair.connect();

        // Change only one rot field at a time while holding count, item and ordinary NBT fixed.
        RotManager.putRot(menu.getSlot(BAG).getItem(), 73);
        RotManager.putRotSaveTime(menu.getSlot(playerSlot).getItem(), 15);
        RotManager.putRot(menu.getCarried(), 32);
        menu.broadcastChanges();
        Update update = pair.deliver();
        helper.assertTrue(!update.full() && update.slots().size() == 2 && update.carried() == 1
                        && pair.listeners.size() == 2,
                "Rot-only dirty checks failed: packet slots=" + update.slots().keySet()
                        + ", carried packets=" + update.carried() + ", listener slots=" + pair.listeners.keySet());
        for (int slot : List.of(BAG, playerSlot)) {
            ItemStack expected = menu.getSlot(slot).getItem();
            checkStack(helper, update.slots().get(slot), expected, "Decoded rot-only slot " + slot);
            checkStack(helper, pair.listeners.get(slot), expected, "Listener rot-only slot " + slot);
            checkStack(helper, pair.client.menu.getSlot(slot).getItem(), expected, "Replayed rot-only slot " + slot);
        }
        checkStack(helper, pair.client.menu.getCarried(), menu.getCarried(), "Inherited carried update");
        pair.assertIdle(helper);

        RotManager.putMultiplier(menu.getSlot(BAG).getItem(), 2);
        menu.broadcastChanges();
        checkStack(helper, pair.deliver().slots().get(BAG), menu.getSlot(BAG).getItem(), "Multiplier-only slot update");
        pair.assertIdle(helper);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void backpackSettingsMetadataOnlySync(GameTestHelper helper) throws Exception {
        Pair pair = new Pair(helper);
        var menu = settingsMenu(pair.server.player);
        var receiver = settingsMenu(pair.client.player);
        menu.getStorageWrapper().getInventoryHandler().setStackInSlot(BAG, apple(96, 2, 14));
        menu.addSlotListener(pair.listener());
        menu.setSynchronizer(new HighStackCountSynchronizer(pair.server.player));
        helper.assertTrue(pair.deliver(receiver, -1).full(), "Expected settings full snapshot");
        ItemStack live = menu.getSlot(BAG).getItem();
        checkStack(helper, receiver.getSlot(BAG).getItem(), live, "Replayed settings full snapshot");

        pair.listeners.clear();
        RotManager.putRot(live, 64);
        menu.broadcastChanges();
        Update update = pair.deliver(receiver, -1);
        helper.assertTrue(!update.full() && update.slots().size() == 1 && pair.listeners.size() == 1,
                "Rot-only settings update failed: packet slots=" + update.slots().keySet()
                        + ", listener slots=" + pair.listeners.keySet());
        checkStack(helper, update.slots().get(BAG), live, "Decoded settings slot");
        checkStack(helper, pair.listeners.get(BAG), live, "Settings slot listener");
        checkStack(helper, receiver.getSlot(BAG).getItem(), live, "Replayed settings slot");
        pair.listeners.clear();
        menu.broadcastChanges();
        update = pair.deliver(receiver, -1);
        helper.assertTrue(!update.full() && update.slots().isEmpty() && pair.listeners.isEmpty(),
                "Settings idle broadcast must not repeat slot or listener updates");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void backpackMetadataOnlyPersists(GameTestHelper helper) {
        var endpoint = create(helper);
        var handler = endpoint.menu.getStorageWrapper().getInventoryHandler();
        handler.setStackInSlot(BAG, apple(96, 2, 14));
        ItemStack live = handler.getStackInSlot(BAG);
        var notifications = new ArrayList<Integer>();
        handler.addListener(notifications::add);
        RotManager.putRot(live, 67);
        RotManager.putRotSaveTime(live, 18);
        endpoint.menu.getSlot(BAG).setChanged();
        endpoint.menu.getSlot(BAG).setChanged();

        var uuid = endpoint.menu.getStorageWrapper().getContentsUuid().orElseThrow();
        var persisted = BackpackStorage.get().getOrCreateBackpackContents(uuid).getCompound("inventory").copy();
        var reloaded = create(helper).menu.getStorageWrapper().getInventoryHandler();
        reloaded.deserializeNBT(persisted);
        checkStack(helper, reloaded.getStackInSlot(BAG), live, "Reloaded rot-only edit");
        helper.assertTrue(notifications.equals(List.of(BAG)), "Dirty rot must notify once, got " + notifications);
        helper.succeed();
    }

    private static void checkClickSequence(GameTestHelper helper, boolean serialized, int count) throws Exception {
        Pair pair = new Pair(helper);
        long now = helper.getLevel().getGameTime();
        pair.server.player.getInventory().setItem(FRESH, apple(count, 2, now - 2));
        pair.server.player.getInventory().setItem(ROTTEN, apple(count, 98, now - 1));
        pair.connect();
        pair.click(pair.client.slot(FRESH), ClickType.QUICK_MOVE, serialized);
        Update merged = pair.click(pair.client.slot(ROTTEN), ClickType.QUICK_MOVE, serialized);
        ItemStack settled = pair.server.menu.getStorageWrapper().getInventoryHandler().getStackInSlot(BAG);
        helper.assertTrue(settled == pair.server.menu.getSlot(BAG).getItem()
                        && settled.getCount() == 2 * count && Math.abs(RotManager.getRot(settled) - 50) < .01,
                "Expected immediate weighted settlement in live backpack storage");
        ItemStack expectedOutput = settled.copyWithCount(count);
        helper.assertTrue(!merged.full(), "Predicted merge must be corrected without a full refresh");
        checkStack(helper, merged.slots().get(BAG), settled, "Immediate decoded correction");
        checkStack(helper, pair.listeners.get(BAG), settled, "Merge listener");
        checkStack(helper, pair.client.menu.getSlot(BAG).getItem(), settled, "Immediate replayed correction");
        pair.assertIdle(helper);

        int firstCount = Math.min(2 * count, 64), secondCount = 2 * count - firstCount;
        for (int output : List.of(FIRST_OUTPUT, SECOND_OUTPUT)) {
            pair.click(BAG, ClickType.PICKUP, serialized);
            checkStack(helper, pair.client.menu.getCarried(), expectedOutput.copyWithCount(
                    output == FIRST_OUTPUT ? firstCount : secondCount), "Replayed withdrawal");
            pair.click(pair.client.slot(output), ClickType.PICKUP, serialized);
        }
        for (Endpoint endpoint : List.of(pair.server, pair.client)) {
            checkStack(helper, endpoint.player.getInventory().getItem(FIRST_OUTPUT),
                    expectedOutput.copyWithCount(firstCount), "First output");
            checkStack(helper, endpoint.player.getInventory().getItem(SECOND_OUTPUT),
                    expectedOutput.copyWithCount(secondCount), "Second output");
            helper.assertTrue(endpoint.menu.getSlot(BAG).getItem().isEmpty() && endpoint.menu.getCarried().isEmpty(),
                    "Both withdrawals must empty the backpack slot and cursor");
        }
    }

    private static BackpackSettingsContainerMenu settingsMenu(ServerPlayer player) {
        var context = new BackpackContext.Item(PlayerInventoryProvider.MAIN_INVENTORY, BACKPACK_HOTBAR);
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            context.toBuffer(buf);
            var menu = BackpackSettingsContainerMenu.fromBuffer(8, player.getInventory(), buf);
            player.containerMenu = menu;
            return menu;
        } finally {
            buf.release();
        }
    }

    private static Endpoint create(GameTestHelper helper) {
        var level = helper.getLevel();
        List<Packet<?>> packets = new ArrayList<>();
        ServerPlayer player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "backpack-sync"));
        Connection connection = new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { packets.add(packet); }
        };
        new ServerGamePacketListenerImpl(player.server, connection, player);
        player.gameMode.changeGameModeForPlayer(GameType.CREATIVE);
        player.getInventory().selected = 2;
        ItemStack backpack = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation(MOD, "netherite_backpack")));
        player.getInventory().setItem(BACKPACK_HOTBAR, backpack);
        var bag = backpack.getCapability(CapabilityBackpackWrapper.getCapabilityInstance()).orElseThrow(AssertionError::new);
        bag.onInit(level);
        var upgrade = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation(MOD, "stack_upgrade_tier_2")));
        bag.getUpgradeHandler().setStackInSlot(0, upgrade);
        var menu = new BackpackContainer(7, player, new BackpackContext.Item(PlayerInventoryProvider.MAIN_INVENTORY, BACKPACK_HOTBAR));
        player.containerMenu = menu;
        helper.assertTrue(menu.stillValid(player) && menu.getStorageWrapper() == bag
                        && menu.getSlot(BAG).getMaxStackSize(new ItemStack(Items.APPLE)) == 256,
                "Fixture requires the actual held Netherite backpack and Tier 2 stack upgrade");
        return new Endpoint(player, menu, packets);
    }

    private record Endpoint(ServerPlayer player, BackpackContainer menu, List<Packet<?>> packets) {
        int slot(int inventoryIndex) { return menu.findSlot(player.getInventory(), inventoryIndex).orElseThrow(); }
    }

    private record Update(Map<Integer, ItemStack> slots, int carried, boolean full) {}

    private static final class Pair {
        final Endpoint server, client;
        final Map<Integer, ItemStack> listeners = new HashMap<>();

        Pair(GameTestHelper helper) {
            server = create(helper);
            client = create(helper);
        }

        ContainerListener listener() {
            return new ContainerListener() {
                @Override public void slotChanged(AbstractContainerMenu menu, int slot, ItemStack stack) {
                    listeners.put(slot, stack.copy());
                }
                @Override public void dataChanged(AbstractContainerMenu menu, int index, int value) {}
            };
        }

        void connect() throws Exception {
            server.menu.addSlotListener(listener());
            server.menu.setSynchronizer(new HighStackCountSynchronizer(server.player));
            if (!deliver().full()) throw new AssertionError("Expected initial Sophisticated full snapshot");
            listeners.clear();
        }

        Update click(int slot, ClickType type, boolean serialized) throws Exception {
            listeners.clear();
            var menu = client.menu;
            var before = menu.slots.stream().map(s -> s.getItem().copy()).toList();
            menu.clicked(slot, 0, type, client.player);
            var changes = new Int2ObjectOpenHashMap<ItemStack>();
            for (int i = 0; i < before.size(); i++) {
                ItemStack after = menu.getSlot(i).getItem();
                if (!ItemStack.matches(before.get(i), after)) changes.put(i, after.copy());
            }
            var packet = new ServerboundContainerClickPacket(menu.containerId, menu.getStateId(), slot, 0, type,
                    menu.getCarried().copy(), changes);
            if (serialized) {
                var buf = new FriendlyByteBuf(Unpooled.buffer());
                try {
                    packet.write(buf);
                    packet = new ServerboundContainerClickPacket(buf);
                } finally {
                    buf.release();
                }
            }
            server.player.connection.handleContainerClick(packet);
            return deliver();
        }

        void assertIdle(GameTestHelper helper) throws Exception {
            listeners.clear();
            server.menu.broadcastChanges();
            Update idle = deliver();
            helper.assertTrue(idle.slots().isEmpty() && idle.carried() == 0 && !idle.full() && listeners.isEmpty(),
                    "Unchanged broadcast must not repeat item updates or listeners");
        }

        Update deliver() throws Exception {
            return deliver(client.menu, client.slot(BACKPACK_HOTBAR));
        }

        Update deliver(AbstractContainerMenu menu, int backpackSlot) throws Exception {
            Map<Integer, ItemStack> slots = new HashMap<>();
            int cursors = 0;
            boolean full = false;
            for (Packet<?> packet : server.packets) {
                if (packet instanceof ClientboundCustomPayloadPacket payload && payload.getIdentifier().equals(CORE_CHANNEL)) {
                    var buf = new FriendlyByteBuf(payload.getInternalData().duplicate());
                    var types = (Map<?, ?>) field(PacketHandler.INSTANCE, "byId");
                    Object entry = types.get(buf.readVarInt());
                    if (entry == null) continue;
                    Object type = field(entry, "type");
                    if (type == SyncSlotStackMessage.class) {
                        var decoded = SyncSlotStackMessage.decode(buf);
                        if ((int) field(decoded, "windowId") != menu.containerId) continue;
                        int slot = (int) field(decoded, "slotNumber");
                        ItemStack stack = (ItemStack) field(decoded, "stack");
                        if (slots.put(slot, stack.copy()) != null) throw new AssertionError("Duplicate slot packet: " + slot);
                        menu.setItem(slot, (int) field(decoded, "stateId"), stack);
                    } else if (type == SyncContainerStacksMessage.class) {
                        var decoded = SyncContainerStacksMessage.decode(buf);
                        if ((int) field(decoded, "windowId") != menu.containerId) continue;
                        @SuppressWarnings("unchecked")
                        var stacks = (List<ItemStack>) field(decoded, "itemStacks");
                        // The headless receiver owns separate backpack storage; retain its local UUID.
                        if (backpackSlot >= 0) stacks.set(backpackSlot, menu.getSlot(backpackSlot).getItem());
                        menu.initializeContents((int) field(decoded, "stateId"), stacks,
                                (ItemStack) field(decoded, "carriedStack"));
                        full = true;
                    }
                } else if (packet instanceof ClientboundContainerSetSlotPacket slot && slot.getContainerId() == -1) {
                    menu.setCarried(slot.getItem().copy());
                    cursors++;
                }
            }
            server.packets.clear();
            return new Update(slots, cursors, full);
        }
    }

    private static Object field(Object object, String name) throws ReflectiveOperationException {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    private static ItemStack apple(int count, double rot, long time) {
        var stack = new ItemStack(Items.APPLE, count);
        RotManager.putRot(stack, rot);
        RotManager.putRotSaveTime(stack, time);
        return stack;
    }

    private static void checkStack(GameTestHelper helper, ItemStack actual, ItemStack expected, String message) {
        helper.assertTrue(actual != null && RotManager.sameFullStack(actual, expected), message + " expected "
                + describe(expected) + ", got " + (actual == null ? "no stack update" : describe(actual)));
    }

    private static String describe(ItemStack stack) {
        return stack + " rot=" + RotManager.getRot(stack) + " saveTime=" + RotManager.getRotSaveTime(stack);
    }
}
