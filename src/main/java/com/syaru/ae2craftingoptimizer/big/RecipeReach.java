package com.syaru.ae2craftingoptimizer.big;

import it.unimi.dsi.fastutil.doubles.DoubleArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.BitSet;

/**
 * How AE2 would make an order, path by path: a key from the stock, then by each of its patterns in turn that takes no key
 * above it, as many crafts of each as can be fed, all at once. A pass on a graph whose cycles are cut in one place ({@link
 * RecipeGraph.Edges}) can fall short of an order AE2 makes, as each path of AE2's goes its own way round them; the crafts
 * found here say which way the order needs, and {@link RecipeCuts} cuts them so. They are a guide, in floating point,
 * without substitutes or byproducts: an exact pass makes the plan. The paths of a graph can be many more than its keys,
 * so the walk gives up after {@value #MOST} steps; and an order past what a double holds is not walked at all.
 */
final class RecipeReach {
    private static final int MOST = 1 << 16;
    /** The bits of a whole number a double holds, and what is taken off a larger one. */
    private static final int EXACT = 53;
    private static final double LESS = 0x1p-48;
    /** The deepest path walked, well within the stack of a planner thread. */
    private static final int DEEPEST = 128;
    private final RecipeRun run;
    private final RecipeGraph graph;
    /** What is held of each key, then the crafts of each process; and every change of them, to go back over. */
    private final double[] held;
    private final IntArrayList changed = new IntArrayList();
    private final DoubleArrayList before = new DoubleArrayList();
    private int steps;

    private RecipeReach(RecipeRun run, RecipeLedger stock) {
        this.run = run;
        this.graph = run.graph();
        this.held = new double[graph.size() + graph.procs().size()];
        for (int node = 1; node < graph.size(); node++) {
            held[node] = atMost(stock.left(graph.nodes().key(node)));
        }
    }

    /**
     * {@code amount}, or, past what a double tells apart, a little less: crafts found on more than there is are of no use. Never
     * infinite: what is taken off would leave no number.
     */
    private static double atMost(BigInteger amount) {
        return amount.bitLength() <= EXACT ? amount.doubleValue()
                : Math.min(amount.doubleValue(), Double.MAX_VALUE) * (1 - LESS);
    }

    /** The crafts per process that make {@code amount} of the order's key on {@code stock}; empty where none are found. */
    static double[] crafts(RecipeRun run, RecipeLedger stock, BigInteger amount) throws PlanCancelled {
        double want = amount.doubleValue();
        if (!Double.isFinite(want)) {
            return new double[0];
        }
        RecipeReach reach = new RecipeReach(run, stock);
        boolean made = reach.get(0, want, new BitSet(), 0) >= want && reach.steps < MOST;
        return made ? Arrays.copyOfRange(reach.held, reach.graph.size(), reach.held.length) : new double[0];
    }

    /** Gets up to {@code items} of {@code node}, below the nodes {@code above}; how many. */
    private double get(int node, double items, BitSet above, int depth) throws PlanCancelled {
        double open = items - take(node, items);
        if (open <= 0 || graph.nodes().kind(node) == RecipeGraph.Nodes.EMIT) {
            return items;
        }
        if (depth >= DEEPEST || ++steps >= MOST) {
            return items - open;
        }
        run.step();
        above.set(node);
        double lacking = craft(node, open, above, depth);
        above.clear(node);
        return items - lacking;
    }

    /** Crafts {@code items} of {@code node} by each of its patterns in turn that takes no key above; how many it lacks. */
    private double craft(int node, double items, BitSet above, int depth) throws PlanCancelled {
        double open = items;
        for (int proc = graph.nodes().procFrom().getInt(node); proc < graph.nodes().procTo().getInt(node); proc++) {
            if (open > 0 && run.candidate(proc) && !recursive(proc, above)) {
                repeat(proc, Math.ceil(open / graph.net(proc).doubleValue()), above, depth);
                open -= take(node, open);
            }
        }
        return open;
    }

    private boolean recursive(int proc, BitSet above) {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (above.get(graph.edges().target(edge))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Crafts by {@code proc} up to {@code most} times, as often as its slots can be fed; what it makes is held. What a slot
     * runs short of shows only once it was asked, when the slots before it were given too much: they are asked anew then.
     */
    private void repeat(int proc, double most, BitSet above, int depth) throws PlanCancelled {
        double times = most;
        while (times > 0) {
            int mark = changed.size();
            double fed = feed(proc, times, above, depth);
            if (fed >= times) {
                change(graph.size() + proc, times);
                change(graph.procs().owner(proc), times * graph.net(proc).doubleValue());
                return;
            }
            back(mark);
            times = steps < MOST ? fed : 0;
        }
    }

    /**
     * Takes the slots of {@code times} crafts of {@code proc}; the crafts the first that falls short is enough for (none where
     * they take more than a double holds), always fewer than {@code times}: the slots after it were not asked.
     */
    private double feed(int proc, double times, BitSet above, int depth) throws PlanCancelled {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            double use = graph.edges().use(edge);
            double items = Math.ceil(times * use);
            double got = Double.isFinite(items) ? get(graph.edges().target(edge), items, above, depth + 1) : 0;
            if (got < items) {
                double enough = Math.floor(got / use);
                return enough < times ? enough : Math.floor(Math.nextDown(times));
            }
        }
        return times;
    }

    private double take(int node, double items) {
        double taken = Math.min(held[node], items);
        change(node, -taken);
        return taken;
    }

    private void change(int at, double amount) {
        if (amount != 0) {
            changed.add(at);
            before.add(held[at]);
            held[at] += amount;
        }
    }

    /** Undoes every change since {@code mark}. */
    private void back(int mark) {
        while (changed.size() > mark) {
            held[changed.popInt()] = before.popDouble();
        }
    }
}