package com.scarasol.sona.manager;

import com.scarasol.sona.configuration.CommonConfig;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public final class CreativeRotTransfers {
    private static final ThreadLocal<AbstractContainerMenu> ACTIVE = new ThreadLocal<>();

    private CreativeRotTransfers() {
    }

    public static void runClick(AbstractContainerMenu menu, int button, ClickType type, Player player, Runnable action) {
        if ((type != ClickType.PICKUP && type != ClickType.QUICK_MOVE && type != ClickType.PICKUP_ALL
                && (type != ClickType.QUICK_CRAFT || AbstractContainerMenu.getQuickcraftHeader(button) != 2))
                || (type == ClickType.QUICK_MOVE && menu != player.inventoryMenu)
                || !player.getAbilities().instabuild || !CommonConfig.ROT_OPEN.get() || !RotManager.isRotStackable()) {
            action.run();
            return;
        }
        AbstractContainerMenu previous = ACTIVE.get();
        ACTIVE.set(menu);
        try {
            action.run();
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    public static boolean isActive(AbstractContainerMenu menu) {
        return ACTIVE.get() == menu;
    }

    public static void settleInsert(Slot slot, ItemStack target, int oldTarget, ItemStack source, int oldSource,
                                    ItemStack remainder) {
        int accepted = target.getCount() - oldTarget;
        // Vanilla keeps both stack objects in a merge; an emptied source still retains its tag.
        if (accepted > 0 && target != source && oldTarget > 0 && slot.getItem() == target
                && remainder == source && accepted == oldSource - remainder.getCount()
                && RotManager.isRotTracked(target)) {
            RotManager.applyMergedRot(target, target, oldTarget, source, accepted);
        }
    }

    public static ItemStack settleDrag(AbstractContainerMenu menu, int mode, Slot slot, ItemStack proposed) {
        if (mode != 2 && isActive(menu)) {
            ItemStack previous = slot.getItem();
            int accepted = proposed.getCount() - previous.getCount();
            if (accepted >= 0 && RotManager.isRotTracked(previous) && RotManager.sameGroup(previous, proposed)) {
                // Vanilla's drag replaces even a full slot with a copy of the cursor.
                if (accepted == 0) return previous;
                RotManager.applyMergedRot(proposed, previous, previous.getCount(), proposed, accepted);
            }
        }
        return proposed;
    }

    public static void settleShift(ItemStack target, int oldCount, ItemStack source) {
        int count = target.getCount();
        if (oldCount > 0 && count > oldCount && RotManager.isRotTracked(target)) {
            RotManager.applyMergedRot(target, target, oldCount, source, count - oldCount);
        }
    }

    public static void collect(AbstractContainerMenu menu, ItemStack cursor, ItemStack source) {
        if (isActive(menu)) {
            settleCursor(cursor, source);
        }
    }

    public static void collectFromOutput(ItemStack cursor, ItemStack source) {
        AbstractContainerMenu menu = ACTIVE.get();
        if (menu != null && menu.getCarried() == cursor) {
            settleCursor(cursor, source);
        }
    }

    private static void settleCursor(ItemStack cursor, ItemStack source) {
        if (cursor != source && RotManager.isRotTracked(cursor)
                && RotManager.isRotTracked(source) && RotManager.sameGroup(cursor, source)) {
            RotManager.applyMergedRot(cursor, cursor, cursor.getCount(), source, source.getCount());
        }
    }
}
