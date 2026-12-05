package dev.leivur.tidyup.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/** Server master config: config/tidyup-server.json. A broken file is never overwritten. */
public final class ServerConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static ServerConfig current = new ServerConfig();

    public boolean enabled = true;
    public int cooldownTicks = 2;
    /** Menu class names (fully qualified) where TidyUp never acts. */
    public List<String> blockedMenus = new ArrayList<>(List.of(
            "com.simibubi.create.content.equipment.toolbox.ToolboxMenu",
            "com.tiviacz.travelersbackpack.inventory.menu.BackpackSettingsMenu",
            "com.tom.storagemod.menu.CraftingTerminalMenu",
            "com.tom.storagemod.menu.StorageTerminalMenu"));

    public static ServerConfig get() { return current; }

    public static void save() {
        try {
            Files.writeString(FabricLoader.getInstance().getConfigDir().resolve("tidyup-server.json"), GSON.toJson(current));
        } catch (Exception e) {
            dev.leivur.tidyup.TidyUp.LOGGER.error("Could not save server config", e);
        }
    }

    public static void load() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("tidyup-server.json");
        try {
            if (Files.exists(file)) {
                ServerConfig c = GSON.fromJson(Files.readString(file), ServerConfig.class);
                if (c != null) current = c;
            } else {
                Files.writeString(file, GSON.toJson(current));
            }
        } catch (Exception e) {
            dev.leivur.tidyup.TidyUp.LOGGER.error("Could not read {}; keeping defaults and NOT overwriting it", file, e);
        }
    }
}
