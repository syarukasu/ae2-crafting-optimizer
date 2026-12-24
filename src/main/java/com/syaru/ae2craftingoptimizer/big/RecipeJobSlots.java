package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Per slot of a pass, for {@link RecipeJobRun}: its budget of its node's own key, what the crafts run so far took of it,
 * and what the node held when its process last asked how many crafts it can run.
 */
final class RecipeJobSlots {
    private final RecipePass pass;
    private final RecipeGraph graph;
    private final BigInteger[] done;
    private final BigInteger[] budget;
    private final BigInteger[] used;
    private final BigInteger[] seen;

    /** The slots of {@code pass}, {@code done} the crafts each process ran so far. */
    RecipeJobSlots(RecipePass pass, BigInteger[] done) {
        this.pass = pass;
        this.graph = pass.run().graph();
        this.done = done;
        this.budget = new BigInteger[graph.edges().size()];
        this.used = new BigInteger[budget.length];
        this.seen = new BigInteger[budget.length];
        Arrays.fill(used, BigInteger.ZERO);
        Arrays.fill(seen, BigInteger.ZERO);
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
                if (took != null && crafts(proc).signum() > 0) {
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
        see(proc, node, held);
        if (asked(proc, node, done[proc], most).compareTo(held) <= 0) {
            return most;
        }
        BigInteger total = crafts(proc);
        BigInteger budgets = sum(budget, proc, node);
        BigInteger items = held.add(sum(used, proc, node));
        BigInteger slots = BigInteger.valueOf(graph.procs().to(proc) - graph.procs().from(proc));
        BigInteger low = items.subtract(slots).multiply(total).divide(budgets).subtract(done[proc]).max(BigInteger.ZERO);
        BigInteger high = items.multiply(total).divide(budgets).subtract(done[proc]).min(most).add(BigInteger.ONE);
        while (high.subtract(low).compareTo(BigInteger.ONE) > 0) {
            BigInteger half = low.add(high).shiftRight(1);
            boolean fits = asked(proc, node, done[proc], half).compareTo(held) <= 0;
            low = fits ? half : low;
            high = fits ? high : half;
        }
        return low;
    }

    private void see(int proc, int node, BigInteger held) {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            seen[edge] = graph.edges().target(edge) == node ? held : seen[edge];
        }
    }

    /** What each slot's node held when its process last asked. */
    BigInteger[] seen() {
        return seen.clone();
    }

    /** The sum of {@code amounts} over {@code proc}'s slots of {@code node}'s key. */
    private BigInteger sum(BigInteger[] amounts, int proc, int node) {
        BigInteger sum = BigInteger.ZERO;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            sum = graph.edges().target(edge) == node ? sum.add(amounts[edge]) : sum;
        }
        return sum;
    }

    /** What {@code proc}'s slots of {@code node}'s key take in all of {@code runs} more crafts after {@code from}. */
    private BigInteger asked(int proc, int node, BigInteger from, BigInteger runs) {
        BigInteger total = crafts(proc);
        BigInteger asked = BigInteger.ZERO;
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            if (graph.edges().target(edge) == node && budget[edge].signum() > 0) {
                BigInteger upTo = Exact.ceilDiv(budget[edge].multiply(from.add(runs)), total);
                asked = asked.add(upTo.subtract(Exact.ceilDiv(budget[edge].multiply(from), total)));
            }
        }
        return asked;
    }

    /**
     * How many times more {@code proc} does in {@code round} what it did there as {@code block} repeats ({@code null}: as
     * many as the other processes allow). One that waited keeps waiting while the key it waited for stays short of a
     * craft; one that ran keeps running as many while the key that held it to them does not grow and each key still
     * holds enough. Each slot's share of its budget must be whole for the crafts before the round, in it and in the
     * block, so that each repeat takes the same.
     */
    BigInteger rounds(int proc, RecipeJobRounds.Round round, RecipeJobRounds.Block block) {
        if (round.runs(proc).signum() > 0) {
            return running(proc, round, block);
        }
        return round.before(proc).compareTo(crafts(proc)) >= 0 ? null : waiting(proc, round, block);
    }

    private BigInteger waiting(int proc, RecipeJobRounds.Round round, RecipeJobRounds.Block block) {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            int node = graph.edges().target(edge);
            BigInteger gap = asked(proc, node, round.before(proc), BigInteger.ONE).subtract(round.seen(edge));
            if (gap.signum() > 0) {
                BigInteger more = block.change(node);
                return more.signum() <= 0 ? null : gap.subtract(BigInteger.ONE).divide(more);
            }
        }
        return BigInteger.ZERO;
    }

    private BigInteger running(int proc, RecipeJobRounds.Round round, RecipeJobRounds.Block block) {
        BigInteger total = crafts(proc);
        BigInteger before = round.before(proc);
        BigInteger runs = round.runs(proc);
        BigInteger rounds = total.subtract(before).subtract(runs).divide(block.all(proc));
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc) && rounds.signum() > 0; edge++) {
            boolean whole = whole(edge, runs, total) && whole(edge, before, total) && whole(edge, block.all(proc), total);
            rounds = whole ? least(rounds, lasting(proc, edge, round, block.change(graph.edges().target(edge))))
                    : BigInteger.ZERO;
        }
        return rounds;
    }

    /** The lesser of {@code rounds} and {@code lasts} ({@code null}: no bound). */
    private static BigInteger least(BigInteger rounds, BigInteger lasts) {
        return lasts == null ? rounds : rounds.min(lasts);
    }

    /**
     * The repeats slot {@code edge}'s key, changing by {@code more} each, still gives {@code proc} as many crafts as in
     * {@code round} ({@code null}: any): none where the key held it to them and grows, else while it holds enough.
     */
    private BigInteger lasting(int proc, int edge, RecipeJobRounds.Round round, BigInteger more) {
        int node = graph.edges().target(edge);
        BigInteger runs = round.runs(proc);
        BigInteger seen = round.seen(edge);
        if (more.signum() > 0 && asked(proc, node, round.before(proc), runs.add(BigInteger.ONE)).compareTo(seen) > 0) {
            return BigInteger.ZERO;
        }
        BigInteger room = seen.subtract(asked(proc, node, round.before(proc), runs));
        return more.signum() < 0 ? room.divide(more.negate()) : null;
    }

    private boolean whole(int edge, BigInteger crafts, BigInteger total) {
        return budget[edge].multiply(crafts).mod(total).signum() == 0;
    }

    /** Takes for {@code proc}'s slots what {@code now} of {@code total} crafts took of their budgets. */
    void advance(int proc, BigInteger total, BigInteger now) {
        for (int edge = graph.procs().from(proc); edge < graph.procs().to(proc); edge++) {
            take(edge, total, now);
        }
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

    private BigInteger crafts(int proc) {
        return pass.table().get(RecipeTable.CRAFTS, proc);
    }
}
