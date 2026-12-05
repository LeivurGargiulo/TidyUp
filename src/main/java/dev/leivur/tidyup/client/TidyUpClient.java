package dev.leivur.tidyup.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.leivur.tidyup.TidyUp;
import dev.leivur.tidyup.client.gui.UiBridge;
import dev.leivur.tidyup.logic.MenuPolicy;
import dev.leivur.tidyup.logic.Op;
import dev.leivur.tidyup.logic.SlotScope;
import dev.leivur.tidyup.logic.SortOrder;
import dev.leivur.tidyup.mixin.AbstractContainerScreenAccessor;
import dev.leivur.tidyup.net.OpRequest;
import dev.leivur.tidyup.net.OpResult;
import dev.leivur.tidyup.net.ServerInfo;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;

/** Keys, buttons and request sending. Heavy work is done by the server when it has the mod. */
public class TidyUpClient implements ClientModInitializer {
    private static final int BTN = 14;
    private static KeyMapping sortKey, fillKey, restockKey, transferKey, optionsKey;
    private static AbstractContainerScreen<?> autoScreen;
    private static int autoTicks;
    private static ClickOperator running;

    @Override
    public void onInitializeClient() {
        ClientConfig.load();
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(TidyUp.ID, "main"));
        sortKey = key("sort", cat);
        fillKey = key("fill", cat);
        restockKey = key("restock", cat);
        transferKey = key("transfer", cat);
        optionsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidyup.options",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_N, cat));
        LockGuard.lockKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidyup.lock",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_C, cat));
        LockGuard.bypassKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidyup.bypass",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_B, cat));

