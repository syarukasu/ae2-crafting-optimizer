package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.BitSet;

/**
 * Which loops a pass counted on that the job may not close as planned. A loop gives a key back to the crafts below the
 * process that makes it (a container that goes round, a byproduct the process needs below it), so the job holds it
 * only once those crafts ran; AE2's CPU runs every task that can, as far as it can, so a key of the loop that a second
 * crafted process also takes may be taken there first and the loop never comes round. A loop is kept where every key on
 * it (every key below the giving process that leads to the key given back, and that key) is taken by one crafted
 * process only; else its gift is banned and the plan made again without it ({@link RecipeVm}).
 */
final class RecipeLoops {
    private final RecipeGraph graph;
    private final RecipeTable table;
    private final IntArrayList[] takers;

    private RecipeLoops(RecipePass pass) {
        this.graph = pass.run().graph();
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
    static BitSet unsafe(RecipePass pass) {
        RecipeGraph graph = pass.run().graph();
        BitSet counted = new BitSet();
        for (int gift = 0; gift < graph.gifts().targets().size(); gift++) {
            counted.set(gift, counted(pass, gift));
        }
        BitSet unsafe = new BitSet();
        RecipeLoops loops = counted.isEmpty() ? null : new RecipeLoops(pass);
        for (int gift = counted.nextSetBit(0); gift >= 0; gift = counted.nextSetBit(gift + 1)) {
            unsafe.set(gift, !loops.closes(graph.gifts().giver(gift), graph.gifts().target(gift)));
        }
        return unsafe;
    }

    /** Whether the pass counted on loop gift {@code gift}: its process crafted, its key met from loops. */
    private static boolean counted(RecipePass pass, int gift) {
        RecipeGraph graph = pass.run().graph();
        RecipeTable table = pass.table();
        return loop(graph, gift) && !pass.run().banned(gift)
                && table.get(RecipeTable.LOOPED, graph.gifts().target(gift)).signum() > 0
                && table.get(RecipeTable.CRAFTS, graph.gifts().giver(gift)).signum() > 0;
    }

    /** Whether every key on the loop from {@code giver} back to {@code target} has one crafted taker. */
    private boolean closes(int giver, int target) {
        BitSet loop = below(giver);
        loop.and(above(target));
        loop.set(target);
        for (int node = loop.nextSetBit(0); node >= 0; node = loop.nextSetBit(node + 1)) {
            if (takers[node] != null && takers[node].size() > 1) {
                return false;
            }
        }
        return true;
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
