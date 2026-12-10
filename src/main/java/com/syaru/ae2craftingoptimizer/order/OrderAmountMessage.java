package com.syaru.ae2craftingoptimizer.order;

import com.syaru.ae2craftingoptimizer.unified.BigOrders;
import java.math.BigInteger;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import com.syaru.ae2craftingoptimizer.AcoMod;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client to server: confirm the open craft amount menu ({@code containerId}) with an amount beyond AE2's
 * int, exactly as typed ({@code =} subtracts what storage holds; shift starts without confirmation).
 */
public record OrderAmountMessage(int containerId, BigInteger amount, boolean subtractStored, boolean autoStart) implements CustomPacketPayload {
    public static final Type<OrderAmountMessage> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(AcoMod.MOD_ID, "amount"));

    @Override
    public Type<OrderAmountMessage> type() {
        return TYPE;
    }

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

    public void handle(IPayloadContext context) {

        if (context.player() instanceof ServerPlayer player && OrderAmounts.isOrder(amount)) {
            BigOrders.confirm(player, this);
        }
    }
}
