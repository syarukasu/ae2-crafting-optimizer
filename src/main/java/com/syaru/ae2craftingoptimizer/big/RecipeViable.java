package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * Which keys of a graph a plan can get at all, amounts aside: a key in stock (the order's own key aside), one the network
 * emits, or one with a usable process each of whose slots can get some key it takes (its node, or a substitute in stock;
 * a slot that takes the order's own key only a whole template of another key in stock, as the job never holds the
 * order's crafts, and the order's own stock is only a pass's last resort, {@link RecipeSlotWalk}). The least such set, found from the keys in stock upward, each process looked at again only when one of
 * its slots' keys turns viable, so a cycle with nothing in stock gets nothing. A pass gives a key's demand to its first
 * pattern that can run, in the service's order, before the patterns that cannot ({@link RecipePass}).
 */
final class RecipeViable {
    private final RecipeGraph graph;
    private final BitSet viable;
    private final BitSet substituted;
    private final IntArrayList ready = new IntArrayList();

    private RecipeViable(RecipeGraph graph, BitSet substituted) {
        this.graph = graph;
        this.viable = new BitSet(graph.size());
        this.substituted = substituted;
    }

    /** The processes of {@code graph} that can run on {@code ledger}'s stock (each of their slots gets a key). */
    static BitSet running(RecipeGraph graph, RecipeLedger ledger) {
        RecipeViable found = new RecipeViable(graph, substituted(graph, ledger));
        found.seed(ledger);
        found.spread(consumers(graph));
        BitSet running = new BitSet(graph.procs().size());
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            running.set(proc, graph.procs().usable(proc) && found.runs(proc));
        }
        return running;
    }

    /** Marks the keys in stock and emitted, then the owners of the processes that run already. */
    private void seed(RecipeLedger ledger) {
        RecipeGraph.Nodes nodes = graph.nodes();
        for (int node = 0; node < graph.size(); node++) {
            if (nodes.kind(node) == RecipeGraph.Nodes.EMIT || ledger.left(nodes.key(node)).signum() > 0) {
                mark(node);
            }
        }
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            check(proc);
        }
    }

    /** Marks the owners of processes that run as their slots' keys turn viable. */
    private void spread(IntArrayList[] consumers) {
        while (!ready.isEmpty()) {
            IntArrayList procs = consumers[ready.popInt()];
            for (int i = 0; procs != null && i < procs.size(); i++) {
                check(procs.getInt(i));
            }
        }
    }

    private void check(int proc) {
        int owner = graph.procs().owner(proc);
        if (!viable.get(owner) && graph.procs().usable(proc) && runs(proc)) {
            mark(owner);
        }
    }

    private void mark(int node) {
        if (!viable.get(node)) {
            viable.set(node);
            ready.add(node);
        }
    }

    /**
     * Whether each slot of {@code proc} gets a key: its node where viable, or a substitute in stock. A slot that takes the
     * root's key gets only substitutes: the job hands every product of that key to the requester.
     */
    private boolean runs(int proc) {
        RecipeGraph.Procs procs = graph.procs();
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            int target = graph.edges().target(edge);
            if (!(target != 0 && viable.get(target)) && !substituted.get(edge)) {
                return false;
            }
        }
        return true;
    }

    /** The processes whose slots take each node. */
    private static IntArrayList[] consumers(RecipeGraph graph) {
        IntArrayList[] consumers = new IntArrayList[graph.size()];
        RecipeGraph.Procs procs = graph.procs();
        for (int proc = 0; proc < procs.size(); proc++) {
            for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
                int target = graph.edges().target(edge);
                if (consumers[target] == null) {
                    consumers[target] = new IntArrayList();
                }
                consumers[target].add(proc);
            }
        }
        return consumers;
    }

    /**
     * The slots for which the stock holds a key of their families that they take: a whole template of it for a slot that
     * takes the order's own key, which only the stock can meet.
     */
    private static BitSet substituted(RecipeGraph graph, RecipeLedger ledger) {
        BitSet found = new BitSet(graph.edges().size());
        for (int edge = 0; edge < graph.edges().size(); edge++) {
            for (GenericStack stack : graph.edges().input(edge).getPossibleInputs()) {
                if (stocked(ledger, graph.edges().input(edge), stack, graph.edges().target(edge) == 0)) {
                    found.set(edge);
                }
            }
        }
        return found;
    }

    /** Whether the stock holds some of {@code stack} (a whole template where {@code whole}) in a key the slot takes. */
    private static boolean stocked(RecipeLedger ledger, appeng.api.crafting.IPatternDetails.IInput input,
            GenericStack stack, boolean whole) {
        BigInteger template = whole ? BigInteger.valueOf(stack.amount()) : BigInteger.ONE;
        for (AEKey key : ledger.family(stack.what())) {
            if (ledger.left(key).compareTo(template) >= 0 && ledger.valid(input, key)) {
                return true;
            }
        }
        return false;
    }
}
