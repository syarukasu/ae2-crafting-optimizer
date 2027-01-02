package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/**
 * What each slot of a pass took, per key, in items: the substitutes it met in stock ({@link RecipeSlotWalk}) less those
 * it gave back to its node ({@link Reclaims}), and its node's key for every other unit (from the key's pool, the
 * stock, its crafts or its emitter: a unit nothing meets leaves the plan a simulation). Only substitutes are recorded as
 * the pass goes; a slot's node key is its crafts' units less its substitutes' when the plan is built. The plan hands it
 * to the job per pattern and input slot ({@link BigPlan.Items#slots}), so a slot that could take several keys takes what
 * the plan gave it, whichever of them the job holds first: the crafts below run before the ones above, and would else
 * take a key the plan gave another slot.
 */
final class RecipeTakes {
    private final Int2ObjectOpenHashMap<Object2ObjectLinkedOpenHashMap<AEKey, BigInteger>> substitutes =
            new Int2ObjectOpenHashMap<>();
    /** The units each of them met, as {@link #substitutes}. */
    private final Int2ObjectOpenHashMap<Object2ObjectLinkedOpenHashMap<AEKey, BigInteger>> units =
            new Int2ObjectOpenHashMap<>();
    /** The slots that take a substitute they leave worn, a tool. */
    /** The substitutes each slot took as tools it leaves worn (their uses, not their items, are its takes). */
    private final Int2ObjectOpenHashMap<ObjectOpenHashSet<AEKey>> tools = new Int2ObjectOpenHashMap<>();
    private final Reclaims reclaims = new Reclaims();

    /** Slot {@code edge} took {@code amount} more of substitute {@code key} for {@code met} of its units (fewer, negative). */
    void substitute(int edge, AEKey key, BigInteger amount, BigInteger met) {
        substitutes.computeIfAbsent(edge, ignored -> new Object2ObjectLinkedOpenHashMap<>()).merge(key, amount,
                BigInteger::add);
        units.computeIfAbsent(edge, ignored -> new Object2ObjectLinkedOpenHashMap<>()).merge(key, met, BigInteger::add);
    }

    /** Slot {@code edge} takes substitute {@code key} as a tool it leaves worn. */
    void tool(int edge, AEKey key) {
        tools.computeIfAbsent(edge, ignored -> new ObjectOpenHashSet<>()).add(key);
    }

    Reclaims reclaims() {
        return reclaims;
    }

    /**
     * Gives back to {@code ledger} what slots took after {@code node}'s place where another slot asks it too
     * ({@link Reclaims#reclaim}); those slots take the node's key instead. The items of the node they met.
     */
    BigInteger reclaim(int node, BigInteger demand, RecipeLedger ledger) {
        BigInteger items = BigInteger.ZERO;
        for (Reclaims.Taken taken : reclaims.reclaim(node, demand)) {
            ledger.giveBack(taken.key(), taken.amount());
            substitute(taken.edge(), taken.key(), taken.amount().negate(), taken.units().negate());
            items = items.add(taken.items());
        }
        return items;
    }

