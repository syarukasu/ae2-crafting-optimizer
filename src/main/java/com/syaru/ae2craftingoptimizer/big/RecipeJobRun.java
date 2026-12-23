package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * A pass's crafts run as the job runs them ({@link RecipeLoops}): from what the pass took of the stock and what it
 * emits, round after round each crafted process in the job's order (the keys below first, a key's patterns in turn)
 * runs as many crafts as its slots' budgets of their nodes' keys allow (its slots of one key together), out of what the
 * crafts so far made; the order's own crafts go to the requester. The plan's crafts all finish, or a round runs none and
 * the rest wait forever. A loop with little of its key held runs few crafts a round, however many the order asks, so
 * the run also gives up once its rounds looked at {@link #STEPS} unfinished processes in all: the plan then does not
 * count as finishing, and is made again without the loops that may not close ({@link RecipeVm}). An order cancelled
 * meanwhile ends it too.
 */
final class RecipeJobRun {
    /** The unfinished processes looked at, over every round, before a run gives up. */
    private static final long STEPS = 1L << 16;

    private final RecipePass pass;
    private final RecipeGraph graph;
    private final BigInteger[] held;
    private final BigInteger[] done;
    private final RecipeJobSlots slots;

    private RecipeJobRun(RecipePass pass) {
        this.pass = pass;
        this.graph = pass.run().graph();
        this.held = new BigInteger[graph.size()];
        this.done = new BigInteger[graph.procs().size()];
        this.slots = new RecipeJobSlots(pass, done);
        Arrays.fill(done, BigInteger.ZERO);
        for (int node = 0; node < held.length; node++) {
            held[node] = pass.ledger().took(graph.nodes().key(node));
            if (graph.nodes().kind(node) == RecipeNodes.EMIT) {
                held[node] = held[node].add(pass.table().get(RecipeTable.LACK, node));
            }
        }
        slots.substitutes(this::lessSubstitute);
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
        int node = graph.nodes().id(key);
        if (node >= 0) {
            held[node] = held[node].subtract(amount);
        }
    }

    private boolean run() throws PlanCancelled {
        int[] open = open();
        int size = open.length;
        boolean ran = true;
        for (long steps = STEPS; size > 0 && ran && steps > 0L; steps -= size) {
            pass.run().step();
            int left = 0;
            ran = false;
            for (int i = 0; i < size; i++) {
                ran |= step(open[i]);
                open[left] = open[i];
                left += done[open[i]].compareTo(crafts(open[i])) < 0 ? 1 : 0;
            }
            size = left;
        }
        return size == 0;
    }

    /** The crafted processes, in the job's order. */
    private int[] open() {
        IntArrayList open = new IntArrayList();
        for (int proc = 0; proc < done.length; proc++) {
            if (crafts(proc).signum() > 0) {
                open.add(proc);
            }
        }
        open.sort((a, b) -> Long.compare(rank(graph, a), rank(graph, b)));
        return open.toIntArray();
    }

    private BigInteger crafts(int proc) {
        return pass.table().get(RecipeTable.CRAFTS, proc);
    }

    /** Runs what {@code proc}, unfinished, can of its crafts left; whether it ran any. */
    private boolean step(int proc) {
        BigInteger total = crafts(proc);
        BigInteger runs = total.subtract(done[proc]);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc) && runs.signum() > 0; edge++) {
            runs = slots.runs(proc, graph.edges().target(edge), runs, held[graph.edges().target(edge)]);
        }
        if (runs.signum() > 0) {
            apply(proc, total, runs);
        }
        return runs.signum() > 0;
    }

    private void apply(int proc, BigInteger total, BigInteger runs) {
        BigInteger now = done[proc].add(runs);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            int node = graph.edges().target(edge);
            held[node] = held[node].subtract(slots.take(edge, total, now));
        }
        done[proc] = now;
        give(graph.procs().owner(proc), runs.multiply(graph.procs().made(proc)));
        RecipeByproducts gifts = graph.gifts();
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            give(gifts.target(gift), runs.multiply(BigInteger.valueOf(gifts.amount(gift))));
        }
    }

    /** The job holds {@code amount} more of {@code node}'s key, but for the order's own key, which goes to the requester. */
    private void give(int node, BigInteger amount) {
        if (node != 0) {
            held[node] = held[node].add(amount);
        }
    }

    /** Per slot of the pass, its budget of its node's own key and what the crafts run so far took of it. */
    private static final class RecipeJobSlots {
        private final RecipePass pass;
        private final RecipeGraph graph;
        private final BigInteger[] done;
        private final BigInteger[] budget;
        private final BigInteger[] used;

        /** The slots of {@code pass}, {@code done} the crafts each process ran so far. */
        RecipeJobSlots(RecipePass pass, BigInteger[] done) {
            this.pass = pass;
            this.graph = pass.run().graph();
            this.done = done;
            this.budget = new BigInteger[graph.edges().size()];
            this.used = new BigInteger[budget.length];
            Arrays.fill(used, BigInteger.ZERO);
            for (int proc = 0; proc < graph.procs().size(); proc++) {
                BigInteger crafts = pass.table().get(RecipeTable.CRAFTS, proc);
                for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
                    budget[edge] = crafts.signum() > 0 ? pass.takes().own(graph, edge, crafts) : BigInteger.ZERO;
                }
            }
        }

        /** Hands {@code less} every substitute the crafted slots took from the stock, which no other slot gets. */
        void substitutes(BiConsumer<AEKey, BigInteger> less) {
            for (int proc = 0; proc < graph.procs().size(); proc++) {
                for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
                    Map<AEKey, BigInteger> took = pass.takes().substitutes(edge);
                    if (took != null && pass.table().get(RecipeTable.CRAFTS, proc).signum() > 0) {
                        took.forEach(less);
                    }
                }
            }
        }

        /**
         * The most crafts, up to {@code most}, {@code proc} can run now with {@code held} of {@code node}'s key for all its
         * slots of it together. A slot's take is rounded up to whole items, so the most lies at or a little below the
         * share of the budgets that {@code held} is, by less than an item a slot: it is searched for there.
         */
        BigInteger runs(int proc, int node, BigInteger most, BigInteger held) {
            if (asked(proc, node, most).compareTo(held) <= 0) {
                return most;
            }
            BigInteger total = pass.table().get(RecipeTable.CRAFTS, proc);
            BigInteger budgets = sum(budget, proc, node);
            BigInteger items = held.add(sum(used, proc, node));
            BigInteger slots = BigInteger.valueOf(graph.procs().to(proc) - graph.procs().from(proc));
            BigInteger low = items.subtract(slots).multiply(total).divide(budgets).subtract(done[proc]).max(BigInteger.ZERO);
            BigInteger high = items.multiply(total).divide(budgets).subtract(done[proc]).min(most).add(BigInteger.ONE);
            while (high.subtract(low).compareTo(BigInteger.ONE) > 0) {
                BigInteger half = low.add(high).shiftRight(1);
                boolean fits = asked(proc, node, half).compareTo(held) <= 0;
                low = fits ? half : low;
                high = fits ? high : half;
            }
            return low;
        }

        /** The sum of {@code amounts} over {@code proc}'s slots of {@code node}'s key. */
        private BigInteger sum(BigInteger[] amounts, int proc, int node) {
            BigInteger sum = BigInteger.ZERO;
            for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
                sum = graph.edges().target(edge) == node ? sum.add(amounts[edge]) : sum;
            }
            return sum;
        }

        /** What {@code proc}'s slots of {@code node}'s key take in all of {@code runs} more crafts. */
        private BigInteger asked(int proc, int node, BigInteger runs) {
            BigInteger total = pass.table().get(RecipeTable.CRAFTS, proc);
            BigInteger asked = BigInteger.ZERO;
            for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
                if (graph.edges().target(edge) == node && budget[edge].signum() > 0) {
                    BigInteger upTo = Exact.ceilDiv(budget[edge].multiply(done[proc].add(runs)), total);
                    asked = asked.add(upTo.subtract(used[edge]));
                }
            }
            return asked;
        }

        /** What slot {@code edge} takes more once {@code now} of {@code total} crafts ran. */
        BigInteger take(int edge, BigInteger total, BigInteger now) {
            if (budget[edge].signum() == 0) {
                return BigInteger.ZERO;
            }
            BigInteger upTo = Exact.ceilDiv(budget[edge].multiply(now), total);
            BigInteger more = upTo.subtract(used[edge]);
            used[edge] = upTo;
            return more;
        }
    }
}
