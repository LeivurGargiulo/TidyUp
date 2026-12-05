package dev.leivur.tidyup.server;

import dev.leivur.tidyup.logic.Op;
import dev.leivur.tidyup.logic.ShulkerContents;
import dev.leivur.tidyup.logic.SlotScope;
import dev.leivur.tidyup.logic.SortOrder;
import dev.leivur.tidyup.logic.StackOrder;
import dev.leivur.tidyup.net.OpRequest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Executes an operation directly on the open menu's slots. Every operation is all-or-nothing:
 * it snapshots the touched slots and rolls back if item totals do not match afterwards.
 */
public final class SortService {
    public static final int OK = 0, NOTHING = 1, REFUSED = 2, FAILED = 3;

    public record Result(int status, int moved) {}

    private SortService() {}

    public static Result run(ServerPlayer player, OpRequest req) {
        AbstractContainerMenu menu = player.containerMenu;
        Op op = Op.byId(req.op());
        if (op == null || menu.containerId != req.containerId() || !menu.stillValid(player)) return new Result(REFUSED, 0);
        if (ServerConfig.get().blockedMenus.contains(menu.getClass().getName())) return new Result(REFUSED, 0);

        SlotScope.Split split = SlotScope.split(menu, player.getInventory(), req.scope(), req.lockedMask(), Set.copyOf(req.ignoredSlots()));
        List<Slot> src = split.source(req.scope());
        List<Slot> dst = split.target(req.scope());

        List<Slot> touched = new ArrayList<>(op == Op.SORT ? src : concat(src, dst));
        List<ItemStack> snapshot = new ArrayList<>();
        for (Slot s : touched) snapshot.add(s.getItem().copy());
        Map<String, Long> before = totals(touched);

        int moved;
        try {
            // shulkers are only ever filled, never emptied: loose items go into shulkers that already hold them
            int extracted = 0;
            if (req.useShulkers()) {
                if (op == Op.SORT) extracted = ShulkerPass.fill(player, src, src, req.shulkerExcludeUniform(), false, false);
                else if (op == Op.TO_SHULKERS) extracted = ShulkerPass.fill(player, src, dst, req.shulkerExcludeUniform(), true, false);
                else if (!SlotScope.containerSide(req.scope())) extracted = ShulkerPass.fill(player, src, dst, req.shulkerExcludeUniform(), false, op == Op.STACK_FILL);
            }
            moved = extracted + switch (op) {
                case SORT -> sort(player, src, req);
                case STACK_FILL -> move(player, src, dst, true, false) + unload(player, req, src, dst, true, false);
                case RESTOCK -> move(player, src, dst, false, true) + unload(player, req, src, dst, false, true);
                case TRANSFER -> move(player, src, dst, false, false);
                case TO_SHULKERS -> 0;
            };
            if (req.sortInside() && (op == Op.SORT || op == Op.TO_SHULKERS))
                ShulkerPass.sortInside(player, op == Op.SORT ? src : dst, SortOrder.byId(req.order()), req.startItems(), req.endItems(), req.rules());
        } catch (RuntimeException e) {
            dev.leivur.tidyup.TidyUp.LOGGER.error("Operation {} failed, rolling back", op, e);
            moved = -1;
        }
        if (moved < 0 || !before.equals(totals(touched))) {
            for (int i = 0; i < touched.size(); i++) touched.get(i).set(snapshot.get(i));
            menu.broadcastChanges();
            return new Result(FAILED, 0);
        }
        for (Slot s : touched) s.setChanged();
        menu.broadcastChanges();
        return new Result(moved == 0 ? NOTHING : OK, moved);
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        List<T> r = new ArrayList<>(a);
        r.addAll(b);
        return r;
    }

    private static Map<String, Long> totals(List<Slot> slots) {
        Map<String, Long> m = new HashMap<>();
        for (Slot s : slots) {
            ItemStack st = s.getItem();
            if (st.isEmpty()) continue;
            if (ShulkerContents.isShulker(st)) {
                // the box itself, without its contents (those change legitimately); contents are counted below
                ItemStack bare = st.copy();
                bare.remove(net.minecraft.core.component.DataComponents.CONTAINER);
                m.merge(st.getItem() + "#box#" + bare.getComponentsPatch().hashCode(), 1L, Long::sum);
                for (ItemStack in : ShulkerContents.read(st))
                    if (!in.isEmpty()) m.merge(in.getItem() + "#" + in.getComponentsPatch().hashCode(), (long) in.getCount(), Long::sum);
            } else {
                m.merge(st.getItem() + "#" + st.getComponentsPatch().hashCode(), (long) st.getCount(), Long::sum);
            }
        }
        return m;
    }

