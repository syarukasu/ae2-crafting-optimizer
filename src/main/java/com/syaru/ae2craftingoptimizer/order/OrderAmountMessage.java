package com.syaru.ae2craftingoptimizer.order;

import com.syaru.ae2craftingoptimizer.unified.BigOrders;
import java.math.BigInteger;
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

    public void handle(Supplier<NetworkEvent.Context> context) {
        ServerPlayer player = context.get().getSender();
        if (player != null && OrderAmounts.isOrder(amount)) {
            BigOrders.confirm(player, this);
        }
    }
}
