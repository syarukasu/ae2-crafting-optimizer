package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;

/**
 * What crafts of a process do to the other nodes of a pass: every product besides what they make of their own key (a
 * secondary output, the container a slot leaves, a catalyst that comes back) goes to its key's pool, and every slot asks
 * its key. A product reaches a key not visited yet before that key's demand is met, so it saves crafts there; one
 * that goes round (the key is needed below the process) gives only what the loop can take back, the first craft's need
 * coming from elsewhere ({@link RecipeSeeds}). A slot meets its units in the job's order ({@link RecipeSlotWalk}):
 * the substitutes in stock are taken, and the rest is asked of its key; a back slot, whose key's crafts are already
 * decided, meets its key from the key's pool, then the stock, and lacks the rest.
 */
final class RecipeSupply {
    private RecipeSupply() {
    }

    /**
     * Gives the products of the crafts of {@code proc} after its first {@code before} up to {@code crafts} (a probe adds
     * crafts to those a pass already counts); the gifts of one process to one key count as one.
     */
    static void give(RecipePass pass, int proc, BigInteger before, BigInteger crafts) {
        RecipeByproducts gifts = pass.run().graph().gifts();
        Span span = new Span(before, crafts);
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            if (firstTo(gifts, proc, gift)) {
                giveOne(pass, proc, gift, span);
            }
        }
    }

    private static void giveOne(RecipePass pass, int proc, int gift, Span span) {
        RecipeGraph graph = pass.run().graph();
        int target = graph.gifts().target(gift);
        BigInteger seed = graph.gifts().seed(gift);
        boolean loop = graph.position()[target] > graph.position()[graph.procs().owner(proc)] && seed.signum() > 0;
        BigInteger given = loop ? loop(pass, proc, gift, span.to()).subtract(loop(pass, proc, gift, span.from()))
                : span.to().subtract(span.from()).multiply(together(graph.gifts(), proc, gift));
        pass.table().add(RecipeTable.POOL, target, given);
        if (loop && span.from().signum() == 0) {
            pass.table().add(RecipeTable.FLOOR, target, seed);
        }
    }

    /** Whether no earlier gift of {@code proc} goes to the same node as {@code gift}. */
    private static boolean firstTo(RecipeByproducts gifts, int proc, int gift) {
        for (int other = gifts.from(proc); other < gift; other++) {
            if (gifts.target(other) == gifts.target(gift)) {
                return false;
            }
        }
        return true;
    }

    /** What every gift of {@code proc} to the node of {@code gift} gives per craft. */
    private static BigInteger together(RecipeByproducts gifts, int proc, int gift) {
        BigInteger total = BigInteger.ZERO;
        for (int other = gift; other < gifts.to(proc); other++) {
            if (gifts.target(other) == gifts.target(gift)) {
                total = total.add(BigInteger.valueOf(gifts.amount(other)));
            }
        }
        return total;
    }

    /**
     * What a gift that goes round may give ({@code amount} per craft, the process's gifts to the node together): its node
     * is needed below the process, one craft needing {@code seed} of it
     * and every craft at most that much, so the crafts run in turn need the seed, then each at most
     * {@code seed - amount} more than the one before gave back, from elsewhere; of what the crafts need in all
     * ({@link RecipeSeeds#need}) only the rest may come back, at most what the crafts after the first give of their
     * own need, in exact amounts. The seed itself stays the node's floor: never met by its pool.
     */
    private static BigInteger loop(RecipePass pass, int proc, int gift, BigInteger crafts) {
        if (crafts.signum() == 0) {
            return BigInteger.ZERO;
        }
        RecipeByproducts gifts = pass.run().graph().gifts();
        BigInteger amount = together(gifts, proc, gift);
        BigInteger seed = gifts.seed(gift);
        BigInteger need = pass.run().seeds().need(proc, gifts.target(gift), crafts);
        BigInteger later = crafts.subtract(BigInteger.ONE);
        BigInteger outside = seed.add(later.multiply(seed.subtract(amount).max(BigInteger.ZERO)));
        BigInteger back = later.multiply(seed.min(amount));
        return need.subtract(outside).max(BigInteger.ZERO).min(back);
    }

    /** Asks every slot of {@code crafts} crafts of {@code proc}. */
    static void request(RecipePass pass, int proc, BigInteger crafts) {
        RecipeProcs procs = pass.run().graph().procs();
        for (int edge = procs.from(proc); edge < procs.to(proc); edge++) {
            BigInteger units = crafts.multiply(BigInteger.valueOf(pass.run().graph().edges().units(edge)));
            if (pass.run().graph().edges().forward(edge)) {
                forward(pass, edge, units);
            } else {
                back(pass, edge, units, procs.owner(proc));
            }
        }
    }

    /**
     * A slot whose key is not visited yet: its substitutes in stock first, the rest asked of the key. A slot the stock
     * holds no substitute of asks its key all its units, so it walks nothing ({@link RecipeRun#plain}).
     */
    private static void forward(RecipePass pass, int edge, BigInteger units) {
        RecipeGraph graph = pass.run().graph();
        RecipeEdges edges = graph.edges();
        int target = edges.target(edge);
        BigInteger template = BigInteger.valueOf(edges.template(edge));
        if (pass.run().plain(edge, pass.ledger())) {
            pass.table().add(RecipeTable.DEMAND, target, units.multiply(template));
            return;
        }
        ForwardSlot slot = new ForwardSlot(pass, target, template);
        RecipeSlotWalk walk = new RecipeSlotWalk(pass.ledger(), edges.input(edge), graph.nodes().key(target), slot)
                .walk(units);
        BigInteger demand = walk.open().add(walk.covered()).multiply(template);
        pass.table().add(RecipeTable.DEMAND, target, demand);
        if (slot.took) {
            pass.reclaims().asked(target, demand);
        }
    }

    /**
     * A forward slot's own key: counted in whole templates of the stock (its node takes it when visited); substitutes
     * met after its place are recorded, given back where the node is crafted ({@link RecipeReclaims}).
     */
    private static final class ForwardSlot implements RecipeSlotWalk.Own {
        private final RecipePass pass;
        private final int target;
        private final BigInteger template;
        private boolean took;

        ForwardSlot(RecipePass pass, int target, BigInteger template) {
            this.pass = pass;
            this.target = target;
            this.template = template;
        }

        @Override
        public BigInteger own(BigInteger open) {
            return pass.ledger().left(pass.run().graph().nodes().key(target)).divide(template).min(open);
        }

        @Override
        public void after(AEKey key, BigInteger amount, BigInteger units) {
            took = true;
            pass.reclaims().add(target, key, amount, units.multiply(template));
        }
    }

    /**
     * A back slot: its key's crafts are decided, so its units come from the network's stock, or lack. A slot that takes
     * the process's own key back meets it from the key's pool first, which the crafts' own surplus fills; a slot that
     * goes round through other keys takes no pool, whose crafts may wait for this very slot.
     */
    private static void back(RecipePass pass, int edge, BigInteger units, int owner) {
        RecipeGraph graph = pass.run().graph();
        RecipeEdges edges = graph.edges();
        int target = edges.target(edge);
        BackSlot slot = new BackSlot(pass, target, BigInteger.valueOf(edges.template(edge)), target == owner);
        BigInteger open = pass.run().plain(edge, pass.ledger()) ? units.subtract(slot.own(units))
                : new RecipeSlotWalk(pass.ledger(), edges.input(edge), graph.nodes().key(target), slot).walk(units)
                        .open();
        pass.table().add(RecipeTable.LACK, target, open.multiply(slot.template()));
    }

    /** A back slot's own key: whole templates from its pool (only where it is the process's own key), then stock. */
    private record BackSlot(RecipePass pass, int target, BigInteger template, boolean self)
            implements RecipeSlotWalk.Own {
        @Override
        public BigInteger own(BigInteger units) {
            BigInteger pooled = self ? pass.table().get(RecipeTable.POOL, target).divide(template).min(units)
                    : BigInteger.ZERO;
            pass.table().take(target, pooled.multiply(template));
            AEKey key = pass.run().graph().nodes().key(target);
            BigInteger stocked = pass.ledger().left(key).divide(template).min(units.subtract(pooled));
            pass.ledger().take(key, stocked.multiply(template));
            return pooled.add(stocked);
        }
    }

    /** The crafts of a process after its first {@code from} up to {@code to}. */
    private record Span(BigInteger from, BigInteger to) {
    }
}
