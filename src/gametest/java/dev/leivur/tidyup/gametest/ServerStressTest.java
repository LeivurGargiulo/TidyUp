package dev.leivur.tidyup.gametest;

import dev.leivur.tidyup.TidyUp;
import dev.leivur.tidyup.logic.Op;
import dev.leivur.tidyup.logic.SortOrder;
import dev.leivur.tidyup.net.OpRequest;
import dev.leivur.tidyup.server.ServerConfig;
import dev.leivur.tidyup.server.SortService;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Headless dedicated-server test (./gradlew runServerTest). Runs every operation through the real handler on a
 * 6-row chest menu and checks item conservation, locks, ignored slots, ordering, merging and timing.
 * Exits 0 on success, 1 on failure.
 */
public class ServerStressTest implements ModInitializer {
    private static final Item[] TYPES = {Items.STONE, Items.DIRT, Items.COBBLESTONE, Items.OAK_LOG, Items.SAND,
            Items.GRAVEL, Items.COAL, Items.IRON_INGOT, Items.DIAMOND, Items.BREAD, Items.OAK_PLANKS,
            Items.IRON_SWORD, Items.APPLE, Items.TORCH};

    private int ticks;
    private boolean failed;
    private ServerPlayer player;
    private SimpleContainer chest;
    private ChestMenu menu;

    @Override
    public void onInitialize() {
        if (!Boolean.getBoolean("tidyup.servertest")) return;
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server) {
        if (++ticks != 40) return;
        try {
            player = FakePlayer.get(server.overworld());
            ServerConfig.get().cooldownTicks = 0;
            sortChest();
            customRules();
            backpack();
            hotbarSkipped();
            sortPlayerWithLocks();
            transferOps();
            refusals();
        } catch (Throwable t) {
            t.printStackTrace();
            fail("exception " + t);
        }
        log(failed ? "FAILED" : "ALL OK");
        server.halt(false);
        Runtime.getRuntime().halt(failed ? 1 : 0);
    }

    private void open(Random rnd, int stacks) {
        chest = new SimpleContainer(54);
        for (int i = 0; i < stacks; i++)
            chest.setItem(rnd.nextInt(54), new ItemStack(TYPES[rnd.nextInt(TYPES.length)], 1 + rnd.nextInt(30)));
        player.getInventory().clearContent();
        menu = ChestMenu.sixRows(77, player.getInventory(), chest);
        player.containerMenu = menu;
    }

    private OpRequest req(Op op, int scope, long mask, List<Integer> ignored) {
        return new OpRequest(menu.containerId, op.id, scope, SortOrder.RAW_ID.id, mask, ignored, List.of(), List.of(), List.of());
    }

    private void sortChest() {
        open(new Random(1), 70);
        Map<String, Long> before = count();
        long t0 = System.nanoTime();
        SortService.Result r = TidyUp.handle(player, req(Op.SORT, 0, 0L, List.of(53)));
        long us = (System.nanoTime() - t0) / 1000;
        log("sort chest: status=" + r.status() + " stacks=" + r.moved() + " in " + us + " us");
        check(r.status() == SortService.OK, "sort status " + r.status());
        check(count().equals(before), "sort lost/duplicated items: " + before + " vs " + count());
        // order: raw id ascending over slots 0..52, at most one partial stack per type
        int lastId = -1;
        Map<Item, Integer> partials = new TreeMap<>(java.util.Comparator.comparingInt(BuiltInRegistries.ITEM::getId));
        boolean seenEmpty = false;
        for (int i = 0; i < 53; i++) {
            ItemStack s = chest.getItem(i);
            if (s.isEmpty()) { seenEmpty = true; continue; }
            check(!seenEmpty, "gap before slot " + i);
            int id = BuiltInRegistries.ITEM.getId(s.getItem());
            check(id >= lastId, "slot " + i + " out of order");
            lastId = id;
            if (s.getCount() < s.getMaxStackSize()) partials.merge(s.getItem(), 1, Integer::sum);
        }
        partials.forEach((k, v) -> check(v == 1, "item " + k + " has " + v + " partial stacks"));
        check(us < 50_000, "sort too slow: " + us + " us");
    }

