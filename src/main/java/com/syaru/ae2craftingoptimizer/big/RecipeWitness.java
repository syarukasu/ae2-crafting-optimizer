package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.BitSet;

/**
 * A quick proof that crafts a careful pass considers leave something new missing ({@link RecipeChoice}): one path down
 * from them, depth first, where the part of their demand that path alone carries already runs a leaf short. The rest of
 * the demand only adds to it, every step only grows with what it is asked (a pool or the stock meets at most what is
 * left, crafts round up, substitutes cover at most what the stock holds of them), and a node no craft gives a product
 * to has no pool the probe could add to, so such a path proves the whole probe would lack too ({@link RecipeProbe}).
 * A path that passes a node something is given to, or a key a planner policy splits, proves nothing, and where no path
 * proves it the probe decides. Each node is tried once, by the first path that reaches it.
 */
final class RecipeWitness {
    private final RecipePass pass;
    private final BitSet tried = new BitSet();
    private final IntArrayList nodes = new IntArrayList();
    private final ObjectArrayList<BigInteger> demands = new ObjectArrayList<>();

    RecipeWitness(RecipePass pass) {
        this.pass = pass;
    }

    /** Whether one path below {@code crafts} crafts of {@code proc} runs a leaf short. */
    boolean shortBelow(int proc, BigInteger crafts) throws PlanCancelled {
        ask(proc, crafts);
        while (!nodes.isEmpty()) {
            pass.run().step();
            int node = nodes.popInt();
            BigInteger demand = demands.pop();
            if (!tried.get(node) && proves(node) && follow(node, demand)) {
                return true;
            }
            tried.set(node);
        }
        return false;
    }

    /** Whether a path through {@code node} can prove anything: nothing is given to it, and no policy splits it. */
    private boolean proves(int node) {
        PolicySessions policies = pass.run().policies();
        AEKey key = pass.run().graph().nodes().key(node);
        return !pass.run().seeds().gifted(node) && !(policies.any() && policies.controls(key));
    }

    /** Asks {@code demand} more of {@code node}: whether it runs a leaf short there, else its added crafts ask on. */
    private boolean follow(int node, BigInteger demand) {
        RecipeGraph graph = pass.run().graph();
        BigInteger base = pass.table().get(RecipeTable.DEMAND, node);
        BigInteger before = pass.open(node, base);
        BigInteger after = pass.open(node, base.add(demand));
        if (after.compareTo(before) <= 0) {
            return false;
        }
        if (graph.nodes().kind(node) != RecipeNodes.CRAFT || graph.usable(node) == 0) {
            return graph.nodes().kind(node) != RecipeNodes.EMIT;
        }
        int proc = RecipeChoice.first(pass.run(), node);
        BigInteger had = before.signum() > 0 ? pass.crafts(proc, before) : BigInteger.ZERO;
        ask(proc, pass.crafts(proc, after).subtract(had));
        return false;
    }

    /** Pushes what {@code crafts} crafts of {@code proc} ask of each forward slot's key, last slot first. */
    private void ask(int proc, BigInteger crafts) {
        RecipeGraph graph = pass.run().graph();
        RecipeEdges edges = graph.edges();
        for (int edge = graph.procs().to(proc) - 1; edge >= graph.procs().from(proc) && crafts.signum() > 0; edge--) {
            int target = edges.target(edge);
            if (edges.forward(edge) && target >= 0 && !tried.get(target)) {
                BigInteger units = crafts.multiply(BigInteger.valueOf(edges.units(edge)));
                BigInteger open = units.subtract(substitutes(edge, units)).max(BigInteger.ZERO);
                nodes.add(target);
                demands.add(open.multiply(BigInteger.valueOf(edges.template(edge))));
            }
        }
    }

    /** The most units of a slot the stock's substitutes could cover (keys the slot accepts besides its node's). */
    private BigInteger substitutes(int edge, BigInteger units) {
        RecipeEdges edges = pass.run().graph().edges();
        BigInteger covered = BigInteger.ZERO;
        if (pass.run().plain(edge, pass.ledger())) {
            return covered;
        }
        for (GenericStack stack : edges.input(edge).getPossibleInputs()) {
            covered = covered.add(family(edge, stack, units.subtract(covered)));
        }
        return covered;
    }

    /** What the substitutes of {@code stack}'s family could cover of the slot, up to {@code open} units or a little past. */
    private BigInteger family(int edge, GenericStack stack, BigInteger open) {
        RecipeEdges edges = pass.run().graph().edges();
        AEKey own = pass.run().graph().nodes().key(edges.target(edge));
        BigInteger covered = BigInteger.ZERO;
        for (AEKey key : pass.ledger().family(stack.what())) {
            if (covered.compareTo(open) >= 0) {
                return covered;
            }
            covered = covered.add(own.equals(key) ? BigInteger.ZERO : each(edges.input(edge), stack, key));
        }
        return covered;
    }

    /** The units substitute {@code key} of {@code stack}'s family can meet of the slot, 0 where it does not take it. */
    private BigInteger each(IPatternDetails.IInput input, GenericStack stack, AEKey key) {
        long each = stack.amount();
        return each > 0 && pass.ledger().valid(input, key)
                ? pass.ledger().left(key).divide(BigInteger.valueOf(each)) : BigInteger.ZERO;
    }
}
