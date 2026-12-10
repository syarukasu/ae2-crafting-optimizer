package com.syaru.ae2craftingoptimizer.order;

import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

/** Server to client: the exact summary of the plan of confirm menu {@code containerId}. */
public record PlanSummaryMessage(int containerId, PlanSummary summary) {
    public void write(FriendlyByteBuf buffer) {
        BigWire.writeInt(buffer, containerId);
        summary.write(buffer);
    }

    public static PlanSummaryMessage read(FriendlyByteBuf buffer) {
        int containerId = buffer.readInt();
        return new PlanSummaryMessage(containerId, PlanSummary.read(buffer));
    }

    public void handle(Supplier<NetworkEvent.Context> context) {
        ClientOrders.acceptPlan(containerId, summary);
    }
}
