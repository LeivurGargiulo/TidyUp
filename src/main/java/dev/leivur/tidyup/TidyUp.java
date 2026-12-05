package dev.leivur.tidyup;

import dev.leivur.tidyup.net.OpRequest;
import dev.leivur.tidyup.net.OpResult;
import dev.leivur.tidyup.net.ServerInfo;
import dev.leivur.tidyup.server.ServerConfig;
import dev.leivur.tidyup.server.SortService;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;

public class TidyUp implements ModInitializer {
    public static final String ID = "tidyup";
    public static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ID);
    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();

    @Override
    public void onInitialize() {
        ServerConfig.load();
        PayloadTypeRegistry.serverboundPlay().register(OpRequest.TYPE, OpRequest.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(OpResult.TYPE, OpResult.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ServerInfo.TYPE, ServerInfo.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(OpRequest.TYPE, (payload, ctx) ->
                ctx.server().execute(() -> handle(ctx.player(), payload)));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer p = handler.getPlayer();
            if (ServerPlayNetworking.canSend(p, ServerInfo.TYPE)) {
                ServerConfig c = ServerConfig.get();
                ServerPlayNetworking.send(p, new ServerInfo(c.enabled, c.cooldownTicks));
            }
        });
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, environment) ->
                dispatcher.register(dev.leivur.tidyup.command.TidyCommands.build()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> COOLDOWN.remove(handler.getPlayer().getUUID()));
    }

    /** Validates and runs a request; always answers a client that has the mod. */
    public static SortService.Result handle(ServerPlayer player, OpRequest req) {
        ServerConfig cfg = ServerConfig.get();
        SortService.Result r;
        long now = player.level().getGameTime();
        Long until = COOLDOWN.get(player.getUUID());
        if (!cfg.enabled || !player.isAlive() || player.isSpectator() || (until != null && now < until)) {
            r = new SortService.Result(SortService.REFUSED, 0);
        } else {
            COOLDOWN.put(player.getUUID(), now + cfg.cooldownTicks);
            r = SortService.run(player, req);
        }
        if (ServerPlayNetworking.canSend(player, OpResult.TYPE)) {
            ServerPlayNetworking.send(player, new OpResult(req.op(), r.status(), r.moved()));
        }
        return r;
    }
}
