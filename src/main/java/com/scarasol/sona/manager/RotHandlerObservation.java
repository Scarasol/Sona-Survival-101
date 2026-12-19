package com.scarasol.sona.manager;

import net.minecraftforge.items.IItemHandler;
import net.minecraft.world.item.ItemStack;
import com.scarasol.sona.accessor.mixin.IRotInventoryView;

public final class RotHandlerObservation {
    public interface Marked {
        boolean sona$handlerRegistered();
        void sona$registerHandler();
    }

    private record Route(IItemHandler handler, int slot, Route parent) {}
    private static final ThreadLocal<Route> ROUTE = new ThreadLocal<>();

    private static final ClassValue<Boolean> COVERAGE = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            check(type, "getStackInSlot", int.class);
            check(type, "setStackInSlot", int.class, ItemStack.class);
            check(type, "insertItem", int.class, ItemStack.class, boolean.class);
            check(type, "extractItem", int.class, int.class, boolean.class);
            return Boolean.TRUE;
        }

        private void check(Class<?> type, String name, Class<?>... parameters) {
            try {
                Class<?> owner = type.getMethod(name, parameters).getDeclaringClass();
                while (owner != null) {
                    try {
                        owner.getDeclaredField("sona$covered$" + name);
                        return;
                    } catch (NoSuchFieldException absent) {
                        // A transparent override is covered only if its actual super body is.
                        owner.getDeclaredField("sona$super$" + name);
                        owner = owner.getSuperclass();
                        while (owner != null) {
                            try {
                                owner.getDeclaredMethod(name, parameters);
                                break;
                            } catch (NoSuchMethodException inherited) {
                                owner = owner.getSuperclass();
                            }
                        }
                    }
                }
            } catch (NoSuchMethodException absent) {
                return; // An immutable handler has no setter.
            } catch (ReflectiveOperationException | LinkageError ignored) {
                // Missing or runtime-added body: report diagnostic, preserve the handler.
            }
            System.err.println("SONA HANDLER COVERAGE UNKNOWN " + type.getName() + "." + name);
        }
    };

    private RotHandlerObservation() {}

    public static void register(IItemHandler handler) {
        if (registered(handler)) return;
        COVERAGE.get(handler.getClass());
        if (handler instanceof Marked marked) marked.sona$registerHandler();
    }

    public static boolean registered(IItemHandler handler) {
        return handler instanceof Marked marked && marked.sona$handlerRegistered();
    }

    // Only an explicit slot route can grant observation to an unregistered receiver.
    public static int enter(Object receiver, int slot) {
        if (!(receiver instanceof IItemHandler handler)) return 0;
        Route active = null;
        if (!registered(handler)) {
            active = ROUTE.get();
            if (active == null || active.handler != handler || active.slot != slot) return 0;
        }
        int route = enterRoute(handler, slot, active);
        return route == 0 ? 1 : route;
    }

    private static int enterRoute(IItemHandler handler, int slot, Route active) {
        if (handler instanceof IRotInventoryView view) {
            try {
                if (slot >= 0 && slot < handler.getSlots()) {
                    Object child = view.sona$rotInventory(slot);
                    if (child instanceof IItemHandler delegate && delegate != handler) {
                        ROUTE.set(new Route(delegate, view.sona$rotSlot(slot), ROUTE.get()));
                        return 2;
                    }
                }
            } catch (RuntimeException unverifiable) {
                // No route grant if the mapping rejects this slot; the native method still runs.
            }
        }
        // Consume the grant while the delegate's body is running, not its callbacks.
        if (active != null) {
            ROUTE.set(new Route(null, -1, active));
            return 2;
        }
        return 0;
    }

    public static void leave(int entered) {
        if ((entered & 2) == 0) return;
        Route parent = ROUTE.get().parent;
        if (parent == null) ROUTE.remove();
        else ROUTE.set(parent);
    }

    // Route permission and transactional observation are independent. A dormant
    // accessor may still call a real nested insertion that opens its own window.
    public static int enterAccess(Object receiver, int slot) {
        if (!(receiver instanceof IItemHandler handler)) return 0;
        Route active = null;
        if (!registered(handler)) {
            active = ROUTE.get();
            if (active == null || active.handler != handler || active.slot != slot) return 0;
        }
        int observation = RotTransactions.handlerObservationActive() ? 1 : 0;
        if (active == null && !(handler instanceof IRotInventoryView)) return observation;
        return observation | enterRoute(handler, slot, active);
    }

    // Emitted only for a verified straight-line same-slot field forwarding read.
    public static ItemStack forwardedRead(IItemHandler delegate, int slot, Object receiver) {
        int entered = enter(receiver, slot);
        if (entered == 0) return delegate.getStackInSlot(slot);
        Route previous = ROUTE.get();
        ROUTE.set(new Route(delegate, slot, previous));
        try {
            return delegate.getStackInSlot(slot);
        } finally {
            if (previous == null) ROUTE.remove();
            else ROUTE.set(previous);
            leave(entered);
        }
    }
}
