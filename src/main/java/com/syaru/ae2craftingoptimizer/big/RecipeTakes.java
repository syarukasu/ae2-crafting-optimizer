package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import java.math.BigInteger;
import java.util.Map;

/**
 * What each slot of a pass took, per key, in items: the substitutes it met in stock ({@link RecipeSlotWalk}) less those
 * it gave back to its node ({@link RecipeReclaims}), and its node's key for every other unit (from the key's pool, the
 * stock, its crafts or its emitter: a unit nothing meets leaves the plan a simulation). Only substitutes are recorded as
 * the pass goes; a slot's node key is its crafts' units less its substitutes' when the plan is built. The plan hands it
 * to the job per pattern and input slot ({@link BigPlan.Items#slots}), so a slot that could take several keys takes what
 * the plan gave it, whichever of them the job holds first: the crafts below run before the ones above, and would else
 * take a key the plan gave another slot.
 */
final class RecipeTakes {
    private final Int2ObjectOpenHashMap<Object2ObjectLinkedOpenHashMap<AEKey, BigInteger>> substitutes =
            new Int2ObjectOpenHashMap<>();
    private final Int2ObjectOpenHashMap<BigInteger> units = new Int2ObjectOpenHashMap<>();
    private final RecipeReclaims reclaims = new RecipeReclaims();

    /** Slot {@code edge} took {@code amount} more of substitute {@code key} for {@code met} of its units (fewer, negative). */
    void substitute(int edge, AEKey key, BigInteger amount, BigInteger met) {
        substitutes.computeIfAbsent(edge, ignored -> new Object2ObjectLinkedOpenHashMap<>()).merge(key, amount,
                BigInteger::add);
        units.merge(edge, met, BigInteger::add);
    }

    RecipeReclaims reclaims() {
        return reclaims;
    }

    /**
     * Gives back to {@code ledger} what slots took after {@code node}'s place where another slot asks it too
     * ({@link RecipeReclaims#reclaim}); those slots take the node's key instead. The items of the node they met.
     */
    BigInteger reclaim(int node, BigInteger demand, RecipeLedger ledger) {
        BigInteger items = BigInteger.ZERO;
        for (RecipeReclaims.Taken taken : reclaims.reclaim(node, demand)) {
            ledger.giveBack(taken.key(), taken.amount());
            substitute(taken.edge(), taken.key(), taken.amount().negate(), taken.units().negate());
            items = items.add(taken.items());
        }
        return items;
    }

    /** What the crafted patterns' slots took, per pattern and input slot (empty for a slot that takes nothing). */
    Map<IPatternDetails, BigCounter[]> slots(RecipeGraph graph, RecipeTable table) {
        Map<IPatternDetails, BigCounter[]> slots = new Object2ObjectLinkedOpenHashMap<>();
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            BigInteger crafts = table.get(RecipeTable.CRAFTS, proc);
            if (crafts.signum() > 0) {
                IPatternDetails pattern = graph.procs().pattern(proc);
                fill(slots.computeIfAbsent(pattern, RecipeTakes::counters), graph, proc, crafts);
            }
        }
        return slots;
    }

    private static BigCounter[] counters(IPatternDetails pattern) {
        BigCounter[] counters = new BigCounter[pattern.getInputs().length];
        for (int slot = 0; slot < counters.length; slot++) {
            counters[slot] = new BigCounter();
        }
        return counters;
    }

    /** Adds the slots of {@code crafts} crafts of {@code proc} (one edge per slot that asks anything). */
    private void fill(BigCounter[] counters, RecipeGraph graph, int proc, BigInteger crafts) {
        IPatternDetails.IInput[] inputs = graph.procs().pattern(proc).getInputs();
        int edge = graph.procs().from(proc);
        for (int slot = 0; slot < inputs.length; slot++) {
            if (asks(inputs[slot])) {
                fill(counters[slot], graph, edge, crafts);
                edge++;
            }
        }
    }

    /** What slot {@code edge} of {@code crafts} crafts took of its node's own key, in items. */
    BigInteger own(RecipeGraph graph, int edge, BigInteger crafts) {
        RecipeEdges edges = graph.edges();
        BigInteger all = crafts.multiply(BigInteger.valueOf(edges.units(edge)));
        return all.subtract(units.getOrDefault(edge, BigInteger.ZERO)).multiply(BigInteger.valueOf(edges.template(edge)));
    }

    /** What every slot of {@code crafts} crafts of {@code proc} that asks {@code node} took of its own key, in items. */
    BigInteger own(RecipeGraph graph, int proc, int node, BigInteger crafts) {
        BigInteger total = BigInteger.ZERO;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (graph.edges().target(edge) == node) {
                total = total.add(own(graph, edge, crafts));
            }
        }
        return total;
    }

    /** The substitutes slot {@code edge} took, per key (null where none). */
    Map<AEKey, BigInteger> substitutes(int edge) {
        return substitutes.get(edge);
    }

    private void fill(BigCounter counter, RecipeGraph graph, int edge, BigInteger crafts) {
        counter.add(graph.nodes().key(graph.edges().target(edge)), own(graph, edge, crafts));
        Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> took = substitutes.get(edge);
        if (took != null) {
            took.forEach(counter::add);
        }
    }

    /** Whether a slot is one of the graph's edges ({@link RecipeDiscovery}): it asks a positive template. */
    static boolean asks(IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        return possible.length > 0 && possible[0].amount() > 0 && input.getMultiplier() > 0;
    }
}
