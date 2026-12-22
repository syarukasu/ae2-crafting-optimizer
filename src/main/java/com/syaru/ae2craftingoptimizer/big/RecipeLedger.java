package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * What a recipe pass takes from the network: the snapshot's amounts less what the pass took so far, the root's own key
 * never (AE2 ignores it). A slot's substitutes are taken here before its node is asked, for what the node's own stock
 * cannot cover: every other key of a possible input's family the slot accepts, in whole templates of that input, in
 * AE2's order. The node's own key comes first, as it does in AE2's template step and in the job's extraction, so a
 * plan never leaves a slot's primary input to another slot that would take it first.
 */
final class RecipeLedger {
    private final BigStock network;
    private final AEKey root;
    private final PlanWorld world;
    private final Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> taken;

    RecipeLedger(BigStock network, AEKey root, PlanWorld world) {
        this(network, root, world, new Object2ObjectLinkedOpenHashMap<>());
    }

    private RecipeLedger(BigStock network, AEKey root, PlanWorld world,
            Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> taken) {
        this.network = network;
        this.root = root;
        this.world = world;
        this.taken = taken;
    }

    /** A copy a speculative pass may take from without touching this one. */
    RecipeLedger fork() {
        return new RecipeLedger(network, root, world, new Object2ObjectLinkedOpenHashMap<>(taken));
    }

    /** What the network still holds of {@code key} for this pass. */
    BigInteger left(AEKey key) {
        if (key.equals(root)) {
            return BigInteger.ZERO;
        }
        BigInteger used = taken.get(key);
        BigInteger amount = network.amount(key);
        return used == null ? amount : amount.subtract(used);
    }

    /** Takes up to {@code max} of {@code key}; what it took. */
    BigInteger take(AEKey key, BigInteger max) {
        if (max.signum() <= 0) {
            return BigInteger.ZERO;
        }
        BigInteger amount = left(key).min(max);
        if (amount.signum() > 0) {
            taken.merge(key, amount, BigInteger::add);
            return amount;
        }
        return BigInteger.ZERO;
    }

    /**
     * Takes from a slot's substitutes in stock what {@code node}'s own stock (in templates of {@code template}) leaves
     * of {@code units}; the units still asked of the node.
     */
    BigInteger substitutes(IPatternDetails.IInput input, AEKey node, BigInteger units, long template) {
        BigInteger own = left(node).divide(BigInteger.valueOf(template));
        if (own.compareTo(units) >= 0) {
            return units;
        }
        return own.add(others(input, node, units.subtract(own)));
    }

    private BigInteger others(IPatternDetails.IInput input, AEKey node, BigInteger units) {
        BigInteger open = units;
        for (GenericStack stack : input.getPossibleInputs()) {
            if (open.signum() == 0) {
                return open;
            }
            open = family(input, node, stack, open);
        }
        return open;
    }

    private BigInteger family(IPatternDetails.IInput input, AEKey node, GenericStack stack, BigInteger units) {
        BigInteger open = units;
        BigInteger each = BigInteger.valueOf(stack.amount());
        for (AEKey key : network.family(stack.what())) {
            if (open.signum() > 0 && each.signum() > 0 && !key.equals(node) && world.valid(input, key)) {
                BigInteger whole = left(key).divide(each).min(open);
                take(key, whole.multiply(each));
                open = open.subtract(whole);
            }
        }
        return open;
    }

    /** Everything this pass took, per key. */
    BigCounter used() {
        BigCounter used = new BigCounter();
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : taken.object2ObjectEntrySet()) {
            if (entry.getValue().signum() > 0) {
                used.add(entry.getKey(), entry.getValue());
            }
        }
        return used;
    }
}
