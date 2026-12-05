package dev.leivur.tidyup.client.gui;

import dev.leivur.tidyup.client.ClientConfig;
import dev.leivur.tidyup.logic.MenuPolicy;
import dev.leivur.tidyup.logic.Op;
import dev.leivur.ui.config.ConfigBuilder;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Editor for one menu class: which operations show a button or work at all, ignored slots, auto-sort. */
final class PolicyScreen {
    private PolicyScreen() {}

    static Screen create(Screen parent, String menuClass, Component title) {
        MenuPolicy p = ClientConfig.get().policies.computeIfAbsent(menuClass, k -> new MenuPolicy());
        List<MenuPolicy.Mode> modes = List.of(MenuPolicy.Mode.values());
        ConfigBuilder b = ConfigBuilder.create(Component.translatable("tidyup.policy.title", title)).onSave(ClientConfig::save)
                .section("Operations");
        for (Op op : Op.values()) {
            b.choice(Component.translatable("tidyup.op." + op.name().toLowerCase()), modes, () -> p.of(op), m -> p.set(op, m),
                    MenuPolicy.Mode.KEYBIND_BUTTON, m -> Component.translatable("tidyup.mode." + m.name().toLowerCase()));
        }
        b.section("Behavior")
                .toggle("Sort when opened", () -> p.autoSort, v -> p.autoSort = v, false)
                .tooltip("Sorts the container side right after the menu opens")
                .text("Ignored slots", () -> join(p.ignoredSlots), v -> p.ignoredSlots = parse(v), "", 200)
                .tooltip("Menu slot numbers, comma separated. Or hold the lock key and click a container slot to toggle it.")
                .section("Menu")
                .text("Menu class", () -> menuClass, v -> {}, menuClass, 300)
                .action("Forget this menu (use defaults)", () -> {
                    ClientConfig.get().policies.remove(menuClass);
                    ClientConfig.save();
                });
        return b.build(parent);
    }

    private static String join(TreeSet<Integer> set) {
        StringBuilder sb = new StringBuilder();
        for (int i : set) sb.append(sb.isEmpty() ? "" : ",").append(i);
        return sb.toString();
    }

    private static TreeSet<Integer> parse(String text) {
        TreeSet<Integer> out = new TreeSet<>();
        for (String part : text.split("[,\\s]+")) {
            try {
                int v = Integer.parseInt(part.trim());
                if (v >= 0 && v < 1000) out.add(v);
            } catch (NumberFormatException ignored) {
                // skip junk
            }
        }
        return out;
    }
}
