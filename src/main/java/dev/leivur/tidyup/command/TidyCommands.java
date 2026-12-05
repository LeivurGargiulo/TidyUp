package dev.leivur.tidyup.command;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.leivur.tidyup.TidyUp;
import dev.leivur.tidyup.logic.Op;
import dev.leivur.tidyup.net.OpRequest;
import dev.leivur.tidyup.server.ServerConfig;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.InventoryMenu;

/**
 * /tidyup sort|fill|restock|transfer work for any player on the menu they have open (for players without the client
 * mod, no locks apply). /tidyup reload|show|enabled|cooldown are for operators (permission level 2).
 */
public final class TidyCommands {
    private TidyCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("tidyup");
        root.then(op("sort", Op.SORT)).then(op("fill", Op.STACK_FILL)).then(op("restock", Op.RESTOCK)).then(op("transfer", Op.TRANSFER));
        LiteralArgumentBuilder<CommandSourceStack> admin = Commands.literal("admin")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
        admin.then(Commands.literal("reload").executes(ctx -> {
            ServerConfig.load();
            ctx.getSource().sendSuccess(() -> Component.literal("TidyUp config reloaded."), true);
            return 1;
        }));
        admin.then(Commands.literal("show").executes(ctx -> {
            ServerConfig c = ServerConfig.get();
            ctx.getSource().sendSuccess(() -> Component.literal("enabled = " + c.enabled + ", cooldownTicks = " + c.cooldownTicks
                    + ", blockedMenus = " + c.blockedMenus.size()), false);
            return 1;
        }));
        admin.then(Commands.literal("enabled").then(Commands.argument("value", BoolArgumentType.bool()).executes(ctx -> {
            ServerConfig.get().enabled = BoolArgumentType.getBool(ctx, "value");
            ServerConfig.save();
            ctx.getSource().sendSuccess(() -> Component.literal("enabled = " + ServerConfig.get().enabled), true);
            return 1;
        })));
        admin.then(Commands.literal("cooldown").then(Commands.argument("ticks", IntegerArgumentType.integer(0, 200)).executes(ctx -> {
            ServerConfig.get().cooldownTicks = IntegerArgumentType.getInteger(ctx, "ticks");
            ServerConfig.save();
            ctx.getSource().sendSuccess(() -> Component.literal("cooldownTicks = " + ServerConfig.get().cooldownTicks), true);
            return 1;
        })));
        return root.then(admin);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> op(String name, Op op) {
        return Commands.literal(name).executes(ctx -> {
            ServerPlayer p = ctx.getSource().getPlayerOrException();
            // container side if a real container is open, otherwise the player's inventory
            int scope = p.containerMenu instanceof InventoryMenu ? 1 : 0;
            if (op != Op.SORT && scope == 1) {
                ctx.getSource().sendFailure(Component.literal("Open a container first."));
                return 0;
            }
            TidyUp.handle(p, new OpRequest(p.containerMenu.containerId, op.id, scope, 0, 0L,
                    List.of(), List.of(), List.of(), List.of()));
            return 1;
        });
    }
}
