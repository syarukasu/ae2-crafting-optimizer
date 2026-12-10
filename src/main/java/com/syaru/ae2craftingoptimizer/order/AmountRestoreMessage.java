package com.syaru.ae2craftingoptimizer.order;

import java.math.BigInteger;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/** Server to client: put {@code amount} back into the field of the reopened amount menu {@code containerId}. */
public record AmountRestoreMessage(int containerId, BigInteger amount) {
    public void write(FriendlyByteBuf buffer) {
        BigWire.writeInt(buffer, containerId);
        BigWire.write(buffer, amount);
    }

    public static AmountRestoreMessage read(FriendlyByteBuf buffer) {
        int containerId = buffer.readInt();
        return new AmountRestoreMessage(containerId, BigWire.read(buffer));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        if (OrderAmounts.isOrder(amount)) {
            ClientOrders.acceptRestore(containerId, amount);
        }
    }
}
