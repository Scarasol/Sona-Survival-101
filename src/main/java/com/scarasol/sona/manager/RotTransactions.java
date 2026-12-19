package com.scarasol.sona.manager;

import com.scarasol.sona.accessor.mixin.IRotInventoryView;
import com.scarasol.sona.accessor.mixin.ICompoundContainerAccessor;
import com.scarasol.sona.configuration.CommonConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.SlotItemHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public final class RotTransactions {
    private static final int MAX_CHANGES = 8192;
    private static final int MAX_LINEAGE_DEPTH = 64;
    private static final boolean SHADOW = Boolean.getBoolean("sona.rot.shadow");
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final ThreadLocal<Window> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<Automation> AUTOMATION = new ThreadLocal<>();
    private static final ThreadLocal<ReadProbe> READING = new ThreadLocal<>();

    private RotTransactions() {
    }

    public static void runMenu(ServerPlayer player, AbstractContainerMenu menu, Runnable action) {
        if (!enabled() || player == null || !player.server.isSameThread() || menu == null) {
            action.run();
            return;
        }
        Window existing = automationWindow(true);
        if (existing != null && existing.finishing) {
            action.run();
            return;
        }
        if (existing != null) {
            existing.addMenu(player, menu);
            action.run();
            return;
        }
        Window window = new Window(player.level());
        run(window, () -> {
            window.addMenu(player, menu);
            action.run();
            return null;
        });
    }

    public static void runInventory(ServerPlayer player, IItemHandler inventory, Runnable action) {
        if (!enabled() || player == null || !player.server.isSameThread() || finishing()) {
            action.run();
            return;
        }
        runMenu(player, player.containerMenu, () -> {
            Window window = CURRENT.get();
            window.addHandlerSlots(inventory);
            // This exception observes actual refill inventories; filter inputs are not sources.
            window.inventoryTransferDepth++;
            try {
                action.run();
            } finally {
                window.inventoryTransferDepth--;
            }
            window.sampleAll(window.ids.values());
        });
    }

    public static void runAutomation(Level level, Container root, Runnable action) {
        runAutomation(level, root, root instanceof BlockEntity block ? block : null, action);
    }

    public static void runBlockAutomation(Level level, BlockEntity block, Runnable action) {
        runAutomation(level, block instanceof Container container ? container : null, block, action);
    }

    public static <T> T runBlockInteraction(ServerPlayer player, Level level, BlockPos pos, Supplier<T> action) {
        if (!enabled() || player == null || !serverOperation(level) || finishing()) return action.get();
        Object[] result = new Object[1];
        runAutomation(level, player.getInventory(), level.getBlockEntity(pos), () -> result[0] = action.get());
        @SuppressWarnings("unchecked") T value = (T) result[0];
        return value;
    }

    private static void runAutomation(Level level, Container root, BlockEntity block, Runnable action) {
        if (!enabled() || !serverOperation(level) || finishing()) {
            action.run();
            return;
        }
        Window existing = CURRENT.get();
        Automation pending = AUTOMATION.get();
        if (pending != null) {
            pending.addRoot(root, level);
            pending.addBlock(block);
            action.run();
            return;
        }
        if (existing != null) {
            if (root != null) existing.addContainer(root, level);
            if (block != null) existing.addBlock(block);
            action.run();
            return;
        }
        Automation automation = new Automation(level, root);
        automation.addBlock(block);
        AUTOMATION.set(automation);
        Throwable failure = null;
        try {
            action.run();
        } catch (RuntimeException | Error exception) {
            failure = exception;
            throw exception;
        } finally {
            try {
                finish(automation.window, failure);
            } finally {
                CURRENT.remove();
                AUTOMATION.remove();
            }
        }
    }

    public static void runAutomation(ServerPlayer player, Runnable action) {
        if (player == null) {
            action.run();
            return;
        }
        runAutomation(player.level(), player.getInventory(), action);
    }

    public static ItemStack runInsert(IItemHandler handler, int slot, ItemStack input,
                                      boolean simulate, Supplier<ItemStack> action) {
        if (simulate || input.isEmpty() || !enabled() || !serverOperation(null) || finishing()
                || !RotManager.isRotTracked(input)) return action.get();
        Window window = automationWindow(true);
        if (window == null) return run(new Window(null), () -> runInsert(handler, slot, input, false, action));
        List<Integer> targets = new ArrayList<>();
        if (slot >= 0) targets.add(window.addHandler(handler, slot));
        else targets.addAll(window.addHandlerSlots(handler));
        return insert(window, targets, input, action);
    }

    // Method-body entry/exit; the original handler remains the receiver.
    public static final class HandlerInsert {
        private final Window window;
        private final boolean root;
        private final List<Integer> targets;
        private final ItemStack input, source;
        private final Map<Integer, ItemStack> opening = new HashMap<>();
        private final InsertFrame frame;
        private final Set<Integer> origin;
        private boolean closed;

        private HandlerInsert(Window window, boolean root, List<Integer> targets, ItemStack input) {
            this.window = window;
            this.root = root;
            this.input = input;
            this.targets = targets;
            source = window.snapshot(input);
            if (targets.contains(-1)) window.uncertainItems.add(source.getItem());
            window.sampleAll(targets);
            for (int id : targets) {
                ItemStack initial = window.last.get(id);
                if (initial != null && RotManager.sameGroup(initial, source)) opening.put(id, initial);
            }
            Set<Integer> activeOrigin = window.activeOrigin(input);
            origin = activeOrigin.isEmpty() ? window.origin(input) : activeOrigin;
            frame = new InsertFrame(window.insertFrame, window.journal.size());
            window.insertFrame = frame;
        }
    }

    public static HandlerInsert beginHandlerInsert(IItemHandler handler, ItemStack input, boolean simulate) {
        if (simulate || input.isEmpty() || !enabled() || !serverOperation(null) || finishing()
                || !RotManager.isRotTracked(input)) return null;
        Window window = automationWindow(true);
        boolean root = window == null;
        if (root) {
            window = new Window(null);
            CURRENT.set(window);
        }
        try {
            return new HandlerInsert(window, root, window.addHandlerSlots(handler), input);
        } catch (Throwable failure) {
            if (root) {
                try { finish(window, failure); }
                finally { CURRENT.remove(); }
            }
            throw failure;
        }
    }

    public static ItemStack endHandlerInsert(HandlerInsert scope, ItemStack remainder, Throwable failure) {
        if (scope == null || scope.closed) return remainder;
        scope.closed = true;
        Window window = scope.window;
        try {
            if (failure == null) {
                window.sampleAll(scope.targets);
                int accepted = Math.max(0, scope.source.getCount() - remainder.getCount());
                int covered = 0;
                for (Evidence child : scope.frame.children) {
                    if (sameSource(scope.source, child.stack) && window.sameTargets(scope.targets, child.targets)) {
                        covered += child.stack.getCount();
                    }
                }
                int stored = 0;
                List<Integer> grown = new ArrayList<>();
                for (int id : scope.targets) {
                    ItemStack current = window.last.get(id);
                    if (current != null && RotManager.sameGroup(current, scope.source)) {
                        int growth = current.getCount() - scope.opening.getOrDefault(id, ItemStack.EMPTY).getCount();
                        if (growth > 0) {
                            stored += growth;
                            grown.add(id);
                        }
                    }
                }
                if (accepted > stored && scope.origin.isEmpty() && scope.frame.children.isEmpty()
                        && window.inventoryTransferDepth == 0 && window.recordReplacement(scope, accepted)) {
                    return remainder;
                }
                int incoming = Math.min(accepted - covered, stored);
                if (incoming > 0 && window.inventoryTransferDepth == 0) {
                    window.source(window.portion(scope.source, incoming), grown, scope.frame.event, scope.origin, scope.input);
                }
            }
            return remainder;
        } catch (Throwable error) {
            failure = error;
            throw error;
        } finally {
            window.insertFrame = scope.frame.parent;
            if (scope.frame.parent != null) scope.frame.parent.children.addAll(scope.frame.children);
            if (scope.root) {
                try { finish(window, failure); }
                finally { CURRENT.remove(); }
            }
        }
    }

    public static ItemStack finishObservedHandlerInsert(HandlerInsert scope, ItemStack remainder, Throwable failure,
                                                        int entered) {
        try {
            return endHandlerInsert(scope, remainder, failure);
        } finally {
            RotHandlerObservation.leave(entered);
        }
    }

    public static ItemStack runContainerInsert(Container container, ItemStack input, Level level,
                                               Supplier<ItemStack> action) {
        return runContainerInsert(container, -1, input, level, action);
    }

    public static ItemStack runContainerInsert(Container container, int slot, ItemStack input, Level level,
                                               Supplier<ItemStack> action) {
        if (input.isEmpty() || !enabled() || !serverOperation(level) || finishing()
                || !RotManager.isRotTracked(input)) return action.get();
        Window window = automationWindow(true);
        if (window == null) return run(new Window(level),
                () -> runContainerInsert(container, slot, input, level, action));
        List<Integer> targets = slot < 0 ? window.addContainer(container, level)
                : List.of(window.addContainerSlot(container, slot, level));
        window.proven.addAll(targets);
        return insert(window, targets, input, action);
    }

    public static <T> T runContainer(Container container, Level level, Supplier<T> action) {
        if (!enabled() || level == null || !serverOperation(level) || finishing()) return action.get();
        Window window = automationWindow(true);
        if (window != null) {
            List<Integer> targets = window.addContainer(container, level);
            T result = action.get();
            window.sampleAll(targets);
            return result;
        }
        window = new Window(level);
        Window root = window;
        return run(root, () -> {
            root.addContainer(container, level);
            return action.get();
        });
    }

    public static void give(ServerPlayer player, ItemStack input, Runnable action) {
        if (!enabled() || player == null || !player.server.isSameThread() || finishing()
                || !RotManager.isRotTracked(input)) {
            action.run();
            return;
        }
        runMenu(player, player.containerMenu, () -> {
            Window window = CURRENT.get();
            ItemStack source = window.snapshot(input);
            Set<Integer> origin = window.origin(input);
            int start = window.sources.size();
            int event = window.journal.size();
            action.run();
            int captured = 0;
            for (int i = start; i < window.sources.size(); i++) {
                Evidence evidence = window.sources.get(i);
                if (sameSource(source, evidence.stack)) captured += evidence.stack.getCount();
            }
            // Forge returns remainders instead of consuming the input argument, and drops overflow.
            if (captured < source.getCount()) window.source(window.portion(source, source.getCount() - captured),
                    List.of(), event, origin, input);
        });
    }

    private static ItemStack insert(Window window, List<Integer> targets,
                                    ItemStack input, Supplier<ItemStack> action) {
        HandlerInsert scope = new HandlerInsert(window, false, targets, input);
        try {
            return endHandlerInsert(scope, action.get(), null);
        } catch (Throwable failure) {
            endHandlerInsert(scope, null, failure);
            throw failure;
        }
    }

    private static <T> T run(Window window, Supplier<T> action) {
        Window previous = CURRENT.get();
        CURRENT.set(window);
        Throwable failure = null;
        try {
            return action.get();
        } catch (RuntimeException | Error exception) {
            failure = exception;
            throw exception;
        } finally {
            try {
                finish(window, failure);
            } finally {
                if (previous == null) CURRENT.remove();
                else CURRENT.set(previous);
            }
        }
    }

    private static void finish(Window window, Throwable failure) {
        if (window == null) return;
        try {
            window.finish();
        } catch (RuntimeException | Error exception) {
            if (failure == null) throw exception;
            if (failure != exception) failure.addSuppressed(exception);
        }
    }

    private static Window automationWindow(boolean captureRoots) {
        Window window = CURRENT.get();
        if (window != null && (window.finishing || window.sampling != 0)) return window;
        return automationWindow(captureRoots, window, AUTOMATION.get());
    }

    private static Window automationWindow(boolean captureRoots, Window window, Automation automation) {
        if (window != null && (window.finishing || window.sampling != 0)) return window;
        if (automation != null) {
            if (window == null) {
                window = new Window(automation.level);
                automation.window = window;
                CURRENT.set(window);
            }
            if (captureRoots) automation.captureRoots();
        }
        return window;
    }

    public static void recordSlotChange(Slot slot) {
        Window window = CURRENT.get();
        if (window == null || window.finishing) return;
        Integer location = window.slotLocations.get(slot);
        Set<Integer> observed = new HashSet<>(window.carried);
        if (location != null) observed.add(location);
        window.sampleAll(observed);
    }

    public static int probeCapacity(SlotItemHandler slot, IntSupplier query) {
        Window window = CURRENT.get();
        if (window == null && AUTOMATION.get() == null || READING.get() != null
                || window != null && (window.finishing || window.sampling != 0)
                || !(slot.getItemHandler() instanceof IItemHandlerModifiable handler)) return query.getAsInt();
        window = automationWindow(true);
        if (window == null) return query.getAsInt();
        int id = window.addHandler(handler, slot.getContainerSlot());
        if (id < 0) return query.getAsInt();
        window.sample(id);
        ItemStack old = window.last.get(id);
        if (old == null || old.isEmpty()) return query.getAsInt();
        int first = window.journal.size();
        boolean affected = window.affected.contains(id);
        int result = query.getAsInt();
        window.sample(id);
        if (RotManager.sameFullStack(old, window.last.get(id))) window.discardProbe(id, first, affected);
        return result;
    }

    public static void recordRemoved(Slot slot, ItemStack removed) {
        recordSlotChange(slot);
        if (slot.container instanceof ResultContainer) recordSource(removed);
    }

    public static void recordCarriedChange(AbstractContainerMenu menu) {
        Window window = CURRENT.get();
        if (window == null || window.finishing) return;
        Integer location = window.ids.get(new Location(menu, -1));
        if (location != null) window.sample(location);
    }

    public static void recordExplicitRot(ItemStack stack) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0) return;
        Set<Integer> owners = window.owners.get(stack);
        if (owners == null) return;
        window.explicit.add(stack);
        window.sampleAll(List.copyOf(owners));
    }

    public static void recordSource(ItemStack stack) {
        if (!RotManager.isRotTracked(stack)) return;
        Window window = automationWindow(true);
        if (window != null && !window.finishing && !stack.isEmpty()) {
            window.source(window.snapshot(stack), List.of(), window.journal.size(), window.origin(stack), stack);
        }
    }

    public static <T> T runRecipeOutput(Container container, int outputSlot, ItemStack existing,
                                        ItemStack product, int limit, Supplier<T> action) {
        ProductGrowth pending = beginProductGrowth(container, outputSlot, product);
        RotReconciler.State recipe = pending == null ? null : pending.recipeState(product);
        T result = action.get();
        if (recipe != null && (existing == null ? pending.slot.count == 0 : pending.slot.stack == existing)) {
            pending.bind(limit, recipe, null, existing == null ? product : existing);
        }
        return result;
    }

    public static void runRecipeConsumption(Container container, int inputSlot, ItemStack input,
                                            int count, Runnable action) {
        ProductionSlot ingredient = beginIngredientConsumption(container, inputSlot, input);
        action.run();
        if (ingredient != null) {
            RotReconciler.Change debit = ingredient.consumed(count);
            if (debit != null) ingredient.window.consumedIngredients.put(debit, new Consumption(count, null));
        }
    }

    public static void runPackaging(Container container, int inputSlot, int outputSlot, Runnable action) {
        ItemStack input = container.getItem(inputSlot);
        ProductGrowth pending = beginProductGrowth(container, outputSlot, input);
        ProductionSlot ingredient = pending == null ? null : beginIngredientConsumption(container, inputSlot, input);
        action.run();
        if (ingredient != null) {
            RotReconciler.Change debit = ingredient.consumed(1);
            if (debit != null) {
                var source = new RotReconciler.Ingredient(ingredient.id, ingredient.group, ingredient.count);
                if (pending.bind(1, null, source, null)) {
                    ingredient.window.consumedIngredients.put(debit, new Consumption(1, source));
                }
            }
        }
    }

    private static ProductGrowth beginProductGrowth(Container container, int outputSlot, ItemStack product) {
        ProductionSlot slot = observeProductionSlot(container, outputSlot, product);
        if (slot == null || (slot.count > 0 && slot.group < 0)) return null;
        return new ProductGrowth(slot, product.getItem(), product.getCount());
    }

    private static ProductionSlot beginIngredientConsumption(Container container, int inputSlot, ItemStack input) {
        ProductionSlot slot = observeProductionSlot(container, inputSlot, input);
        return slot != null && slot.stack == input && slot.group >= 0 ? slot : null;
    }

    private static ProductionSlot observeProductionSlot(Container container, int slot, ItemStack tracked) {
        if ((CURRENT.get() == null && AUTOMATION.get() == null)
                || READING.get() != null || !RotManager.isRotTracked(tracked)) return null;
        Window window = automationWindow(true);
        if (window == null || window.finishing || window.sampling != 0) return null;
        int id = window.addContainerSlot(container, slot, window.level);
        if (id < 0) return null;
        window.sample(id);
        ItemStack stack = window.live.get(id);
        if (stack == null) return null;
        int group = RotManager.isRotTracked(stack) ? window.group(stack) : -1;
        return new ProductionSlot(window, id, window.journal.size(), stack, stack.getCount(), group);
    }

    public static boolean observeEntityMerge(ItemStack target, ItemStack source, int accepted) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || !window.owns(target)) return false;
        if (!window.owns(source) && accepted > 0) recordSource(source.copyWithCount(accepted));
        return true;
    }

    private static boolean sameSource(ItemStack first, ItemStack second) {
        return RotManager.sameGroup(first, second)
                && Double.compare(RotManager.getRot(first), RotManager.getRot(second)) == 0
                && RotManager.getRotSaveTime(first) == RotManager.getRotSaveTime(second);
    }

    public static void recordOutput(ItemEntity entity) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || entity == null
                || window.outputs.put(entity, Boolean.TRUE) != null) return;
        int id = window.add(new Target(new Location(entity, 0), entity::getItem, entity::setItem,
                entity.level(), null));
        // The output did not exist at the start of this operation.
        window.before.remove(id);
        window.last.remove(id);
        window.affected.add(id);
        window.sample(id);
    }

    public static ItemEntity runDrop(Supplier<ItemEntity> action) {
        Window window = automationWindow(true);
        if (window == null || window.finishing) return action.get();
        window.dropDepth++;
        ItemEntity result = null;
        try {
            result = action.get();
            return result;
        } finally {
            if (--window.dropDepth == 0) recordOutput(result);
        }
    }

    public static boolean isPlayerSlot(Slot slot, Inventory inventory) {
        Location location = slotLocation(slot);
        return location.owner == inventory || location.owner == inventory.items
                || location.owner == inventory.armor || location.owner == inventory.offhand;
    }

    static Object physicalSlot(Slot slot) {
        return slotLocation(slot);
    }

    private static boolean finishing() {
        Window window = CURRENT.get();
        return window != null && window.finishing;
    }

    public static void beforeInventoryAccess(Inventory inventory, int slot) {
        if (slot < 0 || slot >= inventory.getContainerSize()) return;
        Automation pending = AUTOMATION.get();
        if (pending != null && !pending.rootsCaptured) return;
        Window window = automationWindow(false);
        if (window != null && !window.finishing && window.sampling == 0) {
            window.addContainerSlot(inventory, slot, inventory.player.level());
        }
    }

    public static void recordInventoryRead(Inventory inventory, int slot, ItemStack stack) {
        Automation pending = AUTOMATION.get();
        if (pending != null && !pending.rootsCaptured) pending.read(inventory, slot, stack);
    }

    public static void beforeInventoryChange(Inventory inventory, int slot) {
        Window window = automationWindow(true);
        if (window != null && !window.finishing && window.sampling == 0) {
            if (slot < 0) window.addContainer(inventory, inventory.player.level());
            else beforeInventoryAccess(inventory, slot);
        }
    }

    public static void beforeHandlerAccess(IItemHandler handler, int slot) {
        if (READING.get() != null) return;
        Automation pending = AUTOMATION.get();
        if (pending != null && !pending.rootsCaptured) return;
        Window window = automationWindow(false, CURRENT.get(), pending);
        if (window != null && !window.finishing
                && window.sampling == 0) window.addHandler(handler, slot);
    }

    public static void beforeHandlerChange(IItemHandler handler, int slot) {
        if (READING.get() != null) return;
        Automation pending = AUTOMATION.get();
        Window window = automationWindow(true, CURRENT.get(), pending);
        if (pending != null && !pending.rootsCaptured) return;
        if (window != null && !window.finishing && window.sampling == 0) window.addHandler(handler, slot);
    }

    public static boolean handlerObservationActive() {
        return CURRENT.get() != null || AUTOMATION.get() != null || READING.get() != null;
    }
    public static void beforeObservedExtraction(IItemHandler handler, int slot, boolean simulate) {
        if (simulate) beforeHandlerAccess(handler, slot);
        else beforeHandlerChange(handler, slot);
    }

    public static void afterObservedExtraction(IItemHandler handler, int slot, ItemStack result, boolean simulate) {
        if (!simulate) {
            recordExtraction(handler, slot, result);
            recordHandlerChange(handler, slot);
        }
    }

    public static void recordHandlerRead(IItemHandler handler, int slot, ItemStack stack) {
        ReadProbe probe = READING.get();
        if (probe != null) probe.observe(location(handler, slot), stack);
        else {
            Automation pending = AUTOMATION.get();
            if (pending != null && !pending.rootsCaptured) pending.read(handler, slot, stack);
        }
    }

    public static void recordHandlerChange(IItemHandler handler, int slot) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0) return;
        Integer id = window.ids.get(location(handler, slot));
        if (id != null && !window.uiLocations.contains(id)) window.sample(id);
    }

    public static void recordExtraction(IItemHandler handler, int slot, ItemStack result) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0 || result.isEmpty()) return;
        Integer id = window.ids.get(location(handler, slot));
        if (id != null) {
            window.proven.add(id);
            if (window.copies.size() < MAX_CHANGES) window.copies.put(result, Set.of(id));
            else window.uncertainItems.add(result.getItem());
        }
    }

    public static void recordInventoryChange(Inventory inventory, int slot) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0) return;
        Integer id = window.ids.get(location(inventory, slot));
        if (id != null && !window.uiLocations.contains(id)) window.sample(id);
    }

    private static void beforeContainerAccess(Container container, int slot) {
        if (READING.get() != null) return;
        Window window = automationWindow(false);
        if (window != null && !window.finishing && window.sampling == 0) {
            window.addContainerSlot(container, slot, window.level);
        }
    }

    public static void beforeContainerChange(Container container, int slot) {
        if (READING.get() != null) return;
        automationWindow(true);
        beforeContainerAccess(container, slot);
    }

    public static void recordContainerRead(Container container, int slot, ItemStack stack) {
        ReadProbe probe = READING.get();
        if (probe != null) {
            probe.observe(new Location(container, slot), stack);
            return;
        }
        Window window = CURRENT.get();
        if ((window == null && AUTOMATION.get() == null)
                || (window != null && (window.finishing || window.sampling != 0))) return;
        Automation pending = AUTOMATION.get();
        if (pending != null && !pending.rootsCaptured) pending.read(container, slot, stack);
        else if (RotManager.isRotTracked(stack)) beforeContainerAccess(container, slot);
    }

    public static void recordContainerChange(Container container, int slot) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0) return;
        Integer id = window.ids.get(location(container, slot));
        if (id != null && !window.uiLocations.contains(id)) window.sample(id);
    }

    public static void recordContainerExtraction(Container container, int slot, ItemStack result) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0 || result.isEmpty()) return;
        Integer id = window.ids.get(location(container, slot));
        if (id != null) {
            window.proven.add(id);
            if (window.copies.size() < MAX_CHANGES) window.copies.put(result, Set.of(id));
            else window.uncertainItems.add(result.getItem());
        }
    }

    public static void beforeStackCount(ItemStack stack, Item rawItem, int count) {
        Window window = CURRENT.get();
        if ((window == null && AUTOMATION.get() == null) || READING.get() != null
                || (window != null && (window.finishing || window.sampling != 0))
                || stack.getCount() == count || !RotManager.isRotTracked(rawItem)) return;
        if (window != null && !window.owners.containsKey(stack)
                && (window.parents.containsKey(stack) || window.copies.containsKey(stack)
                || window.born.contains(stack))) {
            Object key = window.group(stack);
            Set<Integer> origins = window.origin(stack);
            int delta = count - stack.getCount();
            if (delta < 0 && !origins.isEmpty()) {
                window.copyDebits.add(new CopyDebit(key, -delta, window.journal.size(), origins));
            } else if (delta > 0) {
                window.mergeCopyOrigins(stack, key, delta, window.journal.size());
            }
            return;
        }
        // Cached references may be mutated without another inventory getter.
        window = automationWindow(true);
        if (window != null && window.locationOverflow && !window.owners.containsKey(stack)) {
            window.uncertainItems.add(rawItem);
        }
    }

    public static void recordStackCount(ItemStack stack) {
        Window window = CURRENT.get();
        if (window == null || window.finishing || window.sampling != 0) return;
        Set<Integer> ids = window.owners.get(stack);
        if (ids != null) window.sampleAll(List.copyOf(ids));
    }

    public static void recordStackCopy(ItemStack original, ItemStack copy) {
        ReadProbe probe = READING.get();
        if (probe != null) {
            probe.copy(original, copy);
            return;
        }
        Window window = CURRENT.get();
        if ((window == null && AUTOMATION.get() == null)
                || (window != null && (window.finishing || window.sampling != 0))
                || !RotManager.isRotTracked(copy)) return;
        window = automationWindow(false);
        if (window == null) return;
        window.constructed.remove(copy);
        if (window.parents.size() < MAX_CHANGES) window.parents.put(copy, original);
        else window.born.remove(copy);
    }

    public static void recordStackBirth(ItemStack stack, boolean constructed) {
        Window window = CURRENT.get();
        if ((window == null && AUTOMATION.get() == null) || READING.get() != null
                || (window != null && (window.finishing || window.sampling != 0))
                || !RotManager.isRotTracked(stack)) return;
        window = automationWindow(false);
        if (window != null && window.born.size() < MAX_CHANGES) {
            window.born.add(stack);
            if (constructed) window.constructed.add(stack);
        }
    }

    public static void recordListRead(NonNullList<?> list, int slot, Object value) {
        ReadProbe probe = READING.get();
        if (probe != null && value instanceof ItemStack stack) probe.observe(new Location(list, slot), stack);
    }

    public static void recordListReplacement(NonNullList<ItemStack> list, int slot,
                                             ItemStack previous, ItemStack current) {
        Window window = CURRENT.get();
        if ((window == null && AUTOMATION.get() == null) || READING.get() != null
                || (window != null && (window.finishing || window.sampling != 0))
                || (previous == current && (window == null || !window.owners.containsKey(current)))
                || (!RotManager.isRotTracked(previous) && !RotManager.isRotTracked(current))) return;
        // Only known storage can wake its root. Unproven recipe/display lists stay local.
        Location physical = new Location(list, slot);
        if (window == null || !window.ids.containsKey(physical)) {
            Automation pending = AUTOMATION.get();
            if (pending == null) return;
            automationWindow(false);
            if (!pending.ownsList(list)) return;
            window = automationWindow(true);
            Integer id = window.ids.get(physical);
            if (id == null) return;
            window.restoreBefore(id, previous);
        }
        Integer id = window.ids.get(physical);
        if (id != null) window.sample(id);
    }

    private static boolean enabled() {
        try {
            return CommonConfig.ROT_OPEN.get();
        } catch (IllegalStateException unavailable) {
            return false;
        }
    }

    private static boolean serverOperation(Level level) {
        if (level != null && level.isClientSide()) return false;
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    private static Location slotLocation(Slot slot) {
        return slot instanceof SlotItemHandler handlerSlot
                ? location(handlerSlot.getItemHandler(), slot.getContainerSlot())
                : location(slot.container, slot.getContainerSlot());
    }

    private static Location storageLocation(Object inventory, int slot) {
        if (inventory instanceof RotItemHandlerWrapper wrapper) return storageLocation(wrapper.delegate, slot);
        if (inventory instanceof InvWrapper wrapper) return storageLocation(wrapper.getInv(), slot);
        if (inventory instanceof ICompoundContainerAccessor compound) {
            int firstSize = compound.getContainer1().getContainerSize();
            return slot < firstSize ? storageLocation(compound.getContainer1(), slot)
                    : storageLocation(compound.getContainer2(), slot - firstSize);
        }
        if (inventory instanceof IRotInventoryView view) {
            Object physical = view.sona$rotInventory(slot);
            int physicalSlot = view.sona$rotSlot(slot);
            if (physical != inventory) return storageLocation(physical, physicalSlot);
        }
        return new Location(inventory, slot);
    }

    private static Location location(Object inventory, int slot) {
        Location storage = storageLocation(inventory, slot);
        inventory = storage.owner;
        slot = storage.slot;
        if (inventory instanceof Inventory playerInventory) {
            if (slot < playerInventory.items.size()) return new Location(playerInventory.items, slot);
            slot -= playerInventory.items.size();
            if (slot < playerInventory.armor.size()) return new Location(playerInventory.armor, slot);
            return new Location(playerInventory.offhand, slot - playerInventory.armor.size());
        }
        if ((inventory instanceof IItemHandler || inventory instanceof Container)
                && READING.get() == null && CURRENT.get() != null) {
            ReadProbe probe = new ReadProbe();
            READING.set(probe);
            try {
                ItemStack returned = inventory instanceof IItemHandler handler ? handler.getStackInSlot(slot)
                        : ((Container) inventory).getItem(slot);
                ReadOrigin origin = probe.origin(returned);
                Window window = CURRENT.get();
                Location logical = storage;
                if (origin != null && probe.valid && !returned.isEmpty() && probe.locationCount() == 1
                        && RotManager.sameFullStack(origin.snapshot, returned)) {
                    Location previous = window.confirmedReads.putIfAbsent(logical, origin.location);
                    if (previous != null && !previous.equals(origin.location)) window.degraded = true;
                    return origin.location;
                }
                if (probe.valid && returned.isEmpty() && !probe.sawNonempty && probe.locationCount() == 1) {
                    Location candidate = probe.locations.iterator().next();
                    if (candidate.owner instanceof NonNullList<?>) {
                        window.confirmedReads.put(logical, candidate);
                        return candidate;
                    }
                    if (candidate.equals(window.confirmedReads.get(logical))) return candidate;
                    if (!window.finishing) window.emptyCandidates.putIfAbsent(logical, candidate);
                }
            } finally {
                READING.remove();
            }
        }
        return storage;
    }

    private record ReadOrigin(Location location, ItemStack snapshot) {
    }

    private static final class ReadProbe {
        // A probe concerns one requested slot; ambiguous probes still grow to the
        // same existing limits, but empty probes need no identity table.
        IdentityHashMap<ItemStack, ReadOrigin> origins;
        Set<Location> locations;
        boolean hasListLocation;
        boolean copying;
        boolean valid = true;
        boolean sawNonempty;

        ReadOrigin origin(ItemStack stack) {
            return origins == null ? null : origins.get(stack);
        }

        int locationCount() {
            return locations == null ? 0 : locations.size();
        }

        void observe(Location location, ItemStack stack) {
            if (!valid) return;
            boolean listLocation = location.owner instanceof NonNullList<?>;
            if (!listLocation && ((!stack.isEmpty() && origin(stack) != null)
                    || (stack.isEmpty() && hasListLocation))) return;
            if ((origins != null && origins.size() >= MAX_CHANGES) || locationCount() >= MAX_CHANGES) {
                valid = false;
                return;
            }
            if (locations == null) locations = new HashSet<>(4);
            locations.add(location);
            if (listLocation) hasListLocation = true;
            if (stack.isEmpty()) return;
            sawNonempty = true;
            copying = true;
            try {
                if (origins == null) origins = new IdentityHashMap<>(4);
                origins.put(stack, new ReadOrigin(location, stack.copy()));
            } finally {
                copying = false;
            }
        }

        void copy(ItemStack original, ItemStack copy) {
            if (!valid || copying || copy.isEmpty() || origins == null) return;
            if (origins.size() >= MAX_CHANGES) {
                valid = false;
                return;
            }
            ReadOrigin origin = origins.get(original);
            if (origin != null && RotManager.sameFullStack(origin.snapshot, copy)) origins.put(copy, origin);
        }
    }

    private record Location(Object owner, int slot) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Location location && owner == location.owner && slot == location.slot;
        }

        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(owner) + slot;
        }
    }

    private record Target(Location location, Supplier<ItemStack> read, Consumer<ItemStack> write,
                          Level level, Inventory inventory, Supplier<Location> locate, BlockEntity block) {
        Target(Location location, Supplier<ItemStack> read, Consumer<ItemStack> write,
               Level level, Inventory inventory) {
            this(location, read, write, level, inventory, () -> location);
        }

        Target(Location location, Supplier<ItemStack> read, Consumer<ItemStack> write,
               Level level, Inventory inventory, Supplier<Location> locate) {
            this(location, read, write, level, inventory, locate,
                    location.owner instanceof BlockEntity owner ? owner : null);
        }

        Target withBlock(BlockEntity owner) {
            return new Target(location, read, write, owner.getLevel(), inventory, locate, owner);
        }
    }

    private record Evidence(ItemStack stack, List<Integer> targets, int event,
                            Set<Integer> origin, ItemStack input) {
    }

    private record GrowthPosition(int event, int location, Object key) {
    }

    private record ObservedChange(int event, RotReconciler.Change change) {
    }

    private record ProductionSlot(Window window, int id, int start, ItemStack stack, int count, int group) {
        ItemStack current() {
            window.sample(id);
            return window.live.get(id);
        }

        ObservedChange singleChange() {
            // Require a single observed slot change in this operation, not a later count coincidence.
            ObservedChange observed = null;
            for (int event = start; event < window.journal.size(); event++) {
                for (RotReconciler.Change change : window.journal.get(event).changes()) {
                    if (change.location() != id) continue;
                    if (observed != null || change.explicitRot()) return null;
                    observed = new ObservedChange(event, change);
                }
            }
            return observed;
        }

        RotReconciler.Change consumed(int amount) {
            ItemStack current = current();
            int remaining = count - amount;
            if (amount <= 0 || remaining < 0 || current == null || current.getCount() != remaining
                    || (!current.isEmpty() && current != stack)) return null;
            ObservedChange observed = singleChange();
            if (observed == null || window.debitOwners.get(observed.change) != stack) return null;
            RotReconciler.State after = observed.change.after();
            if (remaining == 0 ? after != null
                    : after == null || after.count() != remaining || (Integer) after.key() != group) return null;
            return observed.change;
        }
    }

    private record Consumption(int count, RotReconciler.Ingredient ingredient) {
    }

    private record ProductGrowth(ProductionSlot slot, Item product, int available) {
        RotReconciler.State recipeState(ItemStack stack) {
            RotReconciler.State recipe = slot.window.state(stack, slot.window.targets.get(slot.id));
            return recipe == null || (Integer) recipe.key() < 0 ? null : recipe;
        }

        boolean bind(int limit, RotReconciler.State recipe, RotReconciler.Ingredient ingredient, ItemStack expected) {
            ItemStack current = slot.current();
            if (current == null || !current.is(product) || (expected != null && current != expected)
                    || (slot.count > 0 && current != slot.stack)
                    || (ingredient != null && slot.count == 0 && !RotManager.isWarped(current))) return false;
            int amount = current.getCount() - slot.count;
            if (amount <= 0 || amount > limit || amount > available) return false;
            ObservedChange observed = slot.singleChange();
            if (observed == null) return false;
            RotReconciler.State after = observed.change.after();
            if (after == null || after.count() != current.getCount() || (Integer) after.key() < 0) return false;
            if (slot.count > 0 && (Integer) after.key() != slot.group) return false;
            GrowthPosition position = new GrowthPosition(observed.event, slot.id, after.key());
            slot.window.boundGrowth.put(position, new RotReconciler.Product(amount, recipe, ingredient));
            return true;
        }
    }

    private record SourceDelta(int event, int location, Object key, ItemStack owner, int count) {
    }

    private record CopyDebit(Object key, int count, int event, Set<Integer> origins) {
    }

    private static final class SourceLedger {
        private final List<SourceDelta> debits;
        private final List<SourceDelta> growths;
        private final IdentityHashMap<ItemStack, ItemStack> parents;
        private final Set<ItemStack> composed;
        private final Set<Integer> evidenceTargets;
        private final IdentityHashMap<SourceDelta, Integer> spent = new IdentityHashMap<>(4);
        private final IdentityHashMap<SourceDelta, Integer> reserved = new IdentityHashMap<>(4);
        private final IdentityHashMap<SourceDelta, Integer> growthReserved = new IdentityHashMap<>(4);

        SourceLedger(List<SourceDelta> debits, List<SourceDelta> growths,
                     IdentityHashMap<ItemStack, ItemStack> parents, Set<ItemStack> composed,
                     Set<Integer> evidenceTargets) {
            this.debits = debits;
            this.growths = growths;
            this.parents = parents;
            this.composed = composed;
            this.evidenceTargets = evidenceTargets;
        }

        int cover(Set<Integer> origins, RotReconciler.State source, ItemStack input) {
            int totalAvailable = 0;
            List<SourceDelta> matching = new ArrayList<>();
            boolean compound = isComposedDescendant(input);
            for (SourceDelta debit : debits) {
                if (!origins.contains(debit.location)
                        || !debit.key.equals(source.key())
                        || (!compound && !descends(input, debit.owner))) continue;
                matching.add(debit);
                totalAvailable += debit.count - spent.getOrDefault(debit, 0)
                        - reserved.getOrDefault(debit, 0);
            }
            if (matching.isEmpty()) return 0;
            for (SourceDelta growth : growths) {
                if (!growth.key.equals(source.key())
                        || evidenceTargets.contains(growth.location)) continue;
                int remaining = growth.count - growthReserved.getOrDefault(growth, 0);
                for (SourceDelta debit : matching) {
                    if (debit.location == growth.location) continue;
                    int available = debit.count - spent.getOrDefault(debit, 0)
                            - reserved.getOrDefault(debit, 0);
                    int used = Math.min(available, remaining);
                    if (used > 0) {
                        reserved.merge(debit, used, Integer::sum);
                        growthReserved.merge(growth, used, Integer::sum);
                        remaining -= used;
                    }
                    if (remaining == 0) break;
                }
            }
            int covered = Math.min(source.count(), Math.max(0, totalAvailable));
            int remaining = covered;
            for (SourceDelta debit : matching) {
                int available = debit.count - spent.getOrDefault(debit, 0)
                        - reserved.getOrDefault(debit, 0);
                int used = Math.min(Math.max(0, available), remaining);
                if (used > 0) spent.merge(debit, used, Integer::sum);
                remaining -= used;
                if (remaining == 0) break;
            }
            return covered - remaining;
        }

        private boolean descends(ItemStack stack, ItemStack ancestor) {
            Set<ItemStack> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            while (stack != null && visited.size() < MAX_LINEAGE_DEPTH && visited.add(stack)) {
                if (stack == ancestor) return true;
                stack = parents.get(stack);
            }
            return false;
        }

        private boolean isComposedDescendant(ItemStack stack) {
            Set<ItemStack> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            while (stack != null && visited.size() < MAX_LINEAGE_DEPTH && visited.add(stack)) {
                if (composed.contains(stack)) return true;
                stack = parents.get(stack);
            }
            return false;
        }
    }

    private record Production(int location, int event, ItemStack stack, RotReconciler.State state,
                              boolean transformed) {
    }

    private record PendingRead(Object holder, int slot, ItemStack stack) {
    }

    private record Detached(int event, ItemStack stack, ItemStack snapshot) {
    }

    private static final class InsertFrame {
        final InsertFrame parent;
        final List<Evidence> children = new ArrayList<>();
        final int event;

        InsertFrame(InsertFrame parent, int event) {
            this.parent = parent;
            this.event = event;
        }
    }

    private static final class Automation {
        final Level level;
        final Container root;
        Map<Container, Level> extraRoots;
        final Set<BlockEntity> blocks = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<Object> rootLists = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        Map<Location, PendingRead> reads;
        boolean listsLocated;
        Window window;
        boolean rootsCaptured;

        Automation(Level level, Container root) {
            this.level = level;
            this.root = root;
        }

        void addRoot(Container container, Level containerLevel) {
            if (container == null || container == root) return;
            if (rootsCaptured) {
                window.addContainer(container, containerLevel);
            } else {
                if (extraRoots == null) extraRoots = new IdentityHashMap<>();
                extraRoots.put(container, containerLevel);
                listsLocated = false;
            }
        }

        void addBlock(BlockEntity block) {
            if (block != null && blocks.add(block) && rootsCaptured) window.addBlock(block);
        }

        void read(Object holder, int slot, ItemStack stack) {
            Window current = CURRENT.get();
            if (READING.get() != null || (current != null && (current.finishing || current.sampling != 0))
                    || !RotManager.isRotTracked(stack)) return;
            if (reads == null) reads = new LinkedHashMap<>();
            if (reads.size() < MAX_CHANGES) reads.putIfAbsent(new Location(holder, slot),
                    new PendingRead(holder, slot, stack));
        }

        boolean ownsList(NonNullList<?> list) {
            if (!listsLocated) {
                listsLocated = true;
                locateRootList(root);
                if (extraRoots != null) for (Container container : extraRoots.keySet()) locateRootList(container);
            }
            return rootLists.contains(list);
        }

        void locateRootList(Container container) {
            if (container instanceof Inventory inventory) {
                rootLists.add(inventory.items);
                rootLists.add(inventory.armor);
                rootLists.add(inventory.offhand);
            } else if (container instanceof ICompoundContainerAccessor compound) {
                locateRootList(compound.getContainer1());
                locateRootList(compound.getContainer2());
            } else if (container != null && container.getContainerSize() > 0) {
                Location physical = location(container, 0);
                if (physical.owner instanceof NonNullList<?>) rootLists.add(physical.owner);
            }
        }

        void captureRoots() {
            if (rootsCaptured) return;
            // Set before sampling: observation itself invokes inventory and stack hooks.
            rootsCaptured = true;
            if (root != null) window.addContainer(root, level);
            if (extraRoots != null) extraRoots.forEach(window::addContainer);
            for (BlockEntity block : blocks) window.addBlock(block);
            if (reads != null) {
                for (PendingRead read : reads.values()) {
                    int id = read.holder instanceof Container container
                            ? window.addContainerSlot(container, read.slot, level)
                            : window.addHandler((IItemHandler) read.holder, read.slot);
                    if (id >= 0 && RotManager.sameFullStack(window.last.get(id), read.stack)) {
                        window.rememberOrigin(read.stack, Set.of(id));
                    }
                }
                reads = null;
            }
        }
    }

    private static final class Window {
        final long now;
        final Level level;
        final List<Target> targets = new ArrayList<>();
        final Map<Location, Integer> ids = new HashMap<>();
        final Map<Location, Location> emptyCandidates = new HashMap<>();
        final Map<Location, Location> confirmedReads = new HashMap<>();
        final IdentityHashMap<Slot, Integer> slotLocations = new IdentityHashMap<>();
        // These membership tables are per window, not per inventory slot.
        final IdentityHashMap<ItemEntity, Boolean> outputs = new IdentityHashMap<>(4);
        final IdentityHashMap<Container, List<Integer>> containers = new IdentityHashMap<>(4);
        final IdentityHashMap<IItemHandler, List<Integer>> handlers = new IdentityHashMap<>(4);
        final Set<AbstractContainerMenu> menus = java.util.Collections.newSetFromMap(new IdentityHashMap<>(4));
        final IdentityHashMap<ItemStack, Set<Integer>> owners = new IdentityHashMap<>();
        final IdentityHashMap<ItemStack, Set<Integer>> copies = new IdentityHashMap<>();
        final IdentityHashMap<ItemStack, ItemStack> parents = new IdentityHashMap<>();
        final Set<ItemStack> composed = java.util.Collections.newSetFromMap(new IdentityHashMap<>(4));
        final List<CopyDebit> copyDebits = new ArrayList<>();
        final Set<ItemStack> born = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<ItemStack> constructed = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        final Set<BlockEntity> blocks = java.util.Collections.newSetFromMap(new IdentityHashMap<>(4));
        final Map<Integer, ItemStack> live = new HashMap<>();
        final Set<Integer> uiLocations = new HashSet<>();
        final Set<Integer> proven = new HashSet<>();
        final Set<Integer> borrowedViews = new HashSet<>();
        final Set<ItemStack> explicit = java.util.Collections.newSetFromMap(new IdentityHashMap<>(4));
        final List<ItemStack> groups = new ArrayList<>();
        final Map<Integer, RotReconciler.State> before = new LinkedHashMap<>();
        final Map<Integer, ItemStack> initial = new HashMap<>();
        final Map<Integer, ItemStack> last = new HashMap<>();
        final Map<Integer, Item> previousItems = new HashMap<>();
        final Map<Integer, Detached> detached = new HashMap<>();
        final List<RotReconciler.Observation> journal = new ArrayList<>();
        final Set<RotReconciler.Change> replacements = java.util.Collections.newSetFromMap(new IdentityHashMap<>(2));
        final IdentityHashMap<RotReconciler.Change, ItemStack> debitOwners = new IdentityHashMap<>(4);
        int changeCount;
        final List<Evidence> sources = new ArrayList<>();
        final List<Production> production = new ArrayList<>();
        final Map<GrowthPosition, RotReconciler.Product> boundGrowth = new HashMap<>();
        final IdentityHashMap<RotReconciler.Change, Consumption> consumedIngredients = new IdentityHashMap<>(4);
        final Set<ItemStack> storedBirths = java.util.Collections.newSetFromMap(new IdentityHashMap<>(4));
        final Set<Integer> affected = new HashSet<>();
        final Set<Integer> explicitLocations = new HashSet<>();
        final Set<Item> uncertainItems = new HashSet<>();
        final Set<Integer> carried = new HashSet<>();
        boolean finishing;
        boolean degraded;
        boolean locationOverflow;
        int sampling;
        int inventoryTransferDepth;
        int dropDepth;
        InsertFrame insertFrame;

        void mergeCopyOrigins(ItemStack stack, Object key, int amount, int event) {
            int remaining = amount;
            Set<Integer> merged = new HashSet<>(origin(stack));
            for (int i = 0; i < copyDebits.size() && remaining > 0; i++) {
                CopyDebit debit = copyDebits.get(i);
                if (debit.event != event || !debit.key.equals(key)) continue;
                merged.addAll(debit.origins);
                int used = Math.min(remaining, debit.count);
                remaining -= used;
                if (used == debit.count) copyDebits.remove(i--);
                else copyDebits.set(i, new CopyDebit(debit.key, debit.count - used, debit.event, debit.origins));
            }
            if (remaining == amount || merged.isEmpty()) return;
            if (copies.size() < MAX_CHANGES) {
                copies.put(stack, Set.copyOf(merged));
                composed.add(stack);
            } else uncertainItems.add(stack.getItem());
        }

        boolean recordReplacement(HandlerInsert scope, int accepted) {
            // An external insert overwrote one occupied slot with the exact accepted stack.
            // The displaced items are not available to fund unrelated growth in this window.
            if (journal.size() != scope.frame.event + 1) return false;
            var batch = journal.get(scope.frame.event).changes();
            if (batch.size() != 1) return false;
            var change = batch.get(0);
            int id = change.location();
            ItemStack old = scope.opening.get(id);
            if (old == null || sameSource(old, scope.source) || change.explicitRot() || change.after() == null
                    || change.after().count() != accepted || consumedIngredients.containsKey(change)
                    || boundGrowth.containsKey(new GrowthPosition(scope.frame.event, id, change.after().key()))) return false;
            ItemStack input = portion(scope.source, accepted);
            if (!RotManager.sameFullStack(last.get(id), input)) return false;
            replacements.add(change);
            scope.frame.children.add(new Evidence(input, List.of(id), scope.frame.event, scope.origin, scope.input));
            return true;
        }

        void source(ItemStack stack, List<Integer> targets, int event, Set<Integer> origin, ItemStack input) {
            if (!RotManager.isRotTracked(stack)) return;
            if (sources.size() >= MAX_CHANGES) {
                uncertainItems.add(stack.getItem());
                return;
            }
            Evidence evidence = new Evidence(snapshot(stack), List.copyOf(targets),
                    event, Set.copyOf(origin), input);
            sources.add(evidence);
            if (insertFrame != null) insertFrame.children.add(evidence);
        }

        Window(Level level) {
            this.level = level;
            var server = ServerLifecycleHooks.getCurrentServer();
            now = level != null ? level.getGameTime()
                    : server != null ? server.overworld().getGameTime() : -1;
        }

        boolean owns(ItemStack stack) {
            return owners.containsKey(stack);
        }

        Set<Integer> origin(ItemStack stack) {
            Set<Integer> result = new HashSet<>();
            Set<ItemStack> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>(4));
            for (ItemStack current = stack; current != null && visited.size() < MAX_LINEAGE_DEPTH
                    && visited.add(current); current = parents.get(current)) {
                Set<Integer> owned = owners.get(current);
                Set<Integer> copied = copies.get(current);
                if (owned != null) result.addAll(owned);
                if (copied != null) result.addAll(copied);
            }
            return Set.copyOf(result);
        }

        Set<Integer> activeOrigin(ItemStack stack) {
            for (int depth = 0; stack != null && depth < MAX_LINEAGE_DEPTH; depth++, stack = parents.get(stack)) {
                Set<Integer> owned = owners.get(stack);
                if (owned != null && !owned.isEmpty()) return Set.copyOf(owned);
            }
            return Set.of();
        }

        void rememberOrigin(ItemStack stack, Set<Integer> origin) {
            if (origin.isEmpty() || stack == ItemStack.EMPTY) return;
            if (copies.size() < MAX_CHANGES) copies.put(stack, origin);
            else {
                for (int id : origin) {
                    ItemStack baseline = initial.get(id);
                    if (baseline != null && !baseline.isEmpty()) uncertainItems.add(baseline.getItem());
                }
            }
        }

        boolean sameTargets(List<Integer> first, List<Integer> second) {
            for (int a : first) for (int b : second) {
                if (a < 0 || b < 0) continue;
                if (a == b || currentLocation(targets.get(a)).equals(currentLocation(targets.get(b)))) return true;
            }
            return false;
        }

        Location currentLocation(Target target) {
            Location current = target.locate.get();
            if (!current.equals(target.location)
                    && !current.equals(emptyCandidates.get(target.location))) degraded = true;
            return current;
        }

        ItemStack snapshot(ItemStack stack) {
            sampling++;
            try {
                return RotManager.isRotTracked(stack) ? stack.copy() : ItemStack.EMPTY;
            } finally {
                sampling--;
            }
        }

        ItemStack portion(ItemStack stack, int count) {
            sampling++;
            try {
                return stack.copyWithCount(count);
            } finally {
                sampling--;
            }
        }

        void addMenu(ServerPlayer player, AbstractContainerMenu menu) {
            if (!menus.add(menu)) return;
            for (Slot slot : menu.slots) {
                if (slot.container instanceof ResultContainer) continue;
                Location physical = slotLocation(slot);
                boolean writable = !(slot instanceof SlotItemHandler handlerSlot)
                        || handlerSlot.getItemHandler() instanceof IItemHandlerModifiable;
                Inventory inventory = slot.container instanceof Inventory inv ? inv : null;
                int id = add(new Target(physical, slot::getItem, writable ? slot::set : null,
                        player.level(), inventory, () -> slotLocation(slot),
                        slot.container instanceof BlockEntity block ? block : null));
                slotLocations.put(slot, id);
                proven.add(id);
                uiLocations.add(id);
            }
            addContainer(player.getInventory(), player.level());
            int id = add(new Target(new Location(menu, -1), menu::getCarried, menu::setCarried,
                    player.level(), player.getInventory()));
            carried.add(id);
            proven.add(id);
            uiLocations.add(id);
        }

        List<Integer> addContainer(Container container, Level level) {
            List<Integer> existing = containers.get(container);
            if (existing != null) return existing;
            List<Integer> result = new ArrayList<>();
            containers.put(container, result);
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                result.add(addContainerSlot(container, slot, level));
            }
            proven.addAll(result);
            return result;
        }

        void addBlock(BlockEntity block) {
            if (block.isRemoved() || block.getLevel() == null || !blocks.add(block)) return;
            Set<Integer> owned = new HashSet<>();
            if (block instanceof Container container) owned.addAll(addContainer(container, block.getLevel()));
            else {
                Set<IItemHandler> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
                var unsided = block.getCapability(ForgeCapabilities.ITEM_HANDLER).resolve();
                unsided.ifPresent(handler -> addBlockHandler(handler, seen, owned));
                if (unsided.isEmpty()) {
                    for (Direction side : Direction.values()) {
                        block.getCapability(ForgeCapabilities.ITEM_HANDLER, side).ifPresent(
                                handler -> addBlockHandler(handler, seen, owned));
                    }
                }
            }
            for (int id : owned) {
                if (id >= 0 && targets.get(id).block == null) {
                    Target target = targets.get(id).withBlock(block);
                    targets.set(id, target);
                    RotReconciler.State baseline = state(initial.get(id), target);
                    if (baseline != null) before.put(id, baseline);
                }
            }
        }

        void addBlockHandler(IItemHandler handler, Set<IItemHandler> seen, Set<Integer> owned) {
            if (!seen.add(handler)) return;
            owned.addAll(addHandlerSlots(handler));
        }

        List<Integer> addHandlerSlots(IItemHandler handler) {
            int size = handler.getSlots();
            List<Integer> existing = handlers.get(handler);
            if (existing != null && existing.size() == size) return existing;
            List<Integer> result = new ArrayList<>();
            handlers.put(handler, result);
            for (int slot = 0; slot < Math.min(size, MAX_CHANGES); slot++) result.add(addHandler(handler, slot));
            if (size > MAX_CHANGES) {
                locationOverflow = true;
                result.add(-1);
            }
            return result;
        }

        int addContainerSlot(Container container, int slot, Level level) {
            Location physical = location(container, slot);
            Integer existing = ids.get(physical);
            if (existing != null && targets.get(existing).write != null) return existing;
            return add(new Target(physical, () -> container.getItem(slot), stack -> {
                container.setItem(slot, stack);
                container.setChanged();
            }, level, container instanceof Inventory inventory ? inventory : null, () -> location(container, slot),
                    container instanceof BlockEntity block ? block : null));
        }

        int addHandler(IItemHandler handler, int slot) {
            Location physical = location(handler, slot);
            Integer existing = ids.get(physical);
            if (existing != null && (targets.get(existing).write != null
                    || !(handler instanceof IItemHandlerModifiable))) {
                proven.add(existing);
                return existing;
            }
            Consumer<ItemStack> setter = handler instanceof IItemHandlerModifiable modifiable
                    ? stack -> modifiable.setStackInSlot(slot, stack) : null;
            Object storage = storageLocation(handler, slot).owner;
            BlockEntity block = storage instanceof BlockEntity owner ? owner : null;
            Level handlerLevel = block != null ? block.getLevel() : level;
            int id = add(new Target(physical, () -> handler.getStackInSlot(slot), setter, handlerLevel,
                    storage instanceof Inventory inventory ? inventory : null,
                    () -> location(handler, slot), block));
            proven.add(id);
            return id;
        }

        int add(Target target) {
            Integer previous = ids.get(target.location);
            if (previous != null) {
                if (targets.get(previous).write == null && target.write != null) targets.set(previous, target);
                return previous;
            }
            int id = targets.size();
            if (id >= MAX_CHANGES) {
                locationOverflow = true;
                ItemStack current = read(target);
                if (RotManager.isRotTracked(current)) uncertainItems.add(current.getItem());
                return -1;
            }
            ids.put(target.location, id);
            targets.add(target);
            ItemStack current = read(target);
            index(id, current);
            ItemStack stack = snapshot(current);
            initial.put(id, stack);
            last.put(id, stack);
            RotReconciler.State state = state(stack, target);
            if (state != null) before.put(id, state);
            return id;
        }

        void restoreBefore(int id, ItemStack previous) {
            ItemStack baseline = snapshot(previous);
            initial.put(id, baseline);
            rememberOrigin(previous, Set.of(id));
            last.put(id, baseline);
            RotReconciler.State state = state(baseline, targets.get(id));
            if (state == null) before.remove(id);
            else before.put(id, state);
        }

        ItemStack read(Target target) {
            sampling++;
            try {
                return target.read.get();
            } finally {
                sampling--;
            }
        }

        void index(int id, ItemStack stack) {
            Set<Integer> shared = owners.get(stack);
            if (!proven.contains(id) && shared != null) {
                for (int other : shared) {
                    if (other != id && proven.contains(other)
                            && !targets.get(id).location.equals(targets.get(other).location)) {
                        borrowedViews.add(id);
                        break;
                    }
                }
            }
            ItemStack previous = live.put(id, stack);
            if (previous == stack) return;
            if (previous != null) {
                Set<Integer> previousIds = owners.get(previous);
                if (previousIds != null) {
                    // A live stack can move after its old slot has already been cleared.
                    rememberOrigin(previous, origin(previous));
                    previousIds.remove(id);
                    if (previousIds.isEmpty()) owners.remove(previous);
                }
            }
            if (!stack.isEmpty()) owners.computeIfAbsent(stack, ignored -> new HashSet<>()).add(id);
        }

        int group(ItemStack stack) {
            for (int i = 0; i < groups.size(); i++) {
                if (RotManager.sameGroup(groups.get(i), stack)) return i;
            }
            if (groups.size() >= MAX_CHANGES) {
                uncertainItems.add(stack.getItem());
                return -1;
            }
            sampling++;
            try {
                groups.add(stack.copyWithCount(1));
            } finally {
                sampling--;
            }
            return groups.size() - 1;
        }

        RotReconciler.State state(ItemStack stack, Target target) {
            if (!RotManager.isRotTracked(stack)) return null;
            double rot = RotManager.getRot(stack);
            long time = RotManager.getRotSaveTime(stack);
            if (now >= 0) {
                double rate = RotManager.observedRate(stack, target.block != null ? target.block
                        : target.location.owner, target.inventory, target.level);
                if (Double.isFinite(rate)) {
                    rot = Math.min(100, rot + Math.max(0, now - time) * (time > 0 ? rate : 0));
                    time = now;
                } else if (time == 0) time = now;
            }
            return new RotReconciler.State(group(stack), stack.getCount(), rot, time);
        }

        void sample(int id) {
            if (id < 0) return;
            RotReconciler.Change change = capture(id, true);
            if (change != null) append(List.of(change));
        }

        // SlotItemHandler tests capacity by actually removing and restoring the stack.
        // Keep unrelated callbacks and event indices, including when the getter returns copies.
        void discardProbe(int id, int first, boolean wasAffected) {
            int changes = 0;
            for (int i = first; i < journal.size(); i++) {
                for (var change : journal.get(i).changes()) {
                    if (change.location() != id) continue;
                    if (change.explicitRot() || consumedIngredients.containsKey(change)
                            || ++changes > 2 || (changes == 1) != (change.after() == null)) return;
                }
            }
            if (changes != 2) return;
            for (Evidence source : sources) {
                if (source.event >= first && (source.origin.contains(id) || source.targets.contains(id))) return;
            }
            for (GrowthPosition growth : boundGrowth.keySet()) {
                if (growth.event >= first && growth.location == id) return;
            }
            for (int i = first; i < journal.size(); i++) {
                var batch = journal.get(i).changes();
                var kept = new ArrayList<RotReconciler.Change>();
                for (var change : batch) {
                    if (change.location() == id) debitOwners.remove(change);
                    else kept.add(change);
                }
                if (kept.size() != batch.size()) journal.set(i, new RotReconciler.Observation(kept));
            }
            production.removeIf(p -> {
                if (p.location != id || p.event < first) return false;
                storedBirths.remove(p.stack);
                return true;
            });
            changeCount -= changes;
            if (!wasAffected) affected.remove(id);
        }

        void sampleAll(Iterable<Integer> locations) {
            List<RotReconciler.Change> changes = new ArrayList<>();
            for (int id : locations) {
                if (id < 0) continue;
                RotReconciler.Change change = capture(id, false);
                if (change != null) changes.add(change);
            }
            if (!changes.isEmpty()) append(changes);
        }

        void append(List<RotReconciler.Change> changes) {
            if (changeCount + changes.size() > MAX_CHANGES) {
                for (RotReconciler.Change change : changes) {
                    debitOwners.remove(change);
                    Item previous = previousItems.remove(change.location());
                    if (previous != null) uncertainItems.add(previous);
                    if (change.after() != null && (Integer) change.after().key() >= 0) {
                        uncertainItems.add(groups.get((Integer) change.after().key()).getItem());
                    }
                }
                return;
            }
            for (RotReconciler.Change change : changes) previousItems.remove(change.location());
            journal.add(new RotReconciler.Observation(changes));
            changeCount += changes.size();
        }

        RotReconciler.Change capture(int id, boolean single) {
            Target target = targets.get(id);
            ItemStack oldLive = live.get(id);
            ItemStack current = read(target);
            index(id, current);
            if (!RotManager.isRotTracked(current)) current = ItemStack.EMPTY;
            ItemStack previous = last.get(id);
            boolean changedExplicitly = explicit.remove(current);
            if (changedExplicitly) explicitLocations.add(id);
            if (previous != null && RotManager.sameFullStack(previous, current) && !changedExplicitly) return null;
            if (previous != null && !previous.isEmpty()) previousItems.put(id, previous.getItem());
            last.put(id, snapshot(current));
            affected.add(id);
            RotReconciler.State state = observedState(id, current);
            Detached removed = detached.remove(id);
            if (single && !changedExplicitly && removed != null && current == removed.stack
                    && RotManager.sameFullStack(removed.snapshot, current)
                    && journal.size() == removed.event + 1
                    && journal.get(removed.event).changes().size() == 1) {
                // Some handlers temporarily detach and restore the identical live stack.
                // Keep event indices stable for insert/source evidence.
                debitOwners.remove(journal.get(removed.event).changes().get(0));
                journal.set(removed.event, new RotReconciler.Observation(List.of()));
                changeCount--;
                previousItems.remove(id);
                return null;
            }
            if (single && state == null && previous != null && !previous.isEmpty()
                    && oldLive != null && oldLive != current && !oldLive.isEmpty()) {
                detached.put(id, new Detached(journal.size(), oldLive, previous));
            }
            if (state != null && !finishing && !(target.location.owner instanceof ItemEntity)
                    && born.contains(current) && !storedBirths.contains(current)
                    && (previous == null || previous.isEmpty() || !RotManager.sameGroup(previous, current))) {
                if (production.size() < MAX_CHANGES) {
                    storedBirths.add(current);
                    production.add(new Production(id, journal.size(), current, state,
                            previous != null && !previous.isEmpty()));
                }
            }
            RotReconciler.Change change = new RotReconciler.Change(id, state, changedExplicitly);
            if (oldLive != null && previous != null && !previous.isEmpty()
                    && (state == null || state.count() < previous.getCount()
                    || !RotManager.sameGroup(previous, current))) {
                debitOwners.put(change, oldLive);
            }
            return change;
        }

        RotReconciler.State observedState(int id, ItemStack stack) {
            if (!RotManager.isRotTracked(stack)) return null;
            return explicitLocations.contains(id)
                    ? new RotReconciler.State(group(stack), stack.getCount(),
                            RotManager.getRot(stack), RotManager.getRotSaveTime(stack))
                    : state(stack, targets.get(id));
        }

        void finish() {
            finishing = true;
            sampleAll(ids.values());
            if (affected.isEmpty()) return;
            Map<Integer, RotReconciler.State> after = new LinkedHashMap<>();
            Map<Integer, ItemStack> frozen = new HashMap<>();
            Location[] locations = new Location[targets.size()];
            Map<Integer, Integer> aliases = aliases(locations);
            Set<Integer> excluded = new HashSet<>(borrowedViews);
            excluded.removeAll(proven);
            for (int id = 0; id < targets.size(); id++) {
                if (aliases.containsKey(id) || excluded.contains(id)) continue;
                ItemStack stack = last.get(id);
                frozen.put(id, stack);
                RotReconciler.State state = observedState(id, stack);
                if (state != null) after.put(id, state);
            }
            aliases.forEach((alias, canonical) -> {
                before.remove(alias);
                if (affected.contains(alias)) affected.add(canonical);
            });
            excluded.forEach(before::remove);
            Map<Integer, List<RotReconciler.Change>> events = new HashMap<>();
            Map<GrowthPosition, Integer> fundedGrowth = new HashMap<>();
            boundGrowth.forEach((position, source) -> {
                if (!excluded.contains(position.location)) {
                    int location = aliases.getOrDefault(position.location, position.location);
                    fundedGrowth.put(new GrowthPosition(position.event, location, position.key), source.count());
                }
            });
            Set<GrowthPosition> boundPositions = Set.copyOf(fundedGrowth.keySet());
            int nextSource = -1;
            for (Production product : production) {
                if (excluded.contains(product.location)) continue;
                int location = aliases.getOrDefault(product.location, product.location);
                GrowthPosition position = new GrowthPosition(product.event, location, product.state.key());
                if (boundPositions.contains(position)) continue;
                if (!completeLineage(product.stack)) continue;
                Set<Integer> origin = new HashSet<>(origin(product.stack));
                origin.remove(product.location);
                origin.removeAll(excluded);
                if (hasObservedOrigin(origin, product.state, product.event, aliases)) continue;
                if (!product.transformed && !hasConstructedRoot(product.stack)) continue;
                int covered = 0;
                for (Evidence evidence : sources) {
                    if (evidence.event > product.event || !sameTargets(evidence.targets, List.of(product.location))
                            || !descendsFrom(product.stack, evidence.input)) continue;
                    covered += evidence.stack.getCount();
                }
                int amount = product.state.count() - Math.min(covered, product.state.count());
                if (amount <= 0) continue;
                fundedGrowth.merge(position, amount, Integer::sum);
                before.put(nextSource, product.state.withCount(amount));
                events.computeIfAbsent(product.event, ignored -> new ArrayList<>())
                        .add(new RotReconciler.Change(nextSource--, null));
            }
            SourceLedger debits =
                    sources.stream().anyMatch(evidence -> !evidence.targets.isEmpty())
                            ? sourceDebits(aliases, excluded, sources, fundedGrowth)
                            : new SourceLedger(List.of(), List.of(), parents, composed, Set.of());
            List<Evidence> orderedSources = sources.stream()
                    .sorted(java.util.Comparator.comparingInt(Evidence::event)).toList();
            List<RotFlowLedger.Move> moves = new ArrayList<>();
            for (Evidence evidence : orderedSources) {
                if (evidence.origin.isEmpty() && !completeLineage(evidence.input)) continue;
                Target unknown = new Target(new Location(evidence.stack, 0), () -> evidence.stack, null, null, null);
                RotReconciler.State source = state(evidence.stack, unknown);
                Set<Integer> origins = new HashSet<>();
                if (evidence.targets.isEmpty() || evidence.origin.isEmpty()) origins.addAll(origin(evidence.input));
                origins.addAll(evidence.origin);
                origins.removeAll(excluded);
                int count = source.count();
                int destination = evidence.targets.size() == 1 ? evidence.targets.get(0) : -1;
                if (excluded.contains(destination)) destination = -1;
                if (destination >= 0) destination = aliases.getOrDefault(destination, destination);
                if (evidence.targets.isEmpty()) {
                    // Untargeted extraction/give evidence does not claim an accepted insert's debit.
                    if (hasObservedOrigin(origins, source, evidence.event, aliases)) continue;
                } else {
                    Set<Integer> canonical = new HashSet<>();
                    for (int origin : origins) canonical.add(aliases.getOrDefault(origin, origin));
                    if (!debits.isComposedDescendant(evidence.input)) {
                        for (int target : evidence.targets) {
                            canonical.remove(aliases.getOrDefault(target, target));
                        }
                    }
                    int covered = debits.cover(canonical, source, evidence.input);
                    if (covered < 0) {
                        uncertainItems.add(evidence.stack.getItem());
                        continue;
                    }
                    if (destination >= 0 && canonical.size() == 1 && covered == count
                            && !debits.isComposedDescendant(evidence.input)) {
                        moves.add(new RotFlowLedger.Move(canonical.iterator().next(), destination, covered));
                    }
                    count -= covered;
                }
                if (count <= 0) continue;
                if (destination >= 0 && origins.isEmpty() && count == source.count()) {
                    moves.add(new RotFlowLedger.Move(nextSource, destination, count));
                }
                before.put(nextSource, source.withCount(count));
                events.computeIfAbsent(evidence.event, ignored -> new ArrayList<>())
                        .add(new RotReconciler.Change(nextSource--, null));
            }
            List<RotReconciler.Observation> ordered = new ArrayList<>();
            var ingredientAliases = new IdentityHashMap<RotReconciler.Ingredient, RotReconciler.Ingredient>(0);
            for (int i = 0; i <= journal.size(); i++) {
                List<RotReconciler.Change> batch = new ArrayList<>(events.getOrDefault(i, List.of()));
                if (i < journal.size()) {
                    for (RotReconciler.Change change : journal.get(i).changes()) {
                        if (excluded.contains(change.location())) continue;
                        RotReconciler.Product product = boundGrowth.isEmpty() || change.after() == null ? null
                                : boundGrowth.get(new GrowthPosition(i, change.location(), change.after().key()));
                        if (product != null && product.ingredient() != null) {
                            product = new RotReconciler.Product(product.count(), null,
                                    canonicalIngredient(product.ingredient(), aliases, ingredientAliases));
                        }
                        Consumption debit = consumedIngredients.get(change);
                        batch.add(new RotReconciler.Change(aliases.getOrDefault(change.location(), change.location()),
                                change.after(), change.explicitRot(), product, debit == null ? 0 : debit.count,
                                debit == null ? null : canonicalIngredient(debit.ingredient, aliases, ingredientAliases),
                                replacements.contains(change)));
                    }
                }
                if (!batch.isEmpty()) ordered.add(new RotReconciler.Observation(batch));
            }
            if (degraded) {
                LOGGER.debug("Skipping rot commit: inventory mapping changed during operation");
                return;
            }
            RotReconciler.Result result = RotFlowLedger.resolve(before, ordered, after, moves);
            if (SHADOW && !moves.isEmpty()) {
                var legacy = RotReconciler.resolveObservations(before, ordered, after, false);
                if (!legacy.states().equals(result.states())) {
                    LOGGER.info("Rot shadow difference: moves={}, old={}, new={}", moves, legacy.states(), result.states());
                }
                result = legacy;
            }
            for (Map.Entry<Integer, RotReconciler.State> update : result.states().entrySet()) {
                int id = update.getKey();
                if (id < 0 || !affected.contains(id)) continue;
                Target target = targets.get(id);
                if (target.write == null && target.block == null) {
                    LOGGER.debug("Skipping read-only rot location {}", id);
                    continue;
                }
                // A previously empty view can bind to its storage on first insertion.
                if (!target.locate.get().equals(locations[id])) {
                    LOGGER.debug("Skipping remapped rot location {}", id);
                    continue;
                }
                ItemStack current = target.read.get();
                RotReconciler.State expected = after.get(id);
                if (expected == null || (Integer) expected.key() < 0 || uncertainItems.contains(current.getItem())
                        || !RotManager.sameFullStack(frozen.get(id), current)
                        || current.getCount() != expected.count()
                        || !RotManager.sameGroup(groups.get((Integer) expected.key()), current)) continue;
                RotReconciler.State resolved = update.getValue();
                if (Double.compare(RotManager.getRot(current), resolved.rot()) == 0
                        && RotManager.getRotSaveTime(current) == resolved.time()) continue;
                boolean liveStorage = target.block != null && target.location.owner instanceof NonNullList<?> list
                        && list.get(target.location.slot) == current;
                ItemStack copy = liveStorage ? current : current.copy();
                RotManager.putRot(copy, resolved.rot());
                RotManager.putRotSaveTime(copy, resolved.time());
                if (liveStorage) target.block.setChanged();
                else if (target.write != null) target.write.accept(copy);
            }
        }

        private RotReconciler.Ingredient canonicalIngredient(RotReconciler.Ingredient ingredient,
                                                           Map<Integer, Integer> aliases,
                                                           IdentityHashMap<RotReconciler.Ingredient,
                                                                   RotReconciler.Ingredient> ingredientAliases) {
            if (ingredient == null || !aliases.containsKey(ingredient.location())) return ingredient;
            return ingredientAliases.computeIfAbsent(ingredient, source -> new RotReconciler.Ingredient(
                    aliases.get(source.location()), source.key(), source.count()));
        }

        SourceLedger sourceDebits(Map<Integer, Integer> aliases, Set<Integer> excluded,
                                  List<Evidence> evidence, Map<GrowthPosition, Integer> fundedGrowth) {
            List<SourceDelta> debits = new ArrayList<>();
            List<SourceDelta> growths = new ArrayList<>();
            Set<Integer> evidenceTargets = new HashSet<>();
            for (Evidence source : evidence) {
                for (int target : source.targets) evidenceTargets.add(aliases.getOrDefault(target, target));
            }
            Map<Integer, RotReconciler.State> states = new HashMap<>(before);
            for (int event = 0; event < journal.size(); event++) {
                RotReconciler.Observation observation = journal.get(event);
                for (RotReconciler.Change change : observation.changes()) {
                    if (excluded.contains(change.location())) continue;
                    int location = aliases.getOrDefault(change.location(), change.location());
                    RotReconciler.State next = change.after();
                    RotReconciler.State old = next == null ? states.remove(location) : states.put(location, next);
                    if (replacements.contains(change)) continue;
                    ItemStack owner = debitOwners.get(change);
                    if (old != null) {
                        int retained = next != null && old.key().equals(next.key()) ? next.count() : 0;
                        Consumption debit = consumedIngredients.get(change);
                        int available = old.count() - retained - (debit == null ? 0 : debit.count);
                        if (available > 0) {
                            debits.add(new SourceDelta(event, location, old.key(), owner, available));
                        }
                    }
                    if (next != null) {
                        int previous = old != null && old.key().equals(next.key()) ? old.count() : 0;
                        int growth = next.count() - previous;
                        // Known production already funds its growth; don't reserve an unrelated debit.
                        if (growth > 0 && !fundedGrowth.isEmpty()) {
                            growth -= fundedGrowth.getOrDefault(new GrowthPosition(event, location, next.key()), 0);
                        }
                        if (growth > 0) {
                            growths.add(new SourceDelta(event, location, next.key(), null, growth));
                        }
                    }
                }
            }
            return new SourceLedger(debits, growths, parents, composed, evidenceTargets);
        }

        boolean hasObservedOrigin(Set<Integer> origins, RotReconciler.State source, int event,
                                  Map<Integer, Integer> aliases) {
            for (int origin : origins) {
                int location = aliases.getOrDefault(origin, origin);
                RotReconciler.State initial = before.get(location);
                if (initial != null && initial.key().equals(source.key())) return true;
                for (int i = Math.min(event, journal.size()) - 1; i >= 0; i--) {
                    for (RotReconciler.Change change : journal.get(i).changes()) {
                        if (aliases.getOrDefault(change.location(), change.location()) != location) continue;
                        if (change.after() != null && change.after().key().equals(source.key())) return true;
                    }
                }
            }
            return false;
        }

        boolean hasConstructedRoot(ItemStack stack) {
            Set<ItemStack> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            while (parents.containsKey(stack) && visited.size() < MAX_LINEAGE_DEPTH && visited.add(stack)) {
                stack = parents.get(stack);
            }
            return constructed.contains(stack) && !parents.containsKey(stack);
        }

        boolean descendsFrom(ItemStack stack, ItemStack ancestor) {
            Set<ItemStack> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            while (stack != null && visited.size() < MAX_LINEAGE_DEPTH && visited.add(stack)) {
                if (stack == ancestor) return true;
                stack = parents.get(stack);
            }
            return false;
        }

        boolean completeLineage(ItemStack stack) {
            Set<ItemStack> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
            while (parents.containsKey(stack)) {
                if (visited.size() >= MAX_LINEAGE_DEPTH || !visited.add(stack)) return false;
                stack = parents.get(stack);
            }
            return true;
        }

        Map<Integer, Integer> aliases(Location[] locations) {
            Map<Integer, Integer> result = new HashMap<>();
            Map<Location, Integer> canonical = new HashMap<>();
            for (int id = 0; id < targets.size(); id++) {
                Target target = targets.get(id);
                Location key = currentLocation(target);
                locations[id] = key;
                Integer previous = canonical.putIfAbsent(key, id);
                if (previous == null) continue;
                if (java.util.Objects.equals(before.get(previous), before.get(id))
                        && RotManager.sameFullStack(last.get(previous), last.get(id))) {
                    result.put(id, previous);
                } else {
                    degraded = true;
                }
            }
            return result;
        }
    }
}