    // ---- sort ---------------------------------------------------------------------------------

    private static int sort(ServerPlayer player, List<Slot> slots, OpRequest req) {
        List<Slot> usable = new ArrayList<>();
        for (Slot s : slots) if (s.getItem().isEmpty() || s.mayPickup(player)) usable.add(s);

        List<ItemStack> pool = new ArrayList<>();
        for (Slot s : usable) {
            ItemStack st = s.getItem();
            if (!st.isEmpty()) pool.add(st.copy());
        }
        if (pool.isEmpty()) return 0;
        List<ItemStack> all = StackOrder.merge(pool);
        Comparator<ItemStack> cmp = StackOrder.comparator(SortOrder.byId(req.order()), it -> ItemRanks.creative(player, it), all, req.startItems(), req.endItems(), req.rules());
        List<ItemStack> merged = new ArrayList<>(), boxes = new ArrayList<>();
        for (ItemStack st : all) (ShulkerContents.isShulker(st) ? boxes : merged).add(st);
        merged.sort(cmp);
        // shulkers (empty and full) go last, grouped by what they hold
        boxes.sort(ShulkerPass.boxOrder(player, cmp));
        merged.addAll(boxes);

        for (Slot s : usable) s.set(ItemStack.EMPTY);
        ArrayDeque<ItemStack> queue = new ArrayDeque<>(merged);
        for (Slot s : usable) {
            if (queue.isEmpty()) break;
            ItemStack next = queue.peekFirst();
            if (!s.mayPlace(next)) continue;
            queue.pollFirst();
            int put = Math.min(next.getCount(), s.getMaxStackSize(next));
            s.set(next.copyWithCount(put));
            if (put < next.getCount()) queue.addFirst(next.copyWithCount(next.getCount() - put));
        }
        // anything left in the queue makes the totals check fail and triggers a rollback
        return merged.size();
    }

    // ---- stack fill / restock / transfer ---------------------------------------------------------

    /**
     * Moves items from src into dst. {@code fillOnly}: only top up existing partial stacks in dst.
     * {@code matchOnly}: only item types already present in dst. Returns items moved.
     */
    private static int move(ServerPlayer player, List<Slot> src, List<Slot> dst, boolean fillOnly, boolean matchOnly) {
        int moved = 0;
        for (Slot from : src) {
            ItemStack st = from.getItem();
            if (st.isEmpty() || !from.mayPickup(player)) continue;
            if (matchOnly && !containsType(dst, st)) continue;
            int before = st.getCount();
            ItemStack rest = st.copy();
            topUp(rest, dst);
            if (!fillOnly) fillEmpty(rest, dst); // empty slots (not for fill)
            int delta = before - rest.getCount();
            if (delta > 0) {
                from.set(rest.isEmpty() ? ItemStack.EMPTY : rest);
                moved += delta;
            }
        }
        return moved;
    }

    /** Opt-in exception to "shulkers are never emptied": fill/restock from the container side also pull from its shulkers. */
    private static int unload(ServerPlayer player, OpRequest req, List<Slot> src, List<Slot> dst, boolean fillOnly, boolean matchOnly) {
        if (!req.unloadShulkers() || !SlotScope.containerSide(req.scope())) return 0;
        return ShulkerPass.unload(player, src, dst, fillOnly, matchOnly, req.shulkerExcludeUniform());
    }

    /** Tops up partial stacks of the same item in {@code dst} with {@code rest}. */
    static void topUp(ItemStack rest, List<Slot> dst) {
        for (Slot to : dst) {
            if (rest.isEmpty()) break;
            ItemStack t = to.getItem();
            if (t.isEmpty() || !ItemStack.isSameItemSameComponents(t, rest)) continue;
            int room = Math.min(to.getMaxStackSize(t), t.getMaxStackSize()) - t.getCount();
            if (room <= 0 || !to.mayPlace(rest)) continue;
            int n = Math.min(room, rest.getCount());
            t.grow(n);
            rest.shrink(n);
        }
    }

    /** Puts {@code rest} into empty slots of {@code dst}. */
    static void fillEmpty(ItemStack rest, List<Slot> dst) {
        for (Slot to : dst) {
            if (rest.isEmpty()) break;
            if (!to.getItem().isEmpty() || !to.mayPlace(rest)) continue;
            int n = Math.min(rest.getCount(), to.getMaxStackSize(rest));
            to.set(rest.copyWithCount(n));
            rest.shrink(n);
        }
    }

    static boolean containsType(List<Slot> slots, ItemStack st) {
        for (Slot s : slots) if (!s.getItem().isEmpty() && s.getItem().getItem() == st.getItem()) return true;
        return false;
    }
}
