package com.scarasol.sona.rot;

import com.mojang.authlib.GameProfile;
import com.scarasol.sona.manager.RotItemHandlerWrapper;
import com.scarasol.sona.manager.RotHandlerObservation;
import com.scarasol.sona.manager.RotManager;
import com.scarasol.sona.manager.RotTransactions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.CombinedInvWrapper;
import net.minecraftforge.items.wrapper.RangedWrapper;
import org.violetmoon.quark.addons.oddities.block.be.CrateBlockEntity;
import org.violetmoon.quark.addons.oddities.capability.CrateItemHandler;
import org.violetmoon.quark.addons.oddities.inventory.slot.CachedItemHandlerSlot;
import org.violetmoon.quark.addons.oddities.module.BackpackModule;
import org.violetmoon.quark.base.handler.ProxiedItemStackHandler;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class RotItemCapabilityTests {
    @GameTest(template = "rot_empty")
    public static void blockWrapperCacheStaysLazyBoundedAndInvalidatesOldConsumers(GameTestHelper helper) throws Exception {
        RotItemHandlerWrapper.Cache cache = new RotItemHandlerWrapper.Cache();
        ItemStackHandler handler = new ItemStackHandler(2);
        AtomicInteger resolutions = new AtomicInteger();
        LazyOptional<IItemHandler> original = LazyOptional.of(() -> {
            resolutions.incrementAndGet();
            return handler;
        });
        LazyOptional<IItemHandler> first = cache.wrap(ForgeCapabilities.ITEM_HANDLER, original);
        helper.assertTrue(resolutions.get() == 0, "Capability wrapping must not resolve the provider eagerly");
        IItemHandler observed = first.orElseThrow(AssertionError::new);
        helper.assertTrue(resolutions.get() == 1 && observed instanceof IItemHandlerModifiable,
                "Resolve once and preserve modifiability");
        LazyOptional<IItemHandler> latest = null;
        for (int i = 0; i < 1000; i++) {
            latest = cache.wrap(ForgeCapabilities.ITEM_HANDLER, LazyOptional.of(() -> handler));
            helper.assertTrue(latest.orElseThrow(AssertionError::new) == observed,
                    "Fresh optionals for one delegate must reuse its wrapper");
        }
        for (String name : List.of("wrappers", "handlers")) {
            var field = RotItemHandlerWrapper.Cache.class.getDeclaredField(name);
            field.setAccessible(true);
            helper.assertTrue(((Map<?, ?>) field.get(cache)).size() <= 16, "Capability cache must remain bounded");
        }
        original.invalidate();
        helper.assertTrue(!first.isPresent(), "Evicted original optional must still invalidate its own consumer");
        helper.assertTrue(latest.isPresent(), "Another optional for the same handler keeps its own lifetime");
        helper.assertTrue(cache.wrap(ForgeCapabilities.ITEM_HANDLER, LazyOptional.empty()) == LazyOptional.<IItemHandler>empty(),
                "Absent capability remains the shared empty optional");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void itemCapabilityPreservesConcreteHandlerAndProviderLifetime(GameTestHelper helper) {
        ConcreteItemHandler original = new ConcreteItemHandler();
        AtomicInteger resolutions = new AtomicInteger();
        LazyOptional<IItemHandler> provided = LazyOptional.of(() -> {
            resolutions.incrementAndGet();
            return original;
        });
        ItemStack owner = attachedItem(Items.BLAZE_ROD, ignored -> provided);
        LazyOptional<IItemHandler> queried = owner.getCapability(ForgeCapabilities.ITEM_HANDLER);
        helper.assertTrue(queried.isPresent() && resolutions.get() == 0,
                "An item query must not resolve even an already observed class");
        helper.assertTrue(!RotHandlerObservation.registered(original), "Query is not an eager registration");
        helper.assertTrue(queried == owner.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.SOUTH),
                "Queries that return the same provider optional must reuse one view");
        helper.assertTrue(queried == provided, "Provider optional identity must be preserved");
        ConcreteItemHandler handler = (ConcreteItemHandler) queried.orElseThrow(
                () -> new AssertionError("Forge did not attach the concrete handler fixture"));
        helper.assertTrue(handler == original && resolutions.get() == 1,
                "Observed handlers keep their original concrete object and resolve once");
        helper.assertTrue(RotHandlerObservation.registered(original), "Resolution registers original identity");
        handler.setStackInSlot(0, food(helper, 10, 80));
        helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), true).isEmpty(),
                "Simulated insert reports acceptance");
        check(helper, handler.extractItem(0, 4, true), 4, 80);
        check(helper, handler.getStackInSlot(0), 10, 80);
        helper.assertTrue(handler.insertItem(food(helper, 2, 20)).isEmpty(),
                "A concrete consumer can perform a real insert");
        check(helper, handler.getStackInSlot(0), 12, 70);
        check(helper, handler.extractItem(4), 4, 70);
        check(helper, handler.getStackInSlot(0), 8, 70);
        AtomicInteger invalidations = new AtomicInteger();
        queried.addListener(ignored -> invalidations.incrementAndGet());
        provided.invalidate();
        helper.assertTrue(invalidations.get() == 1 && !queried.isPresent()
                && !owner.getCapability(ForgeCapabilities.ITEM_HANDLER).isPresent(),
                "Invalidating the provider must invalidate the previously queried optional");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void customItemHandlerIsLazyAndPersistsTheWeightedInsert(GameTestHelper helper) {
        CustomHandler original = new CustomHandler();
        LazyOptional<IItemHandler> provided = LazyOptional.of(() -> original);
        LazyOptional<IItemHandler> alias = LazyOptional.of(() -> original);
        AtomicInteger unresolvedReads = new AtomicInteger();
        LazyOptional<IItemHandler> unresolved = LazyOptional.of(() -> {
            unresolvedReads.incrementAndGet();
            return new CustomHandler();
        });
        ItemStack owner = attachedItem(Items.BONE, side -> side == Direction.SOUTH ? alias
                : side == Direction.EAST ? unresolved : provided);
        var queried = owner.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH);
        var unconsumed = owner.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.EAST);
        AtomicInteger invalidations = new AtomicInteger();
        unconsumed.addListener(ignored -> invalidations.incrementAndGet());
        unresolved.invalidate();
        helper.assertTrue(invalidations.get() == 1 && !unconsumed.isPresent() && unresolvedReads.get() == 0,
                "Invalidation must propagate even before resolution and must not call the supplier");

        IItemHandlerModifiable handler = capability(owner, Direction.NORTH);
        helper.assertTrue(handler == original && queried == provided
                        && capability(owner, Direction.SOUTH) == handler,
                "Concrete implementation must remain the original handler across sided opt-ins");
        handler.setStackInSlot(0, food(helper, 10, 80));
        ItemStack before = original.getStackInSlot(0);
        helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), true).isEmpty(),
                "The custom handler retains its simulated acceptance semantics");
        check(helper, handler.extractItem(0, 3, true), 3, 80);
        helper.assertTrue(RotManager.sameFullStack(before, original.getStackInSlot(0)),
                "Simulation must not change count or stored rot/time");
        original.writes = 0;
        try {
            handler.insertItem(0, food(helper, 3, 20), false);
            helper.fail("Expected handler's native exception");
        } catch (IllegalArgumentException expected) {
            helper.assertTrue("fixture failure".equals(expected.getMessage()), "Original exception propagated");
        }
        helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Real direct insert accepts food");
        check(helper, original.getStackInSlot(0), 12, 70);
        helper.assertTrue(original.writes == 1, "Generic wrapper must persist exactly one correction");
        check(helper, handler.extractItem(0, 4, false), 4, 70);
        check(helper, original.getStackInSlot(0), 8, 70);

        queried.invalidate();
        var refreshed = owner.getCapability(ForgeCapabilities.ITEM_HANDLER, Direction.NORTH);
        helper.assertTrue(!provided.isPresent() && !refreshed.isPresent(),
                "Queries return the provider's optional itself");
        provided.invalidate();
        helper.assertTrue(!refreshed.isPresent() && alias.isPresent()
                        && capability(owner, Direction.SOUTH) == handler,
                "Invalidation of one option must not invalidate other sided options even for the same handler");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void itemIdentityGateDoesNotEnrollEqualUnregisteredInstances(GameTestHelper helper) {
        CustomHandler registered = new CustomHandler();
        CustomHandler unregistered = new CustomHandler();
        helper.assertTrue(registered.equals(unregistered) && registered != unregistered,
                "Fixture equality must not imply object identity");
        LazyOptional<IItemHandler> provided = LazyOptional.of(() -> registered);
        helper.assertTrue(provided.orElseThrow(AssertionError::new) == registered
                && !RotHandlerObservation.registered(registered), "Non-item resolution alone is not registration");
        ItemStack owner = attachedItem(Items.BRICK, ignored -> provided);
        helper.assertTrue(RotHandlerObservation.registered(registered)
                        && !RotHandlerObservation.registered(unregistered),
                "Item query marks an already-resolved optional, never an equal distinct instance");
        registered.setStackInSlot(0, food(helper, 10, 80));
        unregistered.setStackInSlot(0, food(helper, 10, 80));
        try {
            registered.insertItem(0, food(helper, 3, 20), false);
            helper.fail("Expected native exception");
        } catch (IllegalArgumentException expected) {
            helper.assertTrue("fixture failure".equals(expected.getMessage()), "Original exception escaped");
        }
        for (Runnable invalid : List.<Runnable>of(() -> registered.getStackInSlot(-1),
                () -> registered.setStackInSlot(-1, ItemStack.EMPTY),
                () -> registered.extractItem(-1, 1, false))) {
            try {
                invalid.run();
                helper.fail("Expected native slot exception");
            } catch (IllegalArgumentException expected) {
                helper.assertTrue("fixture slot".equals(expected.getMessage()), "Native read/write/extract exception escaped");
            }
        }
        helper.assertTrue(unregistered.insertItem(0, food(helper, 2, 20), false).isEmpty(),
                "Unregistered direct operation keeps native semantics after registered failure");
        check(helper, unregistered.getStackInSlot(0), 12, 80);
        helper.assertTrue(registered.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Registered insert succeeds");
        check(helper, capability(owner, null).getStackInSlot(0), 12, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void registeredOuterObservesNestedUnregisteredDelegateOnlyDuringInvocation(GameTestHelper helper) {
        CustomHandler child = new CustomHandler();
        IItemHandlerModifiable outer = new CombinedInvWrapper(new RangedWrapper(child, 0, 1));
        child.setStackInSlot(0, food(helper, 10, 80));
        ItemStack owner = attachedItem(Items.CLAY_BALL, ignored -> LazyOptional.of(() -> outer));
        helper.assertTrue(capability(owner, null) == outer && RotHandlerObservation.registered(outer)
                && !RotHandlerObservation.registered(child), "Only resolved outer instance is registered");
        helper.assertTrue(outer.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Nested direct insert accepts");
        check(helper, child.getStackInSlot(0), 12, 70);
        helper.assertTrue(!RotHandlerObservation.registered(child), "Nested delegate is not permanently enrolled");
        helper.assertTrue(child.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Unrelated direct call accepts");
        check(helper, child.getStackInSlot(0), 14, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void overridingOneInventoryMethodRequiresGenericObservation(GameTestHelper helper) {
        OverriddenHandler original = new OverriddenHandler();
        ItemStack owner = attachedItem(Items.BOWL, ignored -> LazyOptional.of(() -> original));
        IItemHandlerModifiable handler = capability(owner, null);
        helper.assertTrue(handler == original,
                "Overriding the exact insertion signature must preserve concrete subclass identity");
        handler.setStackInSlot(0, food(helper, 10, 80));
        helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Overridden insert accepts food");
        check(helper, original.getStackInSlot(0), 12, 70);
        check(helper, handler.extractItem(0, 4, false), 4, 70);
        check(helper, original.getStackInSlot(0), 8, 70);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void genericCapabilityAndNestedForgeDelegatesCorrectOnce(GameTestHelper helper) {
        TrackingHandler inner = new TrackingHandler();
        IItemHandlerModifiable outer = new CombinedInvWrapper(new RangedWrapper(inner, 0, 1));
        ItemStack owner = attachedItem(Items.FLINT, ignored -> LazyOptional.of(() -> outer));
        IItemHandlerModifiable first = capability(owner, null);
        helper.assertTrue(first == outer,
                "Forwarding classes retain original identity");
        ItemStack other = attachedItem(Items.STRING, ignored -> LazyOptional.of(() -> first));
        IItemHandlerModifiable second = capability(other, null);
        helper.assertTrue(first == second, "Re-exposing an observed capability must not stack another generic wrapper");
        inner.setStackInSlot(0, food(helper, 10, 80));
        inner.changes = 0;
        helper.assertTrue(ItemHandlerHelper.insertItem(second, food(helper, 2, 20), false).isEmpty(),
                "Forge helper through nested handlers accepts food");
        check(helper, inner.getStackInSlot(0), 12, 70);
        helper.assertTrue(inner.changes == 2, "One native mutation and one correction, despite nested proxies");
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void realQuarkCapabilityRetainsNativeSemanticsAndStableHandling(GameTestHelper helper) {
        ItemStack backpack = new ItemStack(BackpackModule.backpack);
        IItemHandlerModifiable handler = capability(backpack, null);
        helper.assertTrue(handler instanceof ProxiedItemStackHandler, "Quark retains original concrete type");
        handler.setStackInSlot(0, food(helper, 10, 80));
        ItemStack before = handler.getStackInSlot(0);
        for (int i = 0; i < 1000; i++) {
            helper.assertTrue(capability(backpack, null) == handler, "Fresh provider options reuse the same handler view");
        }
        helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), true).isEmpty(), "Simulation reports acceptance");
        ItemStack extracted = handler.extractItem(0, 4, true);
        helper.assertTrue(extracted.getCount() == 4 && RotManager.getRot(extracted) == 80,
                "Simulation reports original source");
        helper.assertTrue(RotManager.sameFullStack(before, handler.getStackInSlot(0)),
                "Both simulations preserve quantity, rot and time");
        helper.assertTrue(handler.insertItem(0, food(helper, 2, 20), false).isEmpty(), "Native insertion accepts food");
        check(helper, new ProxiedItemStackHandler(backpack, 27).getStackInSlot(0), 2, 20);
        helper.assertTrue(handler.insertItem(0, food(helper, 10, 80), false).isEmpty(), "Larger replacement accepted");
        check(helper, new ProxiedItemStackHandler(backpack, 27).getStackInSlot(0), 10, 80);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void separateSidedNbtPartitionsRemainSeparateThroughPublicCapabilities(GameTestHelper helper) {
        ItemStack backing = partitionedItem();
        IItemHandlerModifiable first = capability(backing, Direction.NORTH);
        IItemHandlerModifiable second = capability(backing, Direction.SOUTH);
        helper.assertTrue(first != second, "Sided fixture exposes two distinct underlying partitions");
        first.setStackInSlot(0, food(helper, 10, 80));
        second.setStackInSlot(0, food(helper, 10, 80));
        check(helper, new ProxiedItemStackHandler(backing, "First", 2).getStackInSlot(0), 10, 80);
        check(helper, new ProxiedItemStackHandler(backing, "Second", 2).getStackInSlot(0), 10, 80);
        ServerPlayer player = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "rot-partitions"));
        CachedMenu firstMenu = new CachedMenu(first);
        CachedMenu secondMenu = new CachedMenu(second);
        firstMenu.setCarried(food(helper, 2, 20));
        secondMenu.setCarried(food(helper, 2, 60));
        RotTransactions.runMenu(player, firstMenu, () -> {
            click(firstMenu, player);
            RotTransactions.runMenu(player, secondMenu, () -> click(secondMenu, player));
        });
        check(helper, new ProxiedItemStackHandler(backing, "First", 2).getStackInSlot(0), 12, 70);
        check(helper, new ProxiedItemStackHandler(backing, "Second", 2).getStackInSlot(0), 12, 920.0 / 12);
        helper.succeed();
    }

    @GameTest(template = "rot_empty")
    public static void quarkBlockCapabilityKeepsItsConcreteType(GameTestHelper helper) {
        CrateBlockEntity crate = new CrateBlockEntity(BlockPos.ZERO, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
        IItemHandler handler = crate.getCapability(ForgeCapabilities.ITEM_HANDLER).orElseThrow(AssertionError::new);
        helper.assertTrue(handler instanceof CrateItemHandler, "Block capability keeps its concrete original type");
        helper.assertTrue(crate.itemHandler() == handler, "Original crate accessor keeps returning its real storage");
        helper.succeed();
    }

    private static ItemStack attachedItem(Item item, Function<Direction, LazyOptional<IItemHandler>> lookup) {
        Consumer<AttachCapabilitiesEvent<ItemStack>> listener = event -> {
            if (!event.getObject().is(item)) return;
            event.addCapability(new ResourceLocation("sona", "rot_handler_fixture"), new ICapabilityProvider() {
                @Override
                public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
                    if (capability != ForgeCapabilities.ITEM_HANDLER) return LazyOptional.empty();
                    return lookup.apply(side).cast();
                }
            });
        };
        MinecraftForge.EVENT_BUS.addGenericListener(ItemStack.class, listener);
        try {
            ItemStack stack = new ItemStack(item);
            stack.getCapability(ForgeCapabilities.ITEM_HANDLER);
            return stack;
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
        }
    }

    private static ItemStack partitionedItem() {
        Consumer<AttachCapabilitiesEvent<ItemStack>> listener = event -> {
            if (!event.getObject().is(Items.STICK)) return;
            ProxiedItemStackHandler first = new ProxiedItemStackHandler(event.getObject(), "First", 2);
            ProxiedItemStackHandler second = new ProxiedItemStackHandler(event.getObject(), "Second", 2);
            event.addCapability(new ResourceLocation("sona", "rot_partition_fixture"), new ICapabilityProvider() {
                @Override
                public <T> LazyOptional<T> getCapability(Capability<T> capability, Direction side) {
                    return ForgeCapabilities.ITEM_HANDLER.orEmpty(capability,
                            LazyOptional.of(() -> side == Direction.SOUTH ? second : first));
                }
            });
        };
        MinecraftForge.EVENT_BUS.addGenericListener(ItemStack.class, listener);
        try {
            ItemStack stack = new ItemStack(Items.STICK);
            capability(stack, Direction.NORTH);
            return stack;
        } finally {
            MinecraftForge.EVENT_BUS.unregister(listener);
        }
    }

    private static IItemHandlerModifiable capability(ItemStack stack, Direction side) {
        return (IItemHandlerModifiable) stack.getCapability(ForgeCapabilities.ITEM_HANDLER, side)
                .orElseThrow(AssertionError::new);
    }

    private static void click(CachedMenu menu, ServerPlayer player) {
        CachedItemHandlerSlot.cache(menu);
        menu.clicked(0, 0, ClickType.PICKUP, player);
        CachedItemHandlerSlot.applyCache(menu);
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

    private static final class ConcreteItemHandler extends ItemStackHandler {
        ConcreteItemHandler() {
            super(1);
        }

        ItemStack insertItem(ItemStack stack) {
            return insertItem(0, stack, false);
        }

        ItemStack extractItem(int amount) {
            return extractItem(0, amount, false);
        }
    }

    private static final class OverriddenHandler extends ItemStackHandler {
        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            ItemStack current = getStackInSlot(slot);
            if (!simulate) setStackInSlot(slot, current.copyWithCount(current.getCount() + stack.getCount()));
            return ItemStack.EMPTY;
        }
    }

    private static final class TrackingHandler extends ItemStackHandler {
        int changes;

        @Override
        protected void onContentsChanged(int slot) {
            changes++;
        }
    }

    private static final class CustomHandler implements IItemHandlerModifiable {
        private net.minecraft.nbt.CompoundTag stored = new net.minecraft.nbt.CompoundTag();
        int writes;

        @Override public boolean equals(Object other) { return other instanceof CustomHandler; }
        @Override public int hashCode() { return 1; }

        @Override public int getSlots() { return 1; }
        @Override public ItemStack getStackInSlot(int slot) {
            if (slot != 0) throw new IllegalArgumentException("fixture slot");
            return ItemStack.of(stored);
        }
        @Override public int getSlotLimit(int slot) { return 64; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return true; }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            if (slot != 0) throw new IllegalArgumentException("fixture slot");
            stored = stack.save(new net.minecraft.nbt.CompoundTag());
            writes++;
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (stack.getCount() == 3) throw new IllegalArgumentException("fixture failure");
            ItemStack current = ItemStack.of(stored);
            if (!current.isEmpty() && !RotManager.sameGroup(current, stack)) return stack;
            int accepted = Math.min(stack.getCount(), getSlotLimit(slot) - current.getCount());
            if (accepted > 0 && !simulate) {
                stored = (current.isEmpty() ? stack : current).copyWithCount(current.getCount() + accepted)
                        .save(new net.minecraft.nbt.CompoundTag());
            }
            return stack.copyWithCount(stack.getCount() - accepted);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (slot != 0) throw new IllegalArgumentException("fixture slot");
            ItemStack current = ItemStack.of(stored);
            int removed = Math.min(amount, current.getCount());
            ItemStack result = current.copyWithCount(removed);
            if (!simulate) stored = current.copyWithCount(current.getCount() - removed)
                    .save(new net.minecraft.nbt.CompoundTag());
            return result;
        }
    }

    private static final class CachedMenu extends AbstractContainerMenu {
        CachedMenu(IItemHandler storage) {
            super(MenuType.GENERIC_9x1, 2);
            for (int slot = 0; slot < storage.getSlots(); slot++) {
                addSlot(new CachedItemHandlerSlot(storage, slot, 0, 0));
            }
        }
        @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
        @Override public boolean stillValid(Player player) { return true; }
    }
}
