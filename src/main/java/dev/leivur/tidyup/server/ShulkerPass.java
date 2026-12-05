package dev.leivur.tidyup.server;

import dev.leivur.tidyup.logic.ShulkerContents;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Shulker-aware step run before stack fill / restock / transfer, player side -> chest side. Runs inside the same
 * snapshot/rollback as the op.
 * <ol>
 *   <li>A: what the player's shulkers hold moves out to the chest when the chest already has that
 *       item loose. Anything that does not fit stays in the shulker.</li>
 *   <li>B: loose items of the player go into a chest shulker that already holds that item, once the chest's own
 *       loose stacks of it are topped up.</li>
 * </ol>
 */
final class ShulkerPass {
    private ShulkerPass() {}

    static int apply(ServerPlayer player, List<Slot> playerSlots, List<Slot> chestSlots, boolean excludeUniform, boolean fillOnly) {
        List<Slot> chestShulkers = shulkers(player, chestSlots, excludeUniform);
        List<Slot> playerShulkers = shulkers(player, playerSlots, excludeUniform);
        if (chestShulkers.isEmpty() && playerShulkers.isEmpty()) return 0;
        int moved = 0;

        // A) the player's shulkers -> chest. (Chest shulkers are not moved here: they already are in the container,
        // their contents only come out when the container is sorted, see sortExtract.)
        moved += extract(playerShulkers, chestSlots, fillOnly);

        // B) loose player items -> chest shulkers that already hold them
        for (Slot from : playerSlots) {
            ItemStack st = from.getItem();
            if (st.isEmpty() || !from.mayPickup(player) || !st.getItem().canFitInsideContainerItems()) continue;
            ItemStack rest = st.copy();
            for (Slot sh : chestShulkers) {
                if (rest.isEmpty()) break;
                ItemStack box = sh.getItem();
                NonNullList<ItemStack> inner = ShulkerContents.read(box);
                if (inner.stream().noneMatch(s -> ItemStack.isSameItemSameComponents(s, rest))) continue;
                // the chest's own loose stacks come first
                SortService.topUp(rest, chestSlots);
                if (rest.isEmpty()) break;
                int before = rest.getCount();
                insert(inner, rest, fillOnly);
                if (rest.getCount() != before) {
                    ShulkerContents.write(box, inner);
                    sh.setChanged();
                }
            }
            int done = st.getCount() - rest.getCount();
            if (done > 0) {
                from.set(rest.isEmpty() ? ItemStack.EMPTY : rest);
                moved += done;
            }
        }
        return moved;
    }

    /**
     * Sort pre-step: inside the sorted slots, what a shulker holds comes out when the same item is loose among
     * those slots. Nothing leaves the slot set; what does not fit stays in the shulker.
     */
    static int sortExtract(ServerPlayer player, List<Slot> slots, boolean excludeUniform) {
        // same slot set the sort itself works on: empty or pickable
        List<Slot> usable = new ArrayList<>();
        for (Slot s : slots) if (s.getItem().isEmpty() || s.mayPickup(player)) usable.add(s);
        return extract(shulkers(player, usable, excludeUniform), usable, false);
    }

    private static int extract(List<Slot> shulkerSlots, List<Slot> target, boolean fillOnly) {
        int moved = 0;
        for (Slot sh : shulkerSlots) {
            ItemStack box = sh.getItem();
            NonNullList<ItemStack> inner = ShulkerContents.read(box);
            boolean changed = false;
            for (int i = 0; i < inner.size(); i++) {
                ItemStack in = inner.get(i);
                if (in.isEmpty() || !hasLoose(target, in)) continue;
                ItemStack rest = in.copy();
                SortService.topUp(rest, target);
                if (!fillOnly) SortService.fillEmpty(rest, target);
                int done = in.getCount() - rest.getCount();
                if (done <= 0) continue;
                inner.set(i, rest.isEmpty() ? ItemStack.EMPTY : rest);
                moved += done;
                changed = true;
            }
            if (changed) {
                ShulkerContents.write(box, inner);
                sh.setChanged();
            }
        }
        return moved;
    }

    private static List<Slot> shulkers(ServerPlayer player, List<Slot> slots, boolean excludeUniform) {
        List<Slot> out = new ArrayList<>();
        for (Slot s : slots) {
            ItemStack st = s.getItem();
            if (!ShulkerContents.isShulker(st) || !s.mayPickup(player)) continue;
            if (excludeUniform && ShulkerContents.isUniformFull(st)) continue;
            out.add(s);
        }
        return out;
    }

    /** A loose (not shulker-held) stack of the same item and components. */
    private static boolean hasLoose(List<Slot> slots, ItemStack st) {
        for (Slot s : slots) {
            ItemStack t = s.getItem();
            if (!t.isEmpty() && !ShulkerContents.isShulker(t) && ItemStack.isSameItemSameComponents(t, st)) return true;
        }
        return false;
    }

    /** Partial stacks first, then empty slots (not for stack fill); whatever does not fit stays in {@code rest}. */
    private static void insert(NonNullList<ItemStack> inner, ItemStack rest, boolean fillOnly) {
        for (ItemStack t : inner) {
            if (rest.isEmpty()) return;
            if (t.isEmpty() || !ItemStack.isSameItemSameComponents(t, rest)) continue;
            int n = Math.min(t.getMaxStackSize() - t.getCount(), rest.getCount());
            if (n <= 0) continue;
            t.grow(n);
            rest.shrink(n);
        }
        if (fillOnly) return;
        for (int i = 0; i < inner.size() && !rest.isEmpty(); i++) {
            if (!inner.get(i).isEmpty()) continue;
            int n = Math.min(rest.getCount(), rest.getMaxStackSize());
            inner.set(i, rest.copyWithCount(n));
            rest.shrink(n);
        }
    }
}
