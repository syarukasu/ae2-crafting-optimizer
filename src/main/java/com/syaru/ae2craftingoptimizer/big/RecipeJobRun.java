package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.Arrays;

/**
 * A pass's crafts run as the job runs them ({@link RecipeLoops}): from what the pass took of the stock and what it
 * emits, round after round each crafted process in the job's order (the keys below first, a key's patterns in turn)
 * runs as many crafts as its slots' budgets of their nodes' keys allow (its slots of one key together), out of what the
 * crafts so far made; the order's own crafts go to the requester. The plan's crafts all finish, or a round runs none and
 * the rest wait forever. A loop with little of its key held runs few crafts a round, however many the order asks: the
 * rounds that do the same again, the job's holdings changing as much each round or each few rounds, run at once
 * ({@link RecipeJobRounds}), so a huge order on one seed takes a few rounds. Still, a run gets four rounds per process
 * of the graph, 64 at least: one that has not finished by then does not count as finishing, and the plan is made again
 * without the loops that may not close ({@link RecipeVm}). An order cancelled meanwhile ends it too.
 */
final class RecipeJobRun {
    /** The fewest rounds a run gets. */
    private static final int MIN_ROUNDS = 64;
    /** The rounds a run gets per process of the graph. */
    private static final int ROUNDS_PER_PROCESS = 4;

    private final RecipePass pass;
    private final BigInteger[] held;
    private final BigInteger[] done;
    private final BigInteger[] runs;
    private final RecipeJobSlots slots;
    private final RecipeJobRounds rounds;

    private RecipeJobRun(RecipePass pass) {
        this.pass = pass;
        RecipeGraph graph = pass.run().graph();
        this.held = new BigInteger[graph.size()];
        this.done = new BigInteger[graph.procs().size()];
        this.runs = new BigInteger[done.length];
        this.slots = new RecipeJobSlots(pass, done);
        this.rounds = new RecipeJobRounds(pass, slots);
        Arrays.fill(done, BigInteger.ZERO);
        for (int node = 0; node < held.length; node++) {
            held[node] = pass.ledger().took(graph.nodes().key(node));
            if (graph.nodes().kind(node) == RecipeGraph.Nodes.EMIT) {
                held[node] = held[node].add(pass.table().get(RecipeTable.LACK, node));
            }
        }
        slots.substitutes((key, amount) -> lessSubstitute(key, amount));
    }

    /** Whether every craft of {@code pass} finishes when the job runs them in its order. */
    static boolean finishes(RecipePass pass) throws PlanCancelled {
        return new RecipeJobRun(pass).run();
    }

    /** The job's order of {@code proc}: the keys below before the keys above, a key's patterns in turn. */
    static long rank(RecipeGraph graph, int proc) {
        int owner = graph.procs().owner(proc);
        return (long) (graph.size() - graph.position()[owner]) * graph.procs().size() + proc;
    }

    private void lessSubstitute(AEKey key, BigInteger amount) {
        int node = graph().nodes().id(key);
        if (node >= 0) {
            held[node] = held[node].subtract(amount);
        }
    }

    private boolean run() throws PlanCancelled {
        int[] open = open();
        int size = open.length;
        boolean ran = true;
        int limit = Math.max(MIN_ROUNDS, done.length * ROUNDS_PER_PROCESS);
        for (int round = 0; size > 0 && ran && round < limit; round++) {
            size = round(open, size);
            ran = ran();
        }
        return size == 0;
    }

    /**
     * One round: each of the first {@code size} processes of {@code open} runs what it can; then the rounds that repeat
     * it run at once. Leaves the processes still unfinished first in {@code open}; how many.
     */
    private int round(int[] open, int size) throws PlanCancelled {
        pass.run().step();
        BigInteger[] start = held.clone();
        BigInteger[] before = done.clone();
        Arrays.fill(runs, BigInteger.ZERO);
        for (int i = 0; i < size; i++) {
            runs[open[i]] = step(open[i]);
        }
        int left = unfinished(open, size);
        if (left > 0 && ran()) {
            rounds.repeat(new RecipeJobRounds.Round(start, before, runs, slots.seen()), held, done);
            left = unfinished(open, left);
        }
        return left;
    }

    /** Moves the unfinished of the first {@code size} processes of {@code open} to its front, in order; how many. */
    private int unfinished(int[] open, int size) {
        int left = 0;
        for (int i = 0; i < size; i++) {
            open[left] = open[i];
            left += done[open[i]].compareTo(crafts(open[i])) < 0 ? 1 : 0;
        }
        return left;
    }

    private boolean ran() {
        for (BigInteger count : runs) {
            if (count.signum() > 0) {
                return true;
            }
        }
        return false;
    }

    /** The crafted processes, in the job's order. */
    private int[] open() {
        IntArrayList open = new IntArrayList();
        for (int proc = 0; proc < done.length; proc++) {
            if (crafts(proc).signum() > 0) {
                open.add(proc);
            }
        }
        RecipeGraph graph = graph();
        open.sort((a, b) -> Long.compare(rank(graph, a), rank(graph, b)));
        return open.toIntArray();
    }

    private RecipeGraph graph() {
        return pass.run().graph();
    }

    private BigInteger crafts(int proc) {
        return pass.table().get(RecipeTable.CRAFTS, proc);
    }

    /** Runs what {@code proc}, unfinished, can of its crafts left; how many it ran. */
    private BigInteger step(int proc) {
        RecipeGraph graph = graph();
        BigInteger total = crafts(proc);
        BigInteger count = total.subtract(done[proc]);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc) && count.signum() > 0; edge++) {
            count = slots.runs(proc, graph.edges().target(edge), count, held[graph.edges().target(edge)]);
        }
        if (count.signum() > 0) {
            apply(proc, total, count);
        }
        return count;
    }

    private void apply(int proc, BigInteger total, BigInteger count) {
        RecipeGraph graph = graph();
        BigInteger now = done[proc].add(count);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            int node = graph.edges().target(edge);
            held[node] = held[node].subtract(slots.take(edge, total, now));
        }
        done[proc] = now;
        give(graph.procs().owner(proc), count.multiply(graph.procs().made(proc)));
        RecipeByproducts gifts = graph.gifts();
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            give(gifts.target(gift), count.multiply(BigInteger.valueOf(gifts.amount(gift))));
        }
    }

    /** The job holds {@code amount} more of {@code node}'s key, but for the order's own key, which goes to the requester. */
    private void give(int node, BigInteger amount) {
        if (node != 0) {
            held[node] = held[node].add(amount);
        }
    }
}
