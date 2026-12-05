package dev.leivur.tidyup.logic;

import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/**
 * Reads and writes what a shulker box item holds. It uses the vanilla {@code DataComponents.CONTAINER}, which is
 * also what EasyShulkerBoxes / Item Interactions store, so no extra dependency is needed.
 */
public final class ShulkerContents {
    private ShulkerContents() {}

    public static final int SLOTS = 27;

    /** A single shulker box item (stacked shulkers, e.g. from Carpet, are left alone). */
    public static boolean isShulker(ItemStack s) {
        return s.getCount() == 1 && s.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock;
    }

    /** Always re-read from the live stack: another mod may have changed it since the last look. */
    public static NonNullList<ItemStack> read(ItemStack shulker) {
        NonNullList<ItemStack> items = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        shulker.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).copyInto(items);
        return items;
    }

    public static void write(ItemStack shulker, NonNullList<ItemStack> items) {
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(items));
    }

    /** Bulk storage: every slot holds a full stack of the same item (same components). Usually meant to stay as is. */
    public static boolean isUniformFull(ItemStack shulker) {
        var items = read(shulker);
        ItemStack first = items.get(0);
        if (first.isEmpty()) return false;
        for (ItemStack s : items) {
            if (s.isEmpty() || !ItemStack.isSameItemSameComponents(s, first) || s.getCount() < s.getMaxStackSize()) return false;
        }
        return true;
    }
}
