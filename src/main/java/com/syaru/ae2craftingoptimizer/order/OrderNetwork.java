package com.syaru.ae2craftingoptimizer.order;

import com.syaru.ae2craftingoptimizer.v3.config.AcoIds;
import java.util.Objects;
import java.util.function.BiConsumer;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * ACO's channel for orders beyond AE2's int: the amount (client to server), the exact plan summary and
 * the amount to restore (server to client). Either side may lack ACO: the channel then stays closed, the
 * client keeps AE2's int path, and the server sends nothing.
 */
public final class OrderNetwork {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            Objects.requireNonNull(ResourceLocation.tryBuild(AcoIds.MOD_ID, "order")), () -> VERSION,
            NetworkRegistry.acceptMissingOr(VERSION), NetworkRegistry.acceptMissingOr(VERSION));

    private OrderNetwork() {
    }

    /** Opens the channel; {@code confirm} is the server side of an order beyond AE2's int ({@link OrderAmountMessage}). */
    public static void register(BiConsumer<ServerPlayer, OrderAmountMessage> confirm) {
        CHANNEL.messageBuilder(OrderAmountMessage.class, 0, NetworkDirection.PLAY_TO_SERVER)
                .encoder(OrderAmountMessage::write).decoder(OrderAmountMessage::read)
                .consumerMainThread((message, context) -> message.handle(context, confirm)).add();
        CHANNEL.messageBuilder(PlanSummaryMessage.class, 1, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PlanSummaryMessage::write).decoder(PlanSummaryMessage::read)
                .consumerMainThread(PlanSummaryMessage::handle).add();
        CHANNEL.messageBuilder(AmountRestoreMessage.class, 2, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(AmountRestoreMessage::write).decoder(AmountRestoreMessage::read)
                .consumerMainThread(AmountRestoreMessage::handle).add();
    }

    /** Whether the other end of {@code connection} has this channel. */
    public static boolean present(Connection connection) {
        return connection != null && CHANNEL.isRemotePresent(connection);
    }

    public static void toServer(OrderAmountMessage message) {
        CHANNEL.sendToServer(message);
    }

    /** Sends {@code message} to {@code player} if their client has ACO. */
    public static void toPlayer(ServerPlayer player, Object message) {
        if (present(player.connection.connection)) {
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
        }
    }
}
