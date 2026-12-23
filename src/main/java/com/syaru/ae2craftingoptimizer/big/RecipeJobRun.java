package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * A pass's crafts run as the job runs them ({@link RecipeLoops}): from what the pass took of the stock and what it
 * emits, round after round each crafted process in the job's order (the keys below first, a key's patterns in turn)
 * runs as many crafts as its slots' budgets of their nodes' keys allow, out of what the crafts so far made; the order's
 * own crafts go to the requester. The plan's crafts all finish, or a round runs none and the rest wait forever. Every
 * round runs a craft at least, so the run ends; an order cancelled meanwhile ends it too.
 */
final class RecipeJobRun {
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
        this.slots = new RecipeJobSlots(pass);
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
        Integer[] order = new Integer[done.length];
        for (int proc = 0; proc < order.length; proc++) {
            order[proc] = proc;
        }
        Arrays.sort(order, Comparator.comparingLong(proc -> rank(graph, proc)));
        boolean open = true;
        boolean ran = true;
        while (open && ran) {
            pass.run().step();
            open = false;
            ran = false;
            for (int proc : order) {
                boolean left = crafts(proc).compareTo(done[proc]) > 0;
                open |= left;
                ran |= left && step(proc);
            }
        }
        return !open;
    }

    private BigInteger crafts(int proc) {
        return pass.table().get(RecipeTable.CRAFTS, proc);
    }

    /** Runs what {@code proc} can of its crafts left; whether it ran any. */
    private boolean step(int proc) {
        BigInteger total = crafts(proc);
        BigInteger runs = total.subtract(done[proc]);
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc) && runs.signum() > 0; edge++) {
            runs = runs.min(slots.runs(edge, total, done[proc], held[graph.edges().target(edge)]));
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
        private final BigInteger[] budget;
        private final BigInteger[] used;

        RecipeJobSlots(RecipePass pass) {
            RecipeGraph graph = pass.run().graph();
            this.pass = pass;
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
            RecipeGraph graph = pass.run().graph();
            for (int proc = 0; proc < graph.procs().size(); proc++) {
                for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
                    Map<AEKey, BigInteger> took = pass.takes().substitutes(edge);
                    if (took != null && pass.table().get(RecipeTable.CRAFTS, proc).signum() > 0) {
                        took.forEach(less);
                    }
                }
            }
        }

        /** How many more of {@code total} crafts slot {@code edge} allows after {@code done}, out of {@code held}. */
        BigInteger runs(int edge, BigInteger total, BigInteger done, BigInteger held) {
            if (budget[edge].signum() == 0) {
                return total;
            }
            BigInteger runs = held.add(used[edge]).multiply(total).divide(budget[edge]).subtract(done);
            return runs.max(BigInteger.ZERO);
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
