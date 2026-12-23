package com.syaru.ae2craftingoptimizer.order;

import java.math.BigInteger;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

/**
 * Client to server: confirm the open craft amount menu ({@code containerId}) with an amount beyond AE2's
 * int, exactly as typed ({@code =} subtracts what storage holds; shift starts without confirmation).
 */
public record OrderAmountMessage(int containerId, BigInteger amount, boolean subtractStored, boolean autoStart) {
    public void write(FriendlyByteBuf buffer) {
        BigWire.writeInt(buffer, containerId);
        BigWire.write(buffer, amount);
        BigWire.writeFlag(buffer, subtractStored);
        BigWire.writeFlag(buffer, autoStart);
    }

    public static OrderAmountMessage read(FriendlyByteBuf buffer) {
        int containerId = buffer.readInt();
        BigInteger amount = BigWire.read(buffer);
        boolean subtractStored = buffer.readBoolean();
        return new OrderAmountMessage(containerId, amount, subtractStored, buffer.readBoolean());
    }

    /** Hands the order to {@code confirm}, the server side ACO registered ({@link OrderNetwork#register}). */
    void handle(Supplier<NetworkEvent.Context> context, BiConsumer<ServerPlayer, OrderAmountMessage> confirm) {
        ServerPlayer player = context.get().getSender();
        if (player != null && OrderAmounts.isOrder(amount)) {
            confirm.accept(player, this);
        }
    }
}