    /**
     * What the crafted patterns' slots took, per pattern and input slot (empty for a slot that takes nothing; of tools, how
     * often, below zero: {@link BigPlan.Items#slots}).
     */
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
        RecipeGraph.Edges edges = graph.edges();
        BigInteger all = crafts.multiply(BigInteger.valueOf(edges.units(edge)));
        return edges.items(edge, all.subtract(replaced(edge)));
    }

    /** The units of slot {@code edge} substitutes met. */
    BigInteger replaced(int edge) {
        BigInteger total = BigInteger.ZERO;
        for (BigInteger met : replacedBy(edge).values()) {
            total = total.add(met);
        }
        return total;
    }

    /** The units of slot {@code edge} each substitute met. */
    Map<AEKey, BigInteger> replacedBy(int edge) {
        Map<AEKey, BigInteger> met = units.get(edge);
        return met == null ? Map.of() : met;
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

    /**
     * Slot {@code edge}'s takes: its node's own key, in uses where the slot wears it, else in items; each substitute, in uses
     * where the slot took it as a tool, else in the items it took (a substitute of a tool slot that is no tool is taken as
     * any other item).
     */
    private void fill(BigCounter counter, RecipeGraph graph, int edge, BigInteger crafts) {
        AEKey key = graph.nodes().key(graph.edges().target(edge));
        if (graph.edges().lasts(edge) > 1) {
            BigInteger units = crafts.multiply(BigInteger.valueOf(graph.edges().units(edge)));
            tool(counter, key, units.subtract(replaced(edge)));
        } else {
            counter.add(key, own(graph, edge, crafts));
        }
        Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> took = substitutes.get(edge);
        if (took != null) {
            ObjectOpenHashSet<AEKey> worn = tools.get(edge);
            took.forEach((other, items) -> {
                if (worn != null && worn.contains(other)) {
                    tool(counter, other, replacedBy(edge).get(other));
                } else {
                    counter.add(other, items);
                }
            });
        }
    }

    private static void tool(BigCounter counter, AEKey key, BigInteger uses) {
        if (uses.signum() > 0) {
            counter.add(key, uses.negate());
        }
    }

    /** Whether a slot is one of the graph's edges ({@link RecipeDiscovery}): it asks a positive template. */
    static boolean asks(IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        return possible.length > 0 && possible[0].amount() > 0 && input.getMultiplier() > 0;
    }

    /**
     * The substitutes a pass's slots took from the stock after their node's own place in the job's order
     * ({@link RecipeSlotWalk.Own#after}), per node, with how many such slots asked it and how much. Where the node is
     * then crafted and another slot asks it too (two such slots, or a demand beyond theirs), the job holds its crafts
     * before it reaches those substitutes and takes them first, so a slot the plan gave a substitute would eat crafts
     * the other slot waits for: the pass gives the substitutes back and asks the node for the units they met, so the
     * plan takes what the job will take. A node only one slot asks keeps them: whichever of the key and the substitutes
     * that slot's crafts take first, they take them all.
     */
    static final class Reclaims {
        private final Int2ObjectOpenHashMap<Asked> nodes = new Int2ObjectOpenHashMap<>();

        /**
         * A substitute's {@code amount} that met {@code units} units ({@code items} of a node's key) in slot
         * {@code edge}.
         */
        record Taken(AEKey key, BigInteger amount, BigInteger units, BigInteger items, int edge) {
        }

        /**
         * The slots that took substitutes after a node's place: what they took, how many, and what they asked of it.
         */
        private static final class Asked {
            private final ObjectArrayList<Taken> taken = new ObjectArrayList<>();
            private int slots;
            private BigInteger demand = BigInteger.ZERO;
        }

        private Asked of(int node) {
            return nodes.computeIfAbsent(node, ignored -> new Asked());
        }

        /** Whether no slot holds substitutes it may give back. */
        boolean none() {
            return nodes.isEmpty();
        }

        /** Counts a slot that took substitutes after {@code node}'s place and asked {@code demand} of it. */
        void asked(int node, BigInteger demand) {
            Asked asked = of(node);
            asked.slots++;
            asked.demand = asked.demand.add(demand);
        }

        /** Records what slot {@code edge} took after {@code node}'s place ({@link Taken}). */
        void add(int node, Taken taken) {
            of(node).taken.add(taken);
        }

        /**
         * What slots took after {@code node}'s place, to be given back where another slot asks it too (the node's whole
         * {@code demand} is more than those slots asked, or two slots took); none else ({@link RecipeTakes#reclaim}).
         */
        List<Taken> reclaim(int node, BigInteger demand) {
            Asked asked = nodes.isEmpty() ? null : nodes.remove(node);
            boolean shared = asked != null && (asked.slots > 1 || demand.compareTo(asked.demand) > 0);
            return shared ? asked.taken : List.of();
        }
    }
}
