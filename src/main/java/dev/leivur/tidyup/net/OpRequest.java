package dev.leivur.tidyup.net;

import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S: one packet = one whole operation on the player's open menu.
 * {@code scope}: 0 = container side, 1 = player inventory (rows only), 2 = player inventory incl. hotbar,
 * 3 = container side with the hotbar counted as a destination.
 * For STACK_FILL / RESTOCK / TRANSFER the scope is the SOURCE side; items go to the other side.
 * {@code lockedMask}: bit i = player container slot i is locked (0-35, bit 36 = offhand).
 * {@code ignoredSlots}: menu slot indexes the policy asks us to leave alone.
 * {@code extractShulkers}: for stack/restock/transfer into the container, empty shulkers into it and fill
 * container shulkers that already hold an item; {@code shulkerExcludeUniform}: leave shulkers full of one item alone.
 * {@code containerId}: the menu id the client was looking at, so a stale request is dropped.
 */
public record OpRequest(int containerId, int op, int scope, int order, long lockedMask,
                        List<Integer> ignoredSlots, List<String> startItems, List<String> endItems, List<String> rules,
                        boolean extractShulkers, boolean shulkerExcludeUniform)
        implements CustomPacketPayload {
    public static final Type<OpRequest> TYPE = new Type<>(Identifier.fromNamespaceAndPath("tidyup", "request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpRequest> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, OpRequest::containerId,
            ByteBufCodecs.VAR_INT, OpRequest::op,
            ByteBufCodecs.VAR_INT, OpRequest::scope,
            ByteBufCodecs.VAR_INT, OpRequest::order,
            ByteBufCodecs.VAR_LONG, OpRequest::lockedMask,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(256)), OpRequest::ignoredSlots,
            ByteBufCodecs.stringUtf8(128).apply(ByteBufCodecs.list(64)), OpRequest::startItems,
            ByteBufCodecs.stringUtf8(128).apply(ByteBufCodecs.list(64)), OpRequest::endItems,
            ByteBufCodecs.stringUtf8(160).apply(ByteBufCodecs.list(128)), OpRequest::rules,
            ByteBufCodecs.BOOL, OpRequest::extractShulkers,
            ByteBufCodecs.BOOL, OpRequest::shulkerExcludeUniform,
            OpRequest::new);

    /** Request without the shulker pre-step. */
    public OpRequest(int containerId, int op, int scope, int order, long lockedMask,
                     List<Integer> ignoredSlots, List<String> startItems, List<String> endItems, List<String> rules) {
        this(containerId, op, scope, order, lockedMask, ignoredSlots, startItems, endItems, rules, false, false);
    }

    @Override
    public Type<OpRequest> type() { return TYPE; }
}