        ClientPlayNetworking.registerGlobalReceiver(ServerInfo.TYPE, (p, ctx) -> ctx.client().execute(() -> ClientState.setInfo(p)));
        ClientPlayNetworking.registerGlobalReceiver(OpResult.TYPE, (p, ctx) -> ctx.client().execute(() -> onResult(ctx.client(), p)));
        ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> { ClientState.reset(); ClientRanks.reset(); running = null; });

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            Screen screen = mc.gui.screen();
            while (sortKey.consumeClick()) fromKey(mc, screen, Op.SORT);
            while (fillKey.consumeClick()) fromKey(mc, screen, Op.STACK_FILL);
            while (restockKey.consumeClick()) fromKey(mc, screen, Op.RESTOCK);
            while (transferKey.consumeClick()) fromKey(mc, screen, Op.TRANSFER);
            while (optionsKey.consumeClick()) UiBridge.openOptions(screen);
            if (autoScreen != null && --autoTicks <= 0) {
                AbstractContainerScreen<?> a = autoScreen;
                autoScreen = null;
                if (mc.gui.screen() == a) perform(mc, a, Op.SORT, containerScope(), orderFor(0, 0, 0));
            }
            if (running != null) {
                if (!(screen instanceof AbstractContainerScreen<?>)) running = null;
                else {
                    running.tick(mc, ClientConfig.get().packetsPerTick);
                    if (running.isDone()) running = null;
                }
            }
        });

        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> acs) || screen instanceof CreativeModeInventoryScreen) return;
            addLockSupport(mc, acs);
            if (!applies(mc, acs.getMenu())) return;
            if (policy(acs.getMenu()).autoSort && hasContainer(mc, acs.getMenu())) {
                autoScreen = acs;
                autoTicks = Math.max(1, ClientConfig.get().autoOpDelay);
            }
            if (ClientConfig.get().showButtons) addButtons(mc, acs);
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> {
                if (!ClientConfig.get().middleClickSort || event.button() != InputConstants.MOUSE_BUTTON_MIDDLE) return true;
                AbstractContainerScreenAccessor win = (AbstractContainerScreenAccessor) acs;
                Slot hovered = win.tidyup$hoveredSlot();
                int side;
                if (hovered != null && !hovered.isFake() && hovered.isActive()) {
                    side = sideOf(mc, hovered);
                } else {
                    // not over a slot: anywhere inside the window sorts the container (or, without one, the inventory)
                    double mx = event.x(), my = event.y();
                    boolean inside = mx >= win.tidyup$leftPos() && mx <= win.tidyup$leftPos() + win.tidyup$imageWidth()
                            && my >= win.tidyup$topPos() && my <= win.tidyup$topPos() + win.tidyup$imageHeight();
                    if (!inside) return true;
                    side = hasContainer(mc, acs.getMenu()) ? containerScope() : playerScope();
                }
                perform(mc, acs, Op.SORT, side, orderFor(event.modifiers() & 1, event.modifiers() & 2, event.modifiers() & 4));
                return false;
            });
        });
    }

    /** Hold the lock key and left-click one of your slots to lock/unlock it; locked slots get a red overlay. */
    private static void addLockSupport(Minecraft mc, AbstractContainerScreen<?> acs) {
        ScreenMouseEvents.allowMouseClick(acs).register((s, event) -> {
            if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || !LockGuard.down(LockGuard.lockKey)) return true;
            Slot hovered = ((AbstractContainerScreenAccessor) acs).tidyup$hoveredSlot();
            if (hovered == null) return true;
            if (hovered.container != mc.player.getInventory()) {
                // container slot: toggle "ignored by TidyUp" in this menu's policy
                MenuPolicy pol = ClientConfig.get().policies.computeIfAbsent(acs.getMenu().getClass().getName(), k -> new MenuPolicy());
                if (!pol.ignoredSlots.remove(hovered.index)) pol.ignoredSlots.add(hovered.index);
                ClientConfig.save();
                return false;
            }
            LockStore.toggle(hovered.getContainerSlot());
            return false; // swallow so the item is not picked up
        });
        ScreenEvents.afterExtract(acs).register((s, g, mx, my, dt) -> {
            AbstractContainerScreenAccessor win = (AbstractContainerScreenAccessor) acs;
            MenuPolicy pol = policy(acs.getMenu());
            for (Slot slot : acs.getMenu().slots) {
                int x = win.tidyup$leftPos() + slot.x, y = win.tidyup$topPos() + slot.y;
                if (slot.container != mc.player.getInventory()) {
                    if (pol.ignoredSlots.contains(slot.index)) g.outline(x, y, 16, 16, 0xAA4090D0); // ignored by TidyUp
                    continue;
                }
                if (!LockStore.isLocked(slot.getContainerSlot())) continue;
                ClientConfig cc = ClientConfig.get();
                int mark = LockMark.argb(cc.lockMarkColor, cc.lockMarkOpacity);
                if (slot.hasItem()) {
                    if (cc.lockTintSlot) g.fill(x, y, x + 16, y + 16, (mark & 0x00FFFFFF) | ((((mark >>> 24) * 2 / 5) & 0xFF) << 24));
                    // corner mark: a filled circle
                    int rad = LockMark.clampRadius(cc.lockMarkRadius);
                    int cx = x + 16 - rad, cy = y + rad; // inside the slot's top-right corner
                    for (int dy = -rad; dy <= rad; dy++) {
                        int w = LockMark.halfWidth(dy, rad);
                        g.fill(cx - w, cy + dy, cx + w + 1, cy + dy + 1, mark);
                    }
                } else {
                    g.outline(x, y, 16, 16, (mark & 0x00FFFFFF) | ((((mark >>> 24) * 2 / 3) & 0xFF) << 24)); // reserved, empty
                }
            }
        });
    }

    private static KeyMapping key(String name, KeyMapping.Category cat) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.tidyup." + name,
                InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(), cat));
    }

    /** Menus where TidyUp must stay out of the way (client-side policy list). */
    private static boolean applies(Minecraft mc, AbstractContainerMenu menu) {
        return !policy(menu).isBlocked();
    }

    static MenuPolicy policy(AbstractContainerMenu menu) {
        return ClientConfig.get().policyFor(menu.getClass().getName());
    }

    private static boolean hasContainer(Minecraft mc, AbstractContainerMenu menu) {
        return !SlotScope.split(menu, mc.player.getInventory(), 2, 0L, List.of()).other().isEmpty();
    }

    private static SortOrder orderFor(int shift, int ctrl, int alt) {
        ClientConfig c = ClientConfig.get();
        if (shift != 0) return c.shiftSortOrder;
        if (ctrl != 0) return c.ctrlSortOrder;
        if (alt != 0) return c.altSortOrder;
        return c.sortOrder;
    }

    /** 0 = container side, 1/2 = player side (2 includes the hotbar). */
    private static int sideOf(Minecraft mc, Slot slot) {
        return slot.container == mc.player.getInventory() ? playerScope() : containerScope();
    }

    /** Container side as source; with "include hotbar" the hotbar also receives items. */
    private static int containerScope() { return ClientConfig.get().includeHotbar ? 3 : 0; }

    private static int playerScope() { return ClientConfig.get().includeHotbar ? 2 : 1; }

    private static void fromKey(Minecraft mc, Screen screen, Op op) {
        if (!(screen instanceof AbstractContainerScreen<?> acs) || mc.player == null || !applies(mc, acs.getMenu())) return;
        Slot hovered = ((AbstractContainerScreenAccessor) acs).tidyup$hoveredSlot();
        int side = hovered != null ? sideOf(mc, hovered) : playerScope();
        SortOrder order = orderFor(mc.hasShiftDown() ? 1 : 0, mc.hasControlDown() ? 1 : 0,
                InputConstants.isKeyDown(InputConstants.KEY_LALT) ? 1 : 0);
        perform(mc, acs, op, side, order);
    }

    /** Sends one request (fast path) or starts the click fallback. */
    public static void perform(Minecraft mc, AbstractContainerScreen<?> screen, Op op, int scope, SortOrder order) {
        AbstractContainerMenu menu = screen.getMenu();
        ClientConfig cfg = ClientConfig.get();
        MenuPolicy pol = policy(menu);
        if (!pol.keyAllowed(op)) return;
        List<Integer> ignored = new ArrayList<>(pol.ignoredSlots);
        if (ClientState.fastPath()) {
            ClientPlayNetworking.send(new OpRequest(menu.containerId, op.id, scope, order.id, LockStore.mask(),
                    ignored, cfg.startOverrideItems, cfg.endOverrideItems, cfg.customRules,
                    cfg.useShulkers, cfg.shulkerExcludeUniform, cfg.sortInsideShulkers, cfg.unloadShulkers));
            return;
        }
        if (!cfg.useClientFallback) {
            UiBridge.notify(mc, Component.translatable("tidyup.no_server"), true);
            return;
        }
        if (running != null || !menu.getCarried().isEmpty()) return;
        SlotScope.Split split = SlotScope.split(menu, mc.player.getInventory(), scope, LockStore.mask(), ignored);
        List<Slot> src = split.source(scope), dst = split.target(scope);
        if (src.isEmpty()) return;
        running = new ClickOperator(menu, op, src, dst, order);
    }

    private static void onResult(Minecraft mc, OpResult r) {
        if (mc.player == null) return;
        String key = switch (r.status()) {
            case 0 -> null;
            case 1 -> "tidyup.nothing";
            case 2 -> "tidyup.refused";
            default -> "tidyup.failed";
        };
        if (key != null) UiBridge.notify(mc, Component.translatable(key), r.status() >= 2);
    }

    private static void addButtons(Minecraft mc, AbstractContainerScreen<?> screen) {
        boolean hasContainer = hasContainer(mc, screen.getMenu());
        MenuPolicy pol = policy(screen.getMenu());
        if (hasContainer) {
            addContainerGrid(mc, screen, pol);
            if (dev.leivur.tidyup.compat.BackpackCompat.isBackpackMenu(screen.getMenu()) && pol.buttonShown(Op.SORT)) {
                // the backpack window is tall and its strip can sit far from the storage: a sort button on the window's top edge
                Button top = Button.builder(Component.literal("S"), btn -> perform(mc, screen, Op.SORT, containerScope(), currentOrder(mc)))
                        .size(ButtonLayout.WIDTH, ButtonLayout.HEIGHT).tooltip(UiBridge.tooltip("tidyup.button.sort", Op.SORT)).build();
                UiBridge.addButton(screen, "tidyup:sort_top", "tidyup.screen_button.sort_top", top, () -> {
                    AbstractContainerScreenAccessor win = (AbstractContainerScreenAccessor) screen;
                    ClientConfig c = ClientConfig.get();
                    int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth();
                    int x = Math.max(0, Math.min(win.tidyup$leftPos() + win.tidyup$imageWidth() - ButtonLayout.WIDTH, sw - ButtonLayout.WIDTH));
                    int y = Math.max(0, win.tidyup$topPos() - ButtonLayout.HEIGHT - 2);
                    return new int[]{x + offX(screen, c), y + offY(screen, c)};
                });
            }
            return;
        }
        List<Op> ops = new ArrayList<>();
        if (pol.buttonShown(Op.SORT)) ops.add(Op.SORT);
        int count = ops.size();
        int[] index = {0};
        for (Op op : ops) {
            Button b = Button.builder(Component.literal("S"), btn -> perform(mc, screen, op, playerScope(), currentOrder(mc)))
                    .size(BTN, BTN).tooltip(UiBridge.tooltip("tidyup.button.sort", op)).build();
            UiBridge.addButton(screen, "tidyup:" + op.name().toLowerCase(), "tidyup.screen_button." + op.name().toLowerCase(),
                    b, slotPos(screen, index[0]++, count + 1));
        }
        addGear(screen, slotPos(screen, index[0], count + 1));
    }

    /**
     * With a container open the buttons sit at the container's top-left corner, in rows:
     * S + gear, then container -> inventory (down arrow) F/R/T, then inventory -> container (up arrow) F/R/T.
     */
    private static void addContainerGrid(Minecraft mc, AbstractContainerScreen<?> screen, MenuPolicy pol) {
        // GRID: cells at the container's top-left. Any other corner: one strip along that corner, like the plain inventory.
        boolean grid = ClientConfig.get().buttonCorner == ClientConfig.ButtonCorner.GRID;
        boolean toShulkers = pol.buttonShown(Op.TO_SHULKERS) && hasShulkers(screen.getMenu());
        int total = (pol.buttonShown(Op.SORT) ? 1 : 0) + 1 + (toShulkers ? 1 : 0);
        for (Op o : new Op[]{Op.STACK_FILL, Op.RESTOCK, Op.TRANSFER}) if (pol.buttonShown(o)) total += 2;
        int[] seq = {0};
        final int count = total;
        java.util.function.BiFunction<Integer, Integer, java.util.function.Supplier<int[]>> at = (row, col) ->
                grid ? cell(screen, row, col) : slotPos(screen, seq[0]++, count, ButtonLayout.WIDTH, ButtonLayout.HEIGHT);
        if (pol.buttonShown(Op.SORT)) {
            Button b = Button.builder(Component.literal("S"), btn -> perform(mc, screen, Op.SORT, containerScope(), currentOrder(mc)))
                    .size(ButtonLayout.WIDTH, ButtonLayout.HEIGHT).tooltip(UiBridge.tooltip("tidyup.button.sort", Op.SORT)).build();
            UiBridge.addButton(screen, "tidyup:sort", "tidyup.screen_button.sort", b, at.apply(0, 0));
        }
        Op[] moves = {Op.STACK_FILL, Op.RESTOCK, Op.TRANSFER};
        String[] letters = {"F", "R", "T"};
        for (int i = 0; i < moves.length; i++) {
            Op op = moves[i];
            if (!pol.buttonShown(op)) continue;
            String name = op.name().toLowerCase();
            String tip = "tidyup.button." + (op == Op.STACK_FILL ? "fill" : name);
            Button down = Button.builder(Component.literal("\u2193" + letters[i]), btn -> perform(mc, screen, op, containerScope(), currentOrder(mc)))
                    .size(ButtonLayout.WIDTH, ButtonLayout.HEIGHT).tooltip(UiBridge.tooltip(tip + "_down", op)).build();
            UiBridge.addButton(screen, "tidyup:" + name + "_down", "tidyup.screen_button." + name + "_down", down, at.apply(1, i));
            Button up = Button.builder(Component.literal("\u2191" + letters[i]), btn -> perform(mc, screen, op, playerScope(), currentOrder(mc)))
                    .size(ButtonLayout.WIDTH, ButtonLayout.HEIGHT).tooltip(UiBridge.tooltip(tip, op)).build();
            UiBridge.addButton(screen, "tidyup:" + name, "tidyup.screen_button." + name, up, at.apply(2, i));
        }
        if (toShulkers) {
            Button b = Button.builder(Component.literal("\u2191\u25A3"), btn -> perform(mc, screen, Op.TO_SHULKERS, playerScope(), currentOrder(mc)))
                    .size(ButtonLayout.WIDTH, ButtonLayout.HEIGHT).tooltip(UiBridge.tooltip("tidyup.button.to_shulkers", Op.TO_SHULKERS)).build();
            UiBridge.addButton(screen, "tidyup:to_shulkers", "tidyup.screen_button.to_shulkers", b, at.apply(0, 2));
        }
        addGear(screen, at.apply(0, 1));
    }

    private static boolean hasShulkers(AbstractContainerMenu menu) {
        Minecraft mc = Minecraft.getInstance();
        for (Slot s : SlotScope.split(menu, mc.player.getInventory(), 2, 0L, List.of()).other())
            if (dev.leivur.tidyup.logic.ShulkerContents.isShulker(s.getItem())) return true;
        return false;
    }

    /** Extra shift of the buttons; backpack windows have their own on top (their addon toggles sit in the corner). */
    private static int offX(Screen screen, ClientConfig c) {
        return c.buttonOffsetX + (isBackpack(screen) ? c.backpackButtonOffsetX : 0);
    }

    private static int offY(Screen screen, ClientConfig c) {
        return c.buttonOffsetY + (isBackpack(screen) ? c.backpackButtonOffsetY : 0);
    }

    private static boolean isBackpack(Screen screen) {
        return screen instanceof AbstractContainerScreen<?> a && dev.leivur.tidyup.compat.BackpackCompat.isBackpackMenu(a.getMenu());
    }

    private static java.util.function.Supplier<int[]> cell(Screen screen, int row, int col) {
        return () -> {
            AbstractContainerScreenAccessor win = (AbstractContainerScreenAccessor) screen;
            ClientConfig c = ClientConfig.get();
            int[] p = ButtonLayout.cell(win.tidyup$leftPos(), win.tidyup$topPos(), row, col);
            return new int[]{p[0] + offX(screen, c), p[1] + offY(screen, c)};
        };
    }

    private static SortOrder currentOrder(Minecraft mc) {
        return orderFor(mc.hasShiftDown() ? 1 : 0, mc.hasControlDown() ? 1 : 0,
                InputConstants.isKeyDown(InputConstants.KEY_LALT) ? 1 : 0);
    }

    /** Gear: per-menu policy editor (which buttons, ignored slots, auto-sort). */
    private static void addGear(Screen screen, java.util.function.Supplier<int[]> pos) {
        AbstractContainerScreen<?> acs = (AbstractContainerScreen<?>) screen;
        Button gear = Button.builder(Component.literal("\u2699"), btn ->
                        UiBridge.openPolicy(screen, acs.getMenu().getClass().getName(), screen.getTitle()))
                .size(BTN, BTN).tooltip(Tooltip.create(Component.translatable("tidyup.button.policy"))).build();
        UiBridge.addButton(screen, "tidyup:policy", "tidyup.screen_button.policy", gear, pos);
    }

    /**
     * Strip of buttons hugging the configured corner (default bottom-right) just outside the window edge,
     * following it every frame. Right/left corners stack vertically (or run horizontally below/above the
     * window when "horizontal buttons" is on); bottom corners grow upward so the first button is topmost.
     */
    private static java.util.function.Supplier<int[]> slotPos(Screen screen, int index, int count) {
        return slotPos(screen, index, count, BTN, BTN);
    }

    private static java.util.function.Supplier<int[]> slotPos(Screen screen, int index, int count, int bw, int bh) {
        return () -> {
            AbstractContainerScreenAccessor win = (AbstractContainerScreenAccessor) screen;
            ClientConfig c = ClientConfig.get();
            int step = (c.buttonsHorizontal ? bw : bh) + 2;
            int left = win.tidyup$leftPos(), top = win.tidyup$topPos();
            int right = left + win.tidyup$imageWidth(), bottom = top + win.tidyup$imageHeight();
            ClientConfig.ButtonCorner corner = c.buttonCorner == ClientConfig.ButtonCorner.GRID ? ClientConfig.ButtonCorner.BOTTOM_RIGHT : c.buttonCorner;
            boolean isRight = corner == ClientConfig.ButtonCorner.TOP_RIGHT || corner == ClientConfig.ButtonCorner.BOTTOM_RIGHT;
            boolean isBottom = corner == ClientConfig.ButtonCorner.BOTTOM_RIGHT || corner == ClientConfig.ButtonCorner.BOTTOM_LEFT;
            int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth(), sh = Minecraft.getInstance().getWindow().getGuiScaledHeight();
            int x, y;
            if (c.buttonsHorizontal) {
                // row just outside the top/bottom edge, flush with the chosen side; the whole row stays on screen
                int startX = isRight ? right - count * step + 2 : left;
                startX = Math.max(0, Math.min(startX, sw - count * step));
                x = startX + index * step;
                y = Math.max(0, Math.min(isBottom ? bottom + 2 : top - bh - 2, sh - bh));
            } else {
                int startY = isBottom ? bottom - count * step + 2 : top;
                startY = Math.max(0, Math.min(startY, sh - count * step));
                y = startY + index * step;
                x = Math.max(0, Math.min(isRight ? right + 2 : left - bw - 2, sw - bw));
            }
            return new int[]{x + offX(screen, c), y + offY(screen, c)};
        };
    }
}
