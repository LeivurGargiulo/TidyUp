package dev.leivur.tidyup.client.gui;

import dev.leivur.tidyup.client.ClientConfig;
import dev.leivur.tidyup.client.LockStore;
import dev.leivur.tidyup.logic.SortOrder;
import dev.leivur.ui.config.ConfigBuilder;
import dev.leivur.ui.dialog.ConfirmDialog;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Main options screen (also the Mod Menu config screen). */
public final class OptionsScreen {
    private OptionsScreen() {}

    public static Screen create(Screen parent) {
        ClientConfig c = ClientConfig.get();
        Minecraft mc = Minecraft.getInstance();
        Screen[] self = new Screen[1];
        List<SortOrder> orders = List.of(SortOrder.values());
        ConfigBuilder b = ConfigBuilder.create("TidyUp").onSave(ClientConfig::save)
                .section("Sorting")
                .choice("Sort order", orders, () -> c.sortOrder, v -> c.sortOrder = v, SortOrder.CREATIVE, OptionsScreen::name)
                .choice("Shift sort order", orders, () -> c.shiftSortOrder, v -> c.shiftSortOrder = v, SortOrder.QUANTITY, OptionsScreen::name)
                .choice("Ctrl sort order", orders, () -> c.ctrlSortOrder, v -> c.ctrlSortOrder = v, SortOrder.ALPHABET, OptionsScreen::name)
                .choice("Alt sort order", orders, () -> c.altSortOrder, v -> c.altSortOrder = v, SortOrder.RAW_ID, OptionsScreen::name)
                .toggle("Include hotbar", () -> c.includeHotbar, v -> c.includeHotbar = v, false)
                .tooltip("Off (default): the hotbar is never sorted, filled or used as a destination. On: it is treated like the inventory rows.")
                .toggle("Middle-click sorts", () -> c.middleClickSort, v -> c.middleClickSort = v, true)
                .action("Edit custom sort rules...", () -> mc.setScreenAndShow(
                        StringListScreen.create(self[0], Component.translatable("tidyup.rules.title"), c.customRules, ClientConfig::save, true)))
                .action("Items always first...", () -> mc.setScreenAndShow(
                        StringListScreen.create(self[0], Component.translatable("tidyup.start.title"), c.startOverrideItems, ClientConfig::save, false)))
                .action("Items always last...", () -> mc.setScreenAndShow(
                        StringListScreen.create(self[0], Component.translatable("tidyup.end.title"), c.endOverrideItems, ClientConfig::save, false)))
                .section("Buttons")
                .toggle("Show buttons", () -> c.showButtons, v -> c.showButtons = v, true)
                .toggle("Horizontal buttons", () -> c.buttonsHorizontal, v -> c.buttonsHorizontal = v, false)
                .toggle("Replace Traveler's Backpack sorting", () -> c.replaceBackpackSort, v -> c.replaceBackpackSort = v, true)
                .tooltip("Hides the backpack's own sort buttons. TidyUp respects its unsortable and reserved slots.")
                .action("Menu policies...", () -> mc.setScreenAndShow(PoliciesScreen.create(self[0])))
                .section("Speed")
                .toggle("Click fallback", () -> c.useClientFallback, v -> c.useClientFallback = v, true)
                .tooltip("Without TidyUp on the server, do the work with click packets")
                .integer("Packets per tick", () -> c.packetsPerTick, v -> c.packetsPerTick = v, 6, 1, 200)
                .integer("Auto-sort delay (ticks)", () -> c.autoOpDelay, v -> c.autoOpDelay = v, 2, 1, 20)
                .section("Locks")
                .action("Clear all locks in this world", () -> ConfirmDialog.open(self[0], "Clear locks",
                        "Unlock every slot in this world/server?", "Clear", true, LockStore::clear));
        self[0] = b.build(parent);
        return self[0];
    }

    private static Component name(SortOrder o) {
        return Component.translatable("tidyup.order." + o.name().toLowerCase());
    }
}
