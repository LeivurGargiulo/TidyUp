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
                Slot hovered = ((AbstractContainerScreenAccessor) acs).tidyup$hoveredSlot();
                if (hovered == null) return true;
                perform(mc, acs, Op.SORT, sideOf(mc, hovered), orderFor(event.modifiers() & 1, event.modifiers() & 2, event.modifiers() & 4));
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
                if (slot.hasItem()) {
                    if (ClientConfig.get().lockTintSlot) g.fill(x, y, x + 16, y + 16, 0x66D03030);
                    g.fill(x + 12, y, x + 16, y + 4, 0xFFD03030); // corner mark
                } else {
                    g.outline(x, y, 16, 16, 0xAAD03030); // reserved, empty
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
                    cfg.extractFromShulkers, cfg.shulkerExcludeUniform));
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
        record B(String label, String tip, Op op) {}
        boolean hasContainer = hasContainer(mc, screen.getMenu());
        MenuPolicy pol = policy(screen.getMenu());
        List<B> defs = new ArrayList<>();
        if (pol.buttonShown(Op.SORT)) defs.add(new B("S", "tidyup.button.sort", Op.SORT));
        if (hasContainer) {
            if (pol.buttonShown(Op.STACK_FILL)) defs.add(new B("F", "tidyup.button.fill", Op.STACK_FILL));
            if (pol.buttonShown(Op.RESTOCK)) defs.add(new B("R", "tidyup.button.restock", Op.RESTOCK));
            if (pol.buttonShown(Op.TRANSFER)) defs.add(new B("T", "tidyup.button.transfer", Op.TRANSFER));
        }
        int[] index = {0};
        for (B d : defs) {
            // with a container the buttons act on it (sort) or push player items into it (others)
            Button b = Button.builder(Component.literal(d.label()), btn -> perform(mc, screen, d.op(),
                            hasContainer && d.op() == Op.SORT ? containerScope() : playerScope(),
                            orderFor(mc.hasShiftDown() ? 1 : 0, mc.hasControlDown() ? 1 : 0,
                                    InputConstants.isKeyDown(InputConstants.KEY_LALT) ? 1 : 0)))
                    .size(BTN, BTN).tooltip(UiBridge.tooltip(d.tip(), d.op())).build();
            UiBridge.addButton(screen, "tidyup:" + d.op().name().toLowerCase(), "tidyup.screen_button." + d.op().name().toLowerCase(),
                    b, slotPos(screen, index[0]++, defs.size() + 1));
        }
        // gear: per-menu policy editor (which buttons, ignored slots, auto-sort)
        Button gear = Button.builder(Component.literal("\u2699"), btn ->
                        UiBridge.openPolicy(screen, screen.getMenu().getClass().getName(), screen.getTitle()))
                .size(BTN, BTN).tooltip(Tooltip.create(Component.translatable("tidyup.button.policy"))).build();
        UiBridge.addButton(screen, "tidyup:policy", "tidyup.screen_button.policy", gear, slotPos(screen, index[0], defs.size() + 1));
    }

    /**
     * Strip of buttons hugging the configured corner (default bottom-right) just outside the window edge,
     * following it every frame. Right/left corners stack vertically (or run horizontally below/above the
     * window when "horizontal buttons" is on); bottom corners grow upward so the first button is topmost.
     */
    private static java.util.function.Supplier<int[]> slotPos(Screen screen, int index, int count) {
        return () -> {
            AbstractContainerScreenAccessor win = (AbstractContainerScreenAccessor) screen;
            ClientConfig c = ClientConfig.get();
            int step = BTN + 2;
            int left = win.tidyup$leftPos(), top = win.tidyup$topPos();
            int right = left + win.tidyup$imageWidth(), bottom = top + win.tidyup$imageHeight();
            boolean isRight = c.buttonCorner == ClientConfig.ButtonCorner.TOP_RIGHT || c.buttonCorner == ClientConfig.ButtonCorner.BOTTOM_RIGHT;
            boolean isBottom = c.buttonCorner == ClientConfig.ButtonCorner.BOTTOM_RIGHT || c.buttonCorner == ClientConfig.ButtonCorner.BOTTOM_LEFT;
            int x, y;
            if (c.buttonsHorizontal) {
                // row just outside the top/bottom edge, flush with the chosen side
                x = isRight ? right - (count - index) * step + 2 : left + index * step;
                y = isBottom ? bottom + 2 : top - BTN - 2;
            } else {
                x = isRight ? right + 2 : left - BTN - 2;
                y = isBottom ? bottom - (count - index) * step + 2 : top + index * step;
            }
            return new int[]{x + c.buttonOffsetX, y + c.buttonOffsetY};
        };
    }
}
