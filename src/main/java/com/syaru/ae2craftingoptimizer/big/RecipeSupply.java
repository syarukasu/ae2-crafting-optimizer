package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;

/**
 * What crafts of a process do to the other nodes of a pass: every product besides what they make of their own key (a
 * secondary output, the container a slot leaves, a catalyst that comes back) goes to its key's pool, and every slot asks
 * its key. A product reaches a key not visited yet before that key's demand is met, so it saves crafts there; one
 * that goes round (the key is needed below the process) gives only what the loop can take back, the first craft's need
 * coming from elsewhere ({@link RecipeSeeds}), and is kept apart from the pool: the key's stock comes before it, and a
 * loop the job may not close as planned gives nothing ({@link RecipeLoops}). A slot meets its units in the job's order
 * ({@link RecipeSlotWalk}): the substitutes in stock are taken, and the rest is asked of its key; a back slot, whose
 * key's crafts are already decided, meets its key from the key's pool, then the stock, and lacks the rest. What each
 * slot took is recorded for the job ({@link RecipeTakes}).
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
        if (!RecipeLoops.loop(graph, gift)) {
            pass.table().add(RecipeTable.POOL, target, span.to().subtract(span.from())
                    .multiply(together(graph.gifts(), proc, gift)));
        } else if (!pass.run().banned(gift)) {
            pass.table().add(RecipeTable.LOOP, target,
                    loop(pass, proc, gift, span.to()).subtract(loop(pass, proc, gift, span.from())));
            if (span.from().signum() == 0) {
                pass.table().add(RecipeTable.FLOOR, target, graph.gifts().seed(gift));
            }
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
        RecipeGraph.Procs procs = pass.run().graph().procs();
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
        RecipeGraph.Edges edges = graph.edges();
        int target = edges.target(edge);
        BigInteger asked = units;
        if (!pass.run().plain(edge, pass.ledger())) {
            ForwardSlot slot = new ForwardSlot(pass, edge);
            RecipeSlotWalk walk = new RecipeSlotWalk(pass.ledger(), edges.input(edge), graph.nodes().key(target), slot)
                    .walk(units);
            asked = walk.open().add(walk.covered());
            if (slot.took) {
                pass.takes().reclaims().asked(target, edges.items(edge, asked));
            }
        }
        if (edges.lasts(edge) > 1) {
            pass.table().wear(target, worn(edges, edge, asked), edges.lasts(edge));
        } else {
            pass.table().add(RecipeTable.DEMAND, target, edges.items(edge, asked));
        }
    }

    /**
     * The uses {@code asked} units of tool slot {@code edge} wear: its own, where a craft holds one tool; else every tool
     * its lanes hold whole ({@link ToolLanes}), as the job cannot pass one tool between the lanes of a craft.
     */
    private static BigInteger worn(RecipeGraph.Edges edges, int edge, BigInteger asked) {
        return edges.units(edge) > 1 ? edges.items(edge, asked).multiply(BigInteger.valueOf(edges.lasts(edge))) : asked;
    }

    /**
     * A forward slot's own key: counted in whole templates of the stock (its node takes it when visited); substitutes
     * met after its place are recorded, given back where the node is crafted ({@link RecipeTakes.Reclaims}).
     */
    private static final class ForwardSlot implements RecipeSlotWalk.Own {
        private final RecipePass pass;
        private final int edge;
        private boolean took;

        ForwardSlot(RecipePass pass, int edge) {
            this.pass = pass;
            this.edge = edge;
        }

        @Override
        public BigInteger own(BigInteger open) {
            RecipeGraph.Edges edges = pass.run().graph().edges();
            AEKey key = pass.run().graph().nodes().key(edges.target(edge));
            return edges.met(edge, pass.ledger().left(key)).min(open);
        }

        @Override
        public void took(AEKey key, BigInteger amount, BigInteger units) {
            pass.takes().substitute(edge, key, amount, units);
        }

        @Override
        public void tool(AEKey key) {
            pass.takes().tool(edge, key);
        }

        @Override
        public void after(AEKey key, BigInteger amount, BigInteger units) {
            RecipeGraph.Edges edges = pass.run().graph().edges();
            if (edges.lasts(edge) > 1) {
                return;
            }
            took = true;
            BigInteger items = edges.items(edge, units);
            pass.takes().reclaims().add(edges.target(edge),
                    new RecipeTakes.Reclaims.Taken(key, amount, units, items, edge));
        }
    }

    /**
     * A back slot: its key's crafts are decided, so its units come from the network's stock, or lack. A slot that takes
     * the process's own key back meets it from the key's pool first, which the crafts' own surplus fills; a slot that
     * goes round through other keys takes no pool, whose crafts may wait for this very slot, and neither does a slot
     * that takes the root's key, whose products the job hands to the requester.
     */
    private static void back(RecipePass pass, int edge, BigInteger units, int owner) {
        RecipeGraph graph = pass.run().graph();
        RecipeGraph.Edges edges = graph.edges();
        int target = edges.target(edge);
        BackSlot slot = new BackSlot(pass, edge, target == owner && owner != 0);
        BigInteger open = pass.run().plain(edge, pass.ledger()) ? units.subtract(slot.own(units))
                : new RecipeSlotWalk(pass.ledger(), edges.input(edge), graph.nodes().key(target), slot).walk(units)
                        .open();
        pass.table().add(RecipeTable.LACK, target, edges.items(edge, open));
    }

    /** A back slot's own key: whole templates from its pool (only where it is the process's own key), then stock. */
    private record BackSlot(RecipePass pass, int edge, boolean self) implements RecipeSlotWalk.Own {
        @Override
        public BigInteger own(BigInteger units) {
            RecipeGraph.Edges edges = pass.run().graph().edges();
            int target = edges.target(edge);
            BigInteger pooled = self ? edges.met(edge, pass.table().get(RecipeTable.POOL, target)).min(units)
                    : BigInteger.ZERO;
            pass.table().take(target, edges.items(edge, pooled));
            AEKey key = pass.run().graph().nodes().key(target);
            BigInteger stocked = edges.met(edge, pass.ledger().stock(key)).min(units.subtract(pooled));
            pass.ledger().take(key, edges.items(edge, stocked));
            return pooled.add(stocked);
        }

        @Override
        public void took(AEKey key, BigInteger amount, BigInteger units) {
            pass.takes().substitute(edge, key, amount, units);
        }

        @Override
        public void tool(AEKey key) {
            pass.takes().tool(edge, key);
        }

        @Override
        public boolean back() {
            return true;
        }
    }

    /** The crafts of a process after its first {@code from} up to {@code to}. */
    private record Span(BigInteger from, BigInteger to) {
    }
}
