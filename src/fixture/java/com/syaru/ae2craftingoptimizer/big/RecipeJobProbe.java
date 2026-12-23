package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Fixture probe of the loop checks ({@link RecipeLoops}) on one pass that takes each key's first pattern: whether the
 * job, run in its order, finishes the pass's crafts ({@link RecipeJobRun}), and what a loop's keys hold without the
 * loop ({@link RecipeLoopSupply}).
 */
public final class RecipeJobProbe {
    private final RecipePass pass;

    private RecipeJobProbe(RecipePass pass) {
        this.pass = pass;
    }

    /** The pass of {@code amount} of {@code calc}'s key on {@code network}, each key's first pattern. */
    public static RecipeJobProbe of(BigCalculation calc, BigStock network, BigInteger amount) {
        try {
            RecipeGraph graph = RecipeGraph.compile(calc.world(), calc.what());
            BitSet running = RecipeViable.running(graph, new RecipeLedger(network, calc.what(), calc.world()));
            RecipeRun run = new RecipeRun(graph, calc.policies(), running);
            RecipePass pass = new RecipePass(run, new RecipeLedger(network, calc.what(), calc.world()), null, false);
            pass.plan(amount);
            return new RecipeJobProbe(pass);
        } catch (PlanCancelled cancelled) {
            throw new IllegalStateException(cancelled);
        }
    }

    /** The crafts the pass runs of {@code key}'s first pattern. */
    public BigInteger crafts(AEKey key) {
        return pass.table().get(RecipeTable.CRAFTS, proc(key));
    }

    /** Whether the job, run in its order, finishes every craft of the pass. */
    public boolean finishes() {
        try {
            return RecipeJobRun.finishes(pass);
        } catch (PlanCancelled cancelled) {
            throw new IllegalStateException(cancelled);
        }
    }

    /** What each of {@code loop}'s keys holds without the loop that {@code giver}'s first pattern gives back. */
    public Map<AEKey, BigInteger> supply(AEKey giver, AEKey... loop) {
        RecipeGraph graph = pass.run().graph();
        BitSet nodes = new BitSet();
        for (AEKey key : loop) {
            nodes.set(graph.nodes().id(key));
        }
        BigInteger[] got = new RecipeLoopSupply(pass, proc(giver), nodes).got();
        Map<AEKey, BigInteger> supply = new LinkedHashMap<>();
        for (AEKey key : loop) {
            supply.put(key, got[graph.nodes().id(key)]);
        }
        return supply;
    }

    private int proc(AEKey key) {
        RecipeGraph graph = pass.run().graph();
        int node = graph.nodes().id(key);
        for (int proc = 0; proc < graph.procs().size(); proc++) {
            if (graph.procs().owner(proc) == node) {
                return proc;
            }
        }
        throw new IllegalArgumentException("no pattern makes " + key);
    }
}