    private void customRules() {
        open(new Random(9), 60);
        chest.setItem(40, new ItemStack(Items.DIAMOND, 3));
        chest.setItem(41, new ItemStack(Items.BREAD, 4));
        Map<String, Long> before = count();
        OpRequest r = new OpRequest(menu.containerId, Op.SORT.id, 0, SortOrder.CUSTOM.id, 0L, List.of(), List.of(), List.of(),
                List.of("item:minecraft:bread", "tag:minecraft:logs", "mod:minecraft"));
        TidyUp.handle(player, r);
        check(count().equals(before), "custom sort not conserved");
        check(chest.getItem(0).is(Items.BREAD), "custom rule 1 (bread) not first: " + chest.getItem(0));
        boolean seenNonLog = false;
        for (int i = 1; i < 54 && !chest.getItem(i).isEmpty(); i++) {
            boolean log = chest.getItem(i).is(net.minecraft.tags.ItemTags.LOGS);
            if (!log && !chest.getItem(i).is(Items.BREAD)) seenNonLog = true;
            check(!(log && seenNonLog), "log after non-log at " + i);
        }
        log("custom rules ok");
    }

    /** Fake Traveler's Backpack menu: unsortable + memory slots and tool slots must stay untouched. */
    private void backpack() {
        player.getInventory().clearContent();
        var store = new SimpleContainer(27);
        var tools = new SimpleContainer(3);
        Random rnd = new Random(11);
        for (int i = 0; i < 27; i++) if (i % 3 != 0) store.setItem(i, new ItemStack(TYPES[rnd.nextInt(TYPES.length)], 1 + rnd.nextInt(30)));
        store.setItem(1, new ItemStack(Items.TORCH, 7));   // unsortable
        store.setItem(2, new ItemStack(Items.APPLE, 5));   // memory slot
        tools.setItem(0, new ItemStack(Items.IRON_SWORD));
        var wrapper = new com.tiviacz.travelersbackpack.inventory.BackpackWrapper();
        wrapper.unsortables.add(1);
        wrapper.memory.add(new com.mojang.datafixers.util.Pair<>(2, new com.mojang.datafixers.util.Pair<>(new ItemStack(Items.APPLE), false)));
        var m = new FakeBackpackMenu(88, wrapper, store, tools, player.getInventory());
        player.containerMenu = m;
        Map<String, Long> before = new TreeMap<>();
        for (int i = 0; i < 27; i++) add(before, store.getItem(i));
        for (int i = 0; i < 3; i++) add(before, tools.getItem(i));
        OpRequest r = new OpRequest(88, Op.SORT.id, 0, SortOrder.RAW_ID.id, 0L, List.of(), List.of(), List.of(), List.of());
        SortService.Result res = TidyUp.handle(player, r);
        check(res.status() == SortService.OK, "backpack sort status " + res.status());
        check(store.getItem(1).is(Items.TORCH) && store.getItem(1).getCount() == 7, "unsortable slot was touched");
        check(store.getItem(2).is(Items.APPLE) && store.getItem(2).getCount() == 5, "memory slot was touched");
        check(tools.getItem(0).is(Items.IRON_SWORD), "tool slot was touched");
        Map<String, Long> after = new TreeMap<>();
        for (int i = 0; i < 27; i++) add(after, store.getItem(i));
        for (int i = 0; i < 3; i++) add(after, tools.getItem(i));
        check(before.equals(after), "backpack sort not conserved");
        int last = -1;
        boolean gap = false;
        for (int i = 0; i < 27; i++) {
            if (i == 1 || i == 2) continue;
            ItemStack s = store.getItem(i);
            if (s.isEmpty()) { gap = true; continue; }
            check(!gap, "gap before backpack slot " + i);
            int id = BuiltInRegistries.ITEM.getId(s.getItem());
            check(id >= last, "backpack slot " + i + " out of order");
            last = id;
        }
        log("backpack compat ok");
    }

    private static final class FakeBackpackMenu extends com.tiviacz.travelersbackpack.inventory.menu.AbstractBackpackMenu {
        FakeBackpackMenu(int id, com.tiviacz.travelersbackpack.inventory.BackpackWrapper w, SimpleContainer store,
                         SimpleContainer tools, net.minecraft.world.entity.player.Inventory inv) {
            super(net.minecraft.world.inventory.MenuType.GENERIC_9x3, id, w);
            for (int i = 0; i < 27; i++) addSlot(new com.tiviacz.travelersbackpack.inventory.menu.slot.BackpackSlotItemHandler(store, i, 0, 0));
            for (int i = 0; i < 3; i++) addSlot(new net.minecraft.world.inventory.Slot(tools, i, 0, 0));
            for (int i = 9; i < 36; i++) addSlot(new net.minecraft.world.inventory.Slot(inv, i, 0, 0));
        }
    }

