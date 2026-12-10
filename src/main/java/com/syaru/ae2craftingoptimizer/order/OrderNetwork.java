package com.syaru.ae2craftingoptimizer.order;

import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public final class OrderNetwork {
    private OrderNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(OrderAmountMessage.TYPE,
                StreamCodec.ofMember(OrderAmountMessage::write, OrderAmountMessage::read), OrderAmountMessage::handle);
        registrar.playToClient(PlanSummaryMessage.TYPE,
                StreamCodec.ofMember(PlanSummaryMessage::write, PlanSummaryMessage::read), PlanSummaryMessage::handle);
        registrar.playToClient(AmountRestoreMessage.TYPE,
                StreamCodec.ofMember(AmountRestoreMessage::write, AmountRestoreMessage::read),
                AmountRestoreMessage::handle);
    }

    public static boolean present(Connection connection) {
        return connection != null
                && NetworkRegistry.hasChannel(connection, ConnectionProtocol.PLAY, OrderAmountMessage.TYPE.id());
    }

    public static void toServer(OrderAmountMessage message) {
        PacketDistributor.sendToServer(message);
    }

    public static void toPlayer(ServerPlayer player, CustomPacketPayload message) {
        if (NetworkRegistry.hasChannel(player.connection, message.type().id())) {
            PacketDistributor.sendToPlayer(player, message);
        }
    }
}
