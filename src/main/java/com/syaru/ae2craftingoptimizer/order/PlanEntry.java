package com.syaru.ae2craftingoptimizer.order;

import appeng.api.stacks.AEKey;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import java.math.BigInteger;
import java.util.Comparator;
import net.minecraft.network.RegistryFriendlyByteBuf;

/** One row of an exact plan summary: AE2's {@link CraftingPlanSummaryEntry} with BigInteger amounts. */
public record PlanEntry(AEKey what, BigInteger missing, BigInteger stored, BigInteger craft) {
    /** AE2's row order: most missing first, then most crafted, then most taken from storage. */
    public static final Comparator<PlanEntry> ORDER = Comparator.comparing(PlanEntry::missing)
            .thenComparing(PlanEntry::craft).thenComparing(PlanEntry::stored).reversed();

    /** The row for AE2's own table and packet, each amount saturated at {@link Long#MAX_VALUE}. */
    public CraftingPlanSummaryEntry toAe2() {
        return new CraftingPlanSummaryEntry(what, OrderAmounts.saturated(missing), OrderAmounts.saturated(stored),
                OrderAmounts.saturated(craft));
    }

    public void write(RegistryFriendlyByteBuf buffer) {
        AEKey.writeKey(buffer, what);
        BigWire.write(buffer, missing);
        BigWire.write(buffer, stored);
        BigWire.write(buffer, craft);
    }

    public static PlanEntry read(RegistryFriendlyByteBuf buffer) {
        AEKey what = AEKey.readKey(buffer);
        BigInteger missing = BigWire.read(buffer);
        BigInteger stored = BigWire.read(buffer);
        return new PlanEntry(what, missing, stored, BigWire.read(buffer));
    }
}