    /** Scope 0 never fills the hotbar; scope 3 (include hotbar) does once the rows are full. */
    private void hotbarSkipped() {
        open(new Random(21), 0);
        for (int i = 0; i < 54; i++) chest.setItem(i, new ItemStack(BuiltInRegistries.ITEM.byId(100 + i * 3), 1));
        var inv = player.getInventory();
        Map<String, Long> before = count();
        TidyUp.handle(player, req(Op.TRANSFER, 0, 0L, List.of()));
        for (int i = 0; i < 9; i++) check(inv.getItem(i).isEmpty(), "scope 0 put an item in hotbar slot " + i);
        check(count().equals(before), "transfer scope 0 not conserved");
        TidyUp.handle(player, req(Op.TRANSFER, 3, 0L, List.of()));
        boolean hot = false;
        for (int i = 0; i < 9; i++) hot |= !inv.getItem(i).isEmpty();
        check(hot, "scope 3 did not use the hotbar");
        check(count().equals(before), "transfer scope 3 not conserved");
        // sorting the player's rows (scope 1) never touches the hotbar either
        ItemStack h0 = inv.getItem(0).copy();
        TidyUp.handle(player, req(Op.SORT, 1, 0L, List.of()));
        check(ItemStack.matches(inv.getItem(0), h0), "sort scope 1 moved the hotbar");
        log("hotbar skip ok");
    }

    private void sortPlayerWithLocks() {
        open(new Random(2), 5);
        var inv = player.getInventory();
        Random rnd = new Random(3);
        for (int i = 0; i < 36; i++) inv.setItem(i, new ItemStack(TYPES[rnd.nextInt(TYPES.length)], 1 + rnd.nextInt(40)));
        ItemStack locked = inv.getItem(9).copy();
        ItemStack hotbar0 = inv.getItem(0).copy();
        Map<String, Long> before = count();
        SortService.Result r = TidyUp.handle(player, req(Op.SORT, 1, 1L << 9, List.of()));
        check(r.status() == SortService.OK, "player sort status " + r.status());
        check(ItemStack.matches(inv.getItem(9), locked), "locked slot 9 was moved");
        check(ItemStack.matches(inv.getItem(0), hotbar0), "hotbar touched with scope 1");
        check(count().equals(before), "player sort not conserved");
        log("sort player ok");
    }

    private void transferOps() {
        open(new Random(4), 20);
        var inv = player.getInventory();
        for (int i = 9; i < 36; i++) inv.setItem(i, new ItemStack(TYPES[i % TYPES.length], 20));
        Map<String, Long> before = count();
        SortService.Result r = TidyUp.handle(player, req(Op.STACK_FILL, 1, 0L, List.of()));
        check(count().equals(before), "stack fill not conserved");
        r = TidyUp.handle(player, req(Op.RESTOCK, 0, 0L, List.of()));
        check(count().equals(before), "restock not conserved");
        r = TidyUp.handle(player, req(Op.TRANSFER, 1, 0L, List.of()));
        check(count().equals(before), "transfer not conserved");
        boolean playerEmpty = true;
        for (int i = 9; i < 36; i++) playerEmpty &= inv.getItem(i).isEmpty();
        int freeChest = 0, left = 0;
        for (int i = 0; i < 54; i++) if (chest.getItem(i).isEmpty()) freeChest++;
        for (int i = 9; i < 36; i++) if (!inv.getItem(i).isEmpty()) left++;
        log("transfer: freeChest=" + freeChest + " rowsLeft=" + left);
        log("transfer: status=" + r.status() + " moved=" + r.moved() + " playerRowsEmpty=" + playerEmpty);
        check(r.moved() > 0, "transfer moved nothing");
    }

    private void refusals() {
        open(new Random(5), 10);
        SortService.Result r = TidyUp.handle(player,
                new OpRequest(menu.containerId + 1, Op.SORT.id, 0, 0, 0L, List.of(), List.of(), List.of(), List.of()));
        check(r.status() == SortService.REFUSED, "stale container id was not refused");
        r = TidyUp.handle(player, new OpRequest(menu.containerId, 99, 0, 0, 0L, List.of(), List.of(), List.of(), List.of()));
        check(r.status() == SortService.REFUSED, "unknown op was not refused");
        ServerConfig.get().blockedMenus.add(menu.getClass().getName());
        r = TidyUp.handle(player, req(Op.SORT, 0, 0L, List.of()));
        check(r.status() == SortService.REFUSED, "blocked menu was not refused");
        ServerConfig.get().blockedMenus.remove(menu.getClass().getName());
    }

    private Map<String, Long> count() {
        Map<String, Long> m = new TreeMap<>();
        for (int i = 0; i < chest.getContainerSize(); i++) add(m, chest.getItem(i));
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) add(m, inv.getItem(i));
        return m;
    }

    private static void add(Map<String, Long> m, ItemStack s) {
        if (!s.isEmpty()) m.merge(s.getItem().toString(), (long) s.getCount(), Long::sum);
    }

    private void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private void fail(String msg) {
        failed = true;
        System.out.println("[TidyUp test] FAIL: " + msg);
    }

    private static void log(String s) {
        System.out.println("[TidyUp test] " + s);
    }
}
