package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * Which loops a pass counted on that the job may not close as planned. A loop gives a key back to the crafts below the
 * process that makes it (a container that goes round, a byproduct the process needs below it), so the job holds it
 * only once those crafts ran; AE2's CPU runs every task that can, as far as it can, so a key of the loop that another
 * crafted process also takes may be taken there first and the loop never comes round. A loop is kept where, at every
 * key on it (every key below the giving process that leads to the key given back, and that key), what the loop does not
 * make ({@link RecipeLoopSupply}) holds one craft's need of the giver after the takers the job runs first, or after all
 * the takers but the largest one that may wait for the loop; or where the job, run in its order, finishes every craft
 * of the plan ({@link RecipeJobRun}). Else its gift is banned and the plan made again without it ({@link RecipeVm}).
 */
final class RecipeLoops {
    private final RecipeGraph graph;
    private final RecipePass pass;
    private final RecipeTable table;
    private final IntArrayList[] takers;

    private RecipeLoops(RecipePass pass) {
        this.graph = pass.run().graph();
        this.pass = pass;
        this.table = pass.table();
        this.takers = takers(graph, table);
    }

    /** Whether {@code gift} goes round: its key is needed below the process that gives it. */
    static boolean loop(RecipeGraph graph, int gift) {
        RecipeByproducts gifts = graph.gifts();
        int owner = graph.procs().owner(gifts.giver(gift));
        return graph.position()[gifts.target(gift)] > graph.position()[owner] && gifts.seed(gift).signum() > 0;
    }

    /** The loop gifts {@code pass} counted on that the job may not close as planned. */
    static BitSet unsafe(RecipePass pass) throws PlanCancelled {
        RecipeByproducts gifts = pass.run().graph().gifts();
        BitSet unsafe = new BitSet();
        RecipeLoops loops = new RecipeLoops(pass);
        for (int gift = 0; gift < gifts.targets().size(); gift++) {
            unsafe.set(gift, counted(pass, gift) && !loops.closes(gifts.giver(gift), gifts.target(gift)));
        }
        return unsafe.isEmpty() || RecipeJobRun.finishes(pass) ? new BitSet() : unsafe;
    }

    /** Whether the pass counted on loop gift {@code gift}: its process crafted, its key met from loops. */
    private static boolean counted(RecipePass pass, int gift) {
        RecipeGraph graph = pass.run().graph();
        RecipeTable table = pass.table();
        return loop(graph, gift) && !pass.run().banned(gift)
                && table.get(RecipeTable.LOOPED, graph.gifts().target(gift)).signum() > 0
                && table.get(RecipeTable.CRAFTS, graph.gifts().giver(gift)).signum() > 0;
    }

    /** Whether the loop from {@code giver} back to {@code target} closes (one that does not lead back closes). */
    private boolean closes(int giver, int target) {
        BitSet loop = below(giver);
        if (!loop.get(target)) {
            return true;
        }
        loop.and(above(target));
        loop.set(target);
        BigInteger[] got = new RecipeLoopSupply(pass, giver, loop).got();
        for (int node = loop.nextSetBit(0); node >= 0; node = loop.nextSetBit(node + 1)) {
            if (!covered(giver, node, loop, got[node])) {
                return false;
            }
        }
        return true;
    }

    /** Whether loop key {@code node}'s takers leave one craft's need of the giver out of {@code supply}. */
    private boolean covered(int giver, int node, BitSet loop, BigInteger supply) {
        BigInteger need = pass.run().seeds().need(giver, node, BigInteger.ONE);
        if (takers[node] == null || need.signum() == 0 || ordered(giver, node, loop, need.subtract(supply))) {
            return true;
        }
        BigInteger others = othersThanKept(giver, node, loop);
        return others.signum() == 0 || others.add(need).compareTo(supply) <= 0;
    }

    /**
     * Whether every taker of {@code node} on the loop finds one craft's need of the giver left after the takers the job
     * runs before it took their whole budgets ({@code lack} is that need less the supply).
     */
    private boolean ordered(int giver, int node, BitSet loop, BigInteger lack) {
        IntArrayList procs = takers[node];
        for (int i = 0; i < procs.size(); i++) {
            int taker = procs.getInt(i);
            if (onLoop(taker, giver, loop) && before(taker, node).add(lack).signum() > 0) {
                return false;
            }
        }
        return true;
    }

