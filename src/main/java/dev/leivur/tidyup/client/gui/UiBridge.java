package dev.leivur.tidyup.client.gui;

import dev.leivur.tidyup.logic.Op;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The only door from the rest of the mod into LeivurUI. Every method works without it (plain vanilla fallback),
 * so a server or client without leivurui never loads the classes that import it.
 */
public final class UiBridge {
    private UiBridge() {}

    public static boolean ui() { return FabricLoader.getInstance().isModLoaded("leivurui"); }

    public static void openOptions(Screen parent) {
        Minecraft mc = Minecraft.getInstance();
        if (!ui()) {
            notify(mc, Component.translatable("tidyup.needs_ui"), true);
            return;
        }
        mc.setScreenAndShow(OptionsScreen.create(parent));
    }

    public static void openPolicy(Screen parent, String menuClass, Component title) {
        Minecraft mc = Minecraft.getInstance();
        if (!ui()) {
            notify(mc, Component.translatable("tidyup.needs_ui"), true);
            return;
        }
        mc.setScreenAndShow(PolicyScreen.create(parent, menuClass, title));
    }

    public static Tooltip tooltip(String key, Op op) {
        if (ui()) return UiCalls.tooltip(key, op);
        return Tooltip.create(Component.translatable(key));
    }

    /** Toast with LeivurUI, otherwise the action-bar line. */
    public static void notify(Minecraft mc, Component message, boolean bad) {
        if (ui()) {
            UiCalls.toast(message, bad);
        } else if (mc.player != null) {
            mc.player.sendOverlayMessage(message);
        }
    }
}
