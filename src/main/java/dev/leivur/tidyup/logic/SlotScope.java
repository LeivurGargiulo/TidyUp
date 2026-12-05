package dev.leivur.tidyup.logic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;

/** Splits a menu's slots into the player side and the container side. Same rules on client and server. */
public final class SlotScope {
    private SlotScope() {}

    public record Split(List<Slot> player, List<Slot> other) {
        /** Source side of an op: scope 0 or 3 = container side, otherwise the player side. */
        public List<Slot> source(int scope) { return containerSide(scope) ? other : player; }
        public List<Slot> target(int scope) { return containerSide(scope) ? player : other; }
    }

    public static boolean containerSide(int scope) { return scope == 0 || scope == 3; }

    /**
     * @param scope 0 container side (hotbar skipped), 1 player rows only, 2 player rows and hotbar,
     *              3 container side with the hotbar included on the player side
     * @param lockedMask bit i = player container slot i locked (36 = offhand)
     * @param ignored menu slot indexes to leave alone
     */
    public static Split split(AbstractContainerMenu menu, Inventory inv, int scope, long lockedMask, Collection<Integer> ignored) {
        List<Slot> player = new ArrayList<>(), other = new ArrayList<>();
        boolean playerMenu = menu instanceof InventoryMenu;
        for (Slot s : menu.slots) {
            if (s.isFake() || !s.isActive() || ignored.contains(s.index)) continue;
            if (s.container == inv) {
                int c = s.getContainerSlot();
                if (isLocked(lockedMask, c)) continue;
                boolean row = c >= 9 && c < 36, hotbar = c >= 0 && c < 9;
                if (row || (hotbar && (scope == 2 || scope == 3))) player.add(s);
            } else if (!playerMenu && !(s.container instanceof ResultContainer) && !(s.container instanceof CraftingContainer)) {
                other.add(s);
            }
        }
        return new Split(player, dev.leivur.tidyup.compat.BackpackCompat.filter(menu, other));
    }

    public static boolean isLocked(long mask, int containerSlot) {
        int bit = containerSlot == 40 ? 36 : containerSlot;
        return bit >= 0 && bit < 64 && (mask & (1L << bit)) != 0;
    }
}