    /** What the takers of {@code node} the job runs before {@code taker} take of it in all. */
    private BigInteger before(int taker, int node) {
        IntArrayList procs = takers[node];
        BigInteger before = BigInteger.ZERO;
        for (int i = 0; i < procs.size(); i++) {
            int other = procs.getInt(i);
            if (other != taker && rank(other) < rank(taker)) {
                before = before.add(budget(other, node));
            }
        }
        return before;
    }

    /** What the takers of {@code node} take of it in all but the largest one on the loop, which waits for the loop. */
    private BigInteger othersThanKept(int giver, int node, BitSet loop) {
        IntArrayList procs = takers[node];
        BigInteger all = BigInteger.ZERO;
        BigInteger kept = BigInteger.ZERO;
        for (int i = 0; i < procs.size(); i++) {
            int taker = procs.getInt(i);
            BigInteger budget = budget(taker, node);
            all = all.add(budget);
            kept = onLoop(taker, giver, loop) ? kept.max(budget) : kept;
        }
        return all.subtract(kept);
    }

    /** Whether {@code taker} is the giver or crafts a key on the loop. */
    private boolean onLoop(int taker, int giver, BitSet loop) {
        return taker == giver || loop.get(graph.procs().owner(taker));
    }

    /** The job runs the crafts in the plan's order: the keys after the keys their crafts take, a key's patterns in turn. */
    private long rank(int proc) {
        return RecipeJobRun.rank(graph, proc);
    }

    /** What {@code proc}'s slots take of {@code node}'s own key in all. */
    private BigInteger budget(int proc, int node) {
        BigInteger crafts = table.get(RecipeTable.CRAFTS, proc);
        BigInteger total = BigInteger.ZERO;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (graph.edges().target(edge) == node) {
                total = total.add(pass.takes().own(graph, edge, crafts));
            }
        }
        return total;
    }

    /** The keys the crafted processes below {@code giver} take, its own slots' keys first. */
    private BitSet below(int giver) {
        BitSet seen = new BitSet(graph.size());
        IntArrayList stack = new IntArrayList();
        reach(giver, seen, stack);
        while (!stack.isEmpty()) {
            int node = stack.popInt();
            for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
                if (crafted(proc)) {
                    reach(proc, seen, stack);
                }
            }
        }
        return seen;
    }

    private void reach(int proc, BitSet seen, IntArrayList stack) {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            push(graph.edges().target(edge), seen, stack);
        }
    }

    /** The keys whose crafted processes lead down to {@code target}, and the target itself. */
    private BitSet above(int target) {
        BitSet seen = new BitSet(graph.size());
        IntArrayList stack = new IntArrayList();
        push(target, seen, stack);
        while (!stack.isEmpty()) {
            IntArrayList procs = takers[stack.popInt()];
            for (int i = 0; procs != null && i < procs.size(); i++) {
                push(graph.procs().owner(procs.getInt(i)), seen, stack);
            }
        }
        return seen;
    }

    private static void push(int node, BitSet seen, IntArrayList stack) {
        if (!seen.get(node)) {
            seen.set(node);
            stack.add(node);
        }
    }

    private boolean crafted(int proc) {
        return table.get(RecipeTable.CRAFTS, proc).signum() > 0;
    }

    /** Per node, the crafted processes that take it in a slot, each once. */
    private static IntArrayList[] takers(RecipeGraph graph, RecipeTable table) {
        IntArrayList[] takers = new IntArrayList[graph.size()];
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            if (table.get(RecipeTable.CRAFTS, proc).signum() > 0) {
                for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
                    takers[graph.edges().target(edge)] = add(takers[graph.edges().target(edge)], proc);
                }
            }
        }
        return takers;
    }

    private static IntArrayList add(IntArrayList list, int proc) {
        IntArrayList procs = list == null ? new IntArrayList(1) : list;
        if (procs.isEmpty() || procs.topInt() != proc) {
            procs.add(proc);
        }
        return procs;
    }
}
