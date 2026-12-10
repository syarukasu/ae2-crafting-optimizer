package com.syaru.ae2craftingoptimizer.order;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import com.syaru.ae2craftingoptimizer.AcoMod;

/** Server to client: the exact summary of the plan of confirm menu {@code containerId}. */
public record PlanSummaryMessage(int containerId, PlanSummary summary) implements CustomPacketPayload {
    public static final Type<PlanSummaryMessage> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(AcoMod.MOD_ID, "plan"));

    @Override
    public Type<PlanSummaryMessage> type() {
        return TYPE;
    }

    public void write(RegistryFriendlyByteBuf buffer) {
        BigWire.writeInt(buffer, containerId);
        summary.write(buffer);
    }

    public static PlanSummaryMessage read(RegistryFriendlyByteBuf buffer) {
        int containerId = buffer.readInt();
        return new PlanSummaryMessage(containerId, PlanSummary.read(buffer));
    }

    public void handle(IPayloadContext context) {
        ClientOrders.acceptPlan(containerId, summary);
    }
}
