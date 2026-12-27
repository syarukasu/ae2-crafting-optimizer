package com.syaru.ae2craftingoptimizer.order;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.menu.me.crafting.CraftingPlanSummary;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;

/**
 * An exact plan summary for the confirm screen: the requested amount, the plan's bytes and AE2's rows
 * (from storage, missing, to craft) as BigIntegers, built from a {@link BigPlan} as AE2 builds its
 * {@code CraftingPlanSummary} from a job. A plan that relies on emitted items, or that was not finished (cancelled or stale),
 * cannot start and shows as a simulation.
 */
public record PlanSummary(AEKey what, BigInteger requested, BigInteger bytes, boolean simulation,
        List<PlanEntry> entries) {
    /** The most rows read from the wire. */
    public static final int MAX_ENTRIES = 1 << 20;
    private static final int MISSING = 0;
    private static final int STORED = 1;
    private static final int CRAFT = 2;

    public static PlanSummary of(BigPlan plan) {
        Object2ObjectLinkedOpenHashMap<AEKey, BigInteger[]> rows = new Object2ObjectLinkedOpenHashMap<>();
        BigPlan.Items items = plan.items();
        tally(rows, items.used(), STORED);
        tally(rows, items.missing(), MISSING);
        tally(rows, items.emitted(), STORED);
        tally(rows, items.emitted(), CRAFT);
        for (Map.Entry<IPatternDetails, BigInteger> craft : items.crafts().entrySet()) {
            for (GenericStack output : craft.getKey().getOutputs()) {
                add(rows, output.what(), CRAFT, BigInteger.valueOf(output.amount()).multiply(craft.getValue()));
            }
        }
        ObjectArrayList<PlanEntry> entries = new ObjectArrayList<>(rows.size());
        for (Object2ObjectMap.Entry<AEKey, BigInteger[]> row : rows.object2ObjectEntrySet()) {
            entries.add(entry(row.getKey(), row.getValue()));
        }
        entries.sort(PlanEntry.ORDER);
        return new PlanSummary(plan.what(), plan.amount(), plan.bytes(), !startable(plan), entries);
    }

    /** Whether a unified job can run {@code plan}: computed and complete; it awaits its emitted items, as AE2's job. */
    public static boolean startable(BigPlan plan) {
        return plan.known() && !plan.is(BigPlan.SIMULATION);
    }

    private static void tally(Object2ObjectLinkedOpenHashMap<AEKey, BigInteger[]> rows, BigCounter counter, int column) {
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : counter.entries()) {
            add(rows, entry.getKey(), column, entry.getValue());
        }
    }

    private static void add(Object2ObjectLinkedOpenHashMap<AEKey, BigInteger[]> rows, AEKey key, int column,
            BigInteger amount) {
        BigInteger[] row = rows.computeIfAbsent(key, k -> new BigInteger[] {BigInteger.ZERO, BigInteger.ZERO,
                BigInteger.ZERO});
        row[column] = row[column].add(amount);
    }

    private static PlanEntry entry(AEKey key, BigInteger[] row) {
        return new PlanEntry(key, row[MISSING], row[STORED], row[CRAFT]);
    }

    /** AE2's summary, whose bytes and rows an exact one replaces ({@code CraftingPlanSummaryMixin}). */
    public interface Shown {
        /** Shows the bytes, kind and rows of {@code exact} from now on. */
        void aco$show(CraftingPlanSummary exact);
    }

    /** AE2's summary of the same plan, each amount saturated at {@link Long#MAX_VALUE}. */
    public CraftingPlanSummary toAe2() {
        ObjectArrayList<CraftingPlanSummaryEntry> rows = new ObjectArrayList<>(entries.size());
        for (PlanEntry entry : entries) {
            rows.add(entry.toAe2());
        }
        return new CraftingPlanSummary(OrderAmounts.saturated(bytes), simulation, List.copyOf(rows));
    }

    public void write(FriendlyByteBuf buffer) {
        AEKey.writeKey(buffer, what);
        BigWire.write(buffer, requested);
        BigWire.write(buffer, bytes);
        BigWire.writeFlag(buffer, simulation);
        BigWire.writeInt(buffer, entries.size());
        for (PlanEntry entry : entries) {
            entry.write(buffer);
        }
    }

    public static PlanSummary read(FriendlyByteBuf buffer) {
        AEKey what = AEKey.readKey(buffer);
        BigInteger requested = BigWire.read(buffer);
        BigInteger bytes = BigWire.read(buffer);
        boolean simulation = buffer.readBoolean();
        int size = buffer.readInt();
        if (size < 0 || size > MAX_ENTRIES) {
            throw new DecoderException("plan summary rows: " + size);
        }
        ObjectArrayList<PlanEntry> entries = new ObjectArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(PlanEntry.read(buffer));
        }
        return new PlanSummary(what, requested, bytes, simulation, entries);
    }
}
