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

    /** Gives the products of {@code crafts} crafts of {@code proc}; the gifts of one process to one key count as one. */
    static void give(RecipePass pass, int proc, BigInteger crafts) {
        RecipeByproducts gifts = pass.run().graph().gifts();
        for (int gift = gifts.from(proc); gift < gifts.to(proc); gift++) {
            if (firstTo(gifts, proc, gift)) {
                giveOne(pass, proc, gift, crafts);
            }
        }
    }

    private static void giveOne(RecipePass pass, int proc, int gift, BigInteger crafts) {
        RecipeGraph graph = pass.run().graph();
        int target = graph.gifts().target(gift);
        long amount = together(graph.gifts(), proc, gift);
        long seed = graph.gifts().seed(gift);
        boolean ahead = graph.position()[target] > graph.position()[graph.procs().owner(proc)];
        BigInteger given = ahead && seed > 0 ? loop(pass, proc, gift, crafts)
                : crafts.multiply(BigInteger.valueOf(amount));
        RecipeTable.add(pass.table().pool(), target, given);
        if (ahead && seed > 0) {
            RecipeTable.add(pass.table().floor(), target, BigInteger.valueOf(seed));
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
    private static long together(RecipeByproducts gifts, int proc, int gift) {
        long total = 0;
        for (int other = gift; other < gifts.to(proc); other++) {
            total = gifts.target(other) == gifts.target(gift) ? Exact.add(total, gifts.amount(other)) : total;
        }
        return total < 0 ? Long.MAX_VALUE : total;
    }

    /**
     * What a gift that goes round may give ({@code amount} per craft, the process's gifts to the node together): its node
     * is needed below the process, one craft needing {@code seed} of it
     * and every craft at most that much, so the crafts run in turn need the seed, then each at most
     * {@code seed - amount} more than the one before gave back, from elsewhere; of what the crafts need in all
     * ({@link RecipeSeeds#need}) only the rest may come back, at most what the crafts after the first give of their
     * own need, and nothing for crafts beyond a long. The seed itself stays the node's floor: never met by its pool.
     */
    private static BigInteger loop(RecipePass pass, int proc, int gift, BigInteger crafts) {
        if (Guard.outside(crafts)) {
            return BigInteger.ZERO;
        }
        RecipeByproducts gifts = pass.run().graph().gifts();
        long amount = together(gifts, proc, gift);
        long seed = gifts.seed(gift);
        BigInteger need = BigInteger.valueOf(pass.run().seeds().need(proc, gifts.target(gift), crafts.longValue()));
        BigInteger outside = BigInteger.valueOf(seed).add(crafts.subtract(BigInteger.ONE)
                .multiply(BigInteger.valueOf(Math.max(seed - amount, 0L))));
        BigInteger back = crafts.subtract(BigInteger.ONE).multiply(BigInteger.valueOf(Math.min(seed, amount)));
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

    /** A slot whose key is not visited yet: its substitutes in stock first, the rest asked of the key. */
    private static void forward(RecipePass pass, int edge, BigInteger units) {
        RecipeGraph graph = pass.run().graph();
        RecipeEdges edges = graph.edges();
        int target = edges.target(edge);
        AEKey key = graph.nodes().key(target);
        BigInteger template = BigInteger.valueOf(edges.template(edge));
        RecipeLedger ledger = pass.ledger();
        RecipeSlotWalk walk = new RecipeSlotWalk(ledger, edges.input(edge), key,
                open -> ledger.left(key).divide(template).min(open)).walk(units);
        RecipeTable.add(pass.table().demand(), target, walk.open().add(walk.covered()).multiply(template));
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
        RecipeSlotWalk walk = new RecipeSlotWalk(pass.ledger(), edges.input(edge), graph.nodes().key(target),
                slot::meet).walk(units);
        RecipeTable.add(pass.table().lack(), target, walk.open().multiply(slot.template()));
    }

    /** A back slot's own key: whole templates from its pool (only where it is the process's own key), then stock. */
    private record BackSlot(RecipePass pass, int target, BigInteger template, boolean own) {
        BigInteger meet(BigInteger units) {
            BigInteger pooled = own ? RecipeTable.get(pass.table().pool(), target).divide(template).min(units)
                    : BigInteger.ZERO;
            pass.table().take(target, pooled.multiply(template));
            AEKey key = pass.run().graph().nodes().key(target);
            BigInteger stocked = pass.ledger().left(key).divide(template).min(units.subtract(pooled));
            pass.ledger().take(key, stocked.multiply(template));
            return pooled.add(stocked);
        }
    }
}
