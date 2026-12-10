package com.syaru.ae2craftingoptimizer.order;

import java.math.BigInteger;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import com.syaru.ae2craftingoptimizer.AcoMod;

/** Server to client: put {@code amount} back into the field of the reopened amount menu {@code containerId}. */
public record AmountRestoreMessage(int containerId, BigInteger amount) implements CustomPacketPayload {
    public static final Type<AmountRestoreMessage> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(AcoMod.MOD_ID, "restore"));

    @Override
    public Type<AmountRestoreMessage> type() {
        return TYPE;
    }

    public void write(FriendlyByteBuf buffer) {
        BigWire.writeInt(buffer, containerId);
        BigWire.write(buffer, amount);
    }

    public static AmountRestoreMessage read(FriendlyByteBuf buffer) {
        int containerId = buffer.readInt();
        return new AmountRestoreMessage(containerId, BigWire.read(buffer));
    }

    public void handle(IPayloadContext context) {
        if (OrderAmounts.isOrder(amount)) {
            ClientOrders.acceptRestore(containerId, amount);
        }
    }
}
