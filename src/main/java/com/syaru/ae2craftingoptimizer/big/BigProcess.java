package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/** {@code CraftingTreeProcess} with exact amounts. */
final class BigProcess {
    private static final int LIMIT_QUANTITY = 1;
    private static final int CONTAINERS = 2;

    final IPatternDetails details;
    boolean possible = true;
    private final BigNode parent;
    private final BigNode[] inputs;
    private final BigInteger[] multipliers;
    private final int flags;

    BigProcess(BigNode parent, IPatternDetails details) {
        this.parent = parent;
        this.details = details;
        this.flags = flags(parent.calc().world(), details);
        IPatternDetails.IInput[] slots = details.getInputs();
        this.inputs = new BigNode[slots.length];
        this.multipliers = new BigInteger[slots.length];
        for (int x = 0; x < slots.length; x++) {
            inputs[x] = node(slots[x]);
            multipliers[x] = BigInteger.valueOf(slots[x].getMultiplier());
        }
    }

    private BigNode node(IPatternDetails.IInput input) {
        return new BigNode(parent.calc(), input.getPossibleInputs()[0], this, input);
    }

    /** {@code updateLimitQty}: an output that is also an input, or a container item, crafts one by one. */
    private static int flags(PlanWorld world, IPatternDetails details) {
        int flags = 0;
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack primary = input.getPossibleInputs()[0];
            if (isOutput(details, primary)) {
                flags |= LIMIT_QUANTITY;
            }
            if (world.remaining(input, primary.what()) != null) {
                flags |= LIMIT_QUANTITY | CONTAINERS;
            }
        }
        return flags;
    }

    private static boolean isOutput(IPatternDetails details, GenericStack primary) {
        for (GenericStack output : details.getOutputs()) {
            if (output.what().matches(primary)) {
                return true;
            }
        }
        return false;
    }

    BigCalculation calc() {
        return parent.calc();
    }

    BigNode parentNode() {
        return parent;
    }

    /** Hands each input node its place in the DAG of the node this process belongs to. */
    void inherit(VmTrace trace) {
        for (int x = 0; x < inputs.length; x++) {
            inputs[x].inherit(trace.child(x));
        }
    }

    boolean notRecursive(IPatternDetails other) {
        return parent.notRecursive(other);
    }

    boolean limitsQuantity() {
        return (flags & LIMIT_QUANTITY) != 0;
    }

    /** {@code request}: inputs, container items back, outputs in, crafts and bytes counted. */
    void request(BigSimState inv, BigInteger times) throws BranchFailure, TooComplex {
        Guard guard = calc().guard();
        guard.step();
        BigCounter containers = (flags & CONTAINERS) != 0 ? new BigCounter() : null;
        for (int x = 0; x < inputs.length; x++) {
            BigInteger amount = guard.mul(multipliers[x], times);
            inputs[x].request(inv, amount, containers);
        }
        if (containers != null) {
            returnContainers(inv, containers);
        }
        for (GenericStack output : details.getOutputs()) {
            inv.insert(output.what(), guard.mul(BigInteger.valueOf(output.amount()), times), true);
        }
        inv.addCrafting(details, times);
        inv.bytes().addPlain(times);
    }

    private static void returnContainers(BigSimState inv, BigCounter containers) {
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : containers.entries()) {
            inv.insert(entry.getKey(), entry.getValue(), true);
            inv.bytes().addStack(entry.getKey(), entry.getValue(), BigInteger.ONE);
        }
    }

    BigInteger outputCount(AEKey what) {
        BigInteger total = BigInteger.ZERO;
        for (GenericStack output : details.getOutputs()) {
            if (what.matches(output)) {
                total = calc().guard().add(total, BigInteger.valueOf(output.amount()));
            }
        }
        return total;
    }

    BigInteger nodeCount() {
        BigInteger total = BigInteger.ZERO;
        for (BigNode node : inputs) {
            total = total.add(node.nodeCount());
        }
        return total;
    }

    boolean hasMultiplePaths() {
        boolean multiple = false;
        for (int i = 0; i < inputs.length && !multiple; i++) {
            multiple = inputs[i].hasMultiplePaths();
        }
        return multiple;
    }

    /** What {@code times} crafts of this pattern take from the nodes below, by node key. */
    void addNeeds(BigInteger times, BigCounter needs) {
        for (int x = 0; x < inputs.length; x++) {
            needs.add(inputs[x].what(), multipliers[x].multiply(times));
        }
    }
}
