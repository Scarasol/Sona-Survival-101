package com.scarasol.sona.manager;

import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemStackHandler;
import net.minecraftforge.items.wrapper.InvWrapper;
import net.minecraftforge.items.wrapper.SidedInvWrapper;
import org.jetbrains.annotations.NotNull;

import java.util.IdentityHashMap;
import java.util.Map;

public class RotItemHandlerWrapper implements IItemHandler {
    private static final ClassValue<Coverage> OBSERVED_METHODS = new ClassValue<>() {
        @Override
        protected Coverage computeValue(Class<?> type) {
            try {
                Class<?> read = owner(type, ItemStack.class, "getStackInSlot", int.class);
                Class<?> write = IItemHandlerModifiable.class.isAssignableFrom(type)
                        ? owner(type, void.class, "setStackInSlot", int.class, ItemStack.class) : null;
                Class<?> insert = owner(type, ItemStack.class, "insertItem", int.class, ItemStack.class, boolean.class);
                Class<?> extract = owner(type, ItemStack.class, "extractItem", int.class, int.class, boolean.class);
                // The two container wrappers have direct insert hooks, not universal read/write/extract hooks.
                return new Coverage(read == ItemStackHandler.class, write == ItemStackHandler.class,
                        insert == ItemStackHandler.class || insert == InvWrapper.class || insert == SidedInvWrapper.class,
                        extract == ItemStackHandler.class);
            } catch (NoSuchMethodException | LinkageError | SecurityException unavailable) {
                return Coverage.NONE;
            }
        }
    };

    private record Coverage(boolean read, boolean write, boolean insert, boolean extract) {
        private static final Coverage NONE = new Coverage(false, false, false, false);

        boolean complete(IItemHandler handler) {
            return read && insert && extract && (write || !(handler instanceof IItemHandlerModifiable));
        }
    }

    private static Class<?> owner(Class<?> type, Class<?> returns, String name, Class<?>... parameters)
            throws NoSuchMethodException {
        var method = type.getMethod(name, parameters);
        return method.getReturnType() == returns ? method.getDeclaringClass() : null;
    }

    protected final IItemHandler delegate;
    private final Coverage coverage;

    protected RotItemHandlerWrapper(IItemHandler delegate) {
        this(delegate, Coverage.NONE);
    }

    private RotItemHandlerWrapper(IItemHandler delegate, Coverage coverage) {
        this.delegate = delegate;
        this.coverage = coverage;
    }

    public static IItemHandler wrap(IItemHandler delegate) {
        return wrap(delegate, Coverage.NONE);
    }

    private static IItemHandler wrap(IItemHandler delegate, Coverage coverage) {
        if (delegate instanceof RotItemHandlerWrapper || coverage.complete(delegate)) {
            return delegate;
        }
        if (delegate instanceof IItemHandlerModifiable modifiable) {
            return new Modifiable(modifiable, coverage);
        }
        return new RotItemHandlerWrapper(delegate, coverage);
    }

    public static final class Cache {
        private static final int MAX_ENTRIES = 16;
        private final Map<LazyOptional<?>, LazyOptional<?>> wrappers = new IdentityHashMap<>();
        private final Map<IItemHandler, IItemHandler> handlers = new IdentityHashMap<>();
        private final boolean selective;

        public Cache() {
            this(false);
        }

        private Cache(boolean selective) {
            this.selective = selective;
        }

        public static Cache forItemCapabilities() {
            return new Cache(true);
        }

        @SuppressWarnings("unchecked")
        public synchronized <T> LazyOptional<T> wrap(Capability<T> capability, LazyOptional<T> original) {
            if (capability != ForgeCapabilities.ITEM_HANDLER || original == null || !original.isPresent()) return original;
            LazyOptional<?> cached = wrappers.get(original);
            if (cached != null && cached.isPresent()) return (LazyOptional<T>) cached;
            // The handler class is not available without resolving, so preserve laziness through a linked view.
            LazyOptional<T> wrapped = original.lazyMap(handler -> (T) wrapHandler((IItemHandler) handler));
            if (!wrapped.isPresent()) return wrapped;
            // Providers may create a new optional on every query. Old consumers keep their own invalidation link.
            if (wrappers.size() >= MAX_ENTRIES) wrappers.remove(wrappers.keySet().iterator().next());
            wrappers.put(original, wrapped);
            NonNullConsumer<LazyOptional<T>> providerInvalidated = ignored -> wrapped.invalidate();
            wrapped.addListener(ignored -> {
                synchronized (Cache.this) {
                    if (wrappers.get(original) == wrapped) wrappers.remove(original);
                    // Forge is iterating the provider's listener set when it invalidates the view.
                    if (original.isPresent()) original.removeListener(providerInvalidated);
                }
            });
            original.addListener(providerInvalidated);
            return wrapped;
        }

        private synchronized IItemHandler wrapHandler(IItemHandler handler) {
            IItemHandler cached = handlers.get(handler);
            if (cached != null) return cached;
            Coverage coverage = selective ? OBSERVED_METHODS.get(handler.getClass()) : Coverage.NONE;
            IItemHandler wrapped = RotItemHandlerWrapper.wrap(handler, coverage);
            if (wrapped == handler) return handler;
            if (handlers.size() >= MAX_ENTRIES) handlers.remove(handlers.keySet().iterator().next());
            handlers.put(handler, wrapped);
            return wrapped;
        }
    }

    @Override
    public int getSlots() {
        return delegate.getSlots();
    }

    @Override
    public @NotNull ItemStack getStackInSlot(int slot) {
        if (coverage.read()) return delegate.getStackInSlot(slot);
        RotTransactions.beforeHandlerAccess(delegate, slot);
        ItemStack result = delegate.getStackInSlot(slot);
        RotTransactions.recordHandlerRead(delegate, slot, result);
        return result;
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
        if (coverage.insert()) return delegate.insertItem(slot, stack, simulate);
        return RotTransactions.runInsert(delegate, -1, stack, simulate,
                () -> delegate.insertItem(slot, stack, simulate));
    }

    @Override
    public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
        if (coverage.extract()) return delegate.extractItem(slot, amount, simulate);
        if (simulate) RotTransactions.beforeHandlerAccess(delegate, slot);
        else RotTransactions.beforeHandlerChange(delegate, slot);
        ItemStack result = delegate.extractItem(slot, amount, simulate);
        if (!simulate) RotTransactions.recordExtraction(delegate, slot, result);
        if (!simulate) RotTransactions.recordHandlerChange(delegate, slot);
        return result;
    }

    @Override
    public int getSlotLimit(int slot) {
        return delegate.getSlotLimit(slot);
    }

    @Override
    public boolean isItemValid(int slot, @NotNull ItemStack stack) {
        return delegate.isItemValid(slot, stack);
    }

    private static final class Modifiable extends RotItemHandlerWrapper implements IItemHandlerModifiable {
        private final IItemHandlerModifiable modifiableDelegate;
        private final boolean writeObserved;

        private Modifiable(IItemHandlerModifiable delegate, Coverage coverage) {
            super(delegate, coverage);
            this.modifiableDelegate = delegate;
            this.writeObserved = coverage.write();
        }

        @Override
        public void setStackInSlot(int slot, @NotNull ItemStack stack) {
            if (!writeObserved) RotTransactions.beforeHandlerChange(modifiableDelegate, slot);
            modifiableDelegate.setStackInSlot(slot, stack);
            if (!writeObserved) RotTransactions.recordHandlerChange(modifiableDelegate, slot);
        }
    }
}
