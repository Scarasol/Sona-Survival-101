package com.scarasol.sona.manager;

import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import org.jetbrains.annotations.NotNull;

import java.util.IdentityHashMap;
import java.util.Map;

public class RotItemHandlerWrapper implements IItemHandler {
    protected final IItemHandler delegate;

    protected RotItemHandlerWrapper(IItemHandler delegate) {
        this.delegate = delegate;
    }

    public static IItemHandler wrap(IItemHandler delegate) {
        if (delegate instanceof RotItemHandlerWrapper) {
            return delegate;
        }
        if (delegate instanceof IItemHandlerModifiable modifiable) {
            return new Modifiable(modifiable);
        }
        return new RotItemHandlerWrapper(delegate);
    }

    public static final class Cache {
        private static final int MAX_ENTRIES = 16;
        private final Map<LazyOptional<?>, LazyOptional<?>> wrappers = new IdentityHashMap<>();
        private final Map<IItemHandler, IItemHandler> handlers = new IdentityHashMap<>();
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
            IItemHandler wrapped = RotItemHandlerWrapper.wrap(handler);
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
        RotTransactions.beforeHandlerAccess(delegate, slot);
        ItemStack result = delegate.getStackInSlot(slot);
        RotTransactions.recordHandlerRead(delegate, slot, result);
        return result;
    }

    @Override
    public @NotNull ItemStack insertItem(int slot, @NotNull ItemStack stack, boolean simulate) {
        return RotTransactions.runInsert(delegate, -1, stack, simulate,
                () -> delegate.insertItem(slot, stack, simulate));
    }

    @Override
    public @NotNull ItemStack extractItem(int slot, int amount, boolean simulate) {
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
        private Modifiable(IItemHandlerModifiable delegate) {
            super(delegate);
            this.modifiableDelegate = delegate;
        }

        @Override
        public void setStackInSlot(int slot, @NotNull ItemStack stack) {
            RotTransactions.beforeHandlerChange(modifiableDelegate, slot);
            modifiableDelegate.setStackInSlot(slot, stack);
            RotTransactions.recordHandlerChange(modifiableDelegate, slot);
        }
    }
}
