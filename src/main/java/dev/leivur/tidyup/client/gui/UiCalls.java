package dev.leivur.tidyup.client.gui;

import dev.leivur.tidyup.logic.Op;
import dev.leivur.ui.feedback.Toasts;
import dev.leivur.ui.feedback.Tooltips;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Direct LeivurUI calls. Only reached through {@link UiBridge} after checking the mod is loaded. */
final class UiCalls {
    private UiCalls() {}

    static Tooltip tooltip(String key, Op op) {
        Tooltips.Builder b = Tooltips.builder().title(Component.translatable(key + ".title").getString())
                .line(Component.translatable(key + ".line").getString());
        if (op == Op.SORT) b.hint(Component.translatable("tidyup.tip.sort_modifiers").getString());
        return b.build();
    }

    static void addButton(net.minecraft.client.gui.screens.Screen screen, String id, String nameKey,
                          net.minecraft.client.gui.components.AbstractWidget button,
                          java.util.function.Supplier<int[]> defaultPos) {
        dev.leivur.ui.overlay.ScreenButtons.add(screen, id, Component.translatable(nameKey), button, defaultPos);
    }

    static void toast(Component message, boolean bad) {
        Component title = Component.literal("TidyUp");
        if (bad) Toasts.warn(title, message); else Toasts.info(title, message);
    }
}
