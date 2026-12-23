package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * The substitutes a pass's slots took from the stock after their node's own place in the job's order
 * ({@link RecipeSlotWalk.Own#after}), per node, with how many such slots asked it and how much. Where the node is then
 * crafted and another slot asks it too (two such slots, or a demand beyond theirs), the job holds its crafts before it reaches those substitutes and takes them first, so a
 * slot the plan gave a substitute would eat crafts the other slot waits for: the pass gives the substitutes back and
 * asks the node for the units they met, so the plan takes what the job will take. A node only one slot asks keeps them:
 * whichever of the key and the substitutes that slot's crafts take first, they take them all.
 */
final class RecipeReclaims {
    private final Int2ObjectOpenHashMap<Asked> nodes = new Int2ObjectOpenHashMap<>();

    /** A substitute's {@code amount} that met {@code items} of a node's key. */
    private record Taken(AEKey key, BigInteger amount, BigInteger items) {
    }

    /** The slots that took substitutes after a node's place: what they took, how many, and what they asked of it. */
    private static final class Asked {
        private final ObjectArrayList<Taken> taken = new ObjectArrayList<>();
        private int slots;
        private BigInteger demand = BigInteger.ZERO;
    }

    private Asked of(int node) {
        return nodes.computeIfAbsent(node, ignored -> new Asked());
    }

    /** Whether no slot holds substitutes it may give back. */
    boolean none() {
        return nodes.isEmpty();
    }

    /** Counts a slot that took substitutes after {@code node}'s place and asked {@code demand} of it. */
    void asked(int node, BigInteger demand) {
        Asked asked = of(node);
        asked.slots++;
        asked.demand = asked.demand.add(demand);
    }

    /** Records that {@code amount} of {@code key} met {@code items} of {@code node}'s key after its place. */
    void add(int node, AEKey key, BigInteger amount, BigInteger items) {
        of(node).taken.add(new Taken(key, amount, items));
    }

    /**
     * Gives back to {@code ledger} what slots took after {@code node}'s place, where another slot asks it too (the node's
     * whole {@code demand} is more than those slots asked, or two slots took); the items of the node they met (0 when
     * none are given back).
     */
    BigInteger reclaim(int node, BigInteger demand, RecipeLedger ledger) {
        Asked asked = nodes.isEmpty() ? null : nodes.remove(node);
        boolean shared = asked != null && (asked.slots > 1 || demand.compareTo(asked.demand) > 0);
        return shared ? giveBack(asked.taken, ledger) : BigInteger.ZERO;
    }

    private static BigInteger giveBack(ObjectArrayList<Taken> list, RecipeLedger ledger) {
        BigInteger items = BigInteger.ZERO;
        for (Taken taken : list) {
            ledger.giveBack(taken.key(), taken.amount());
            items = items.add(taken.items());
        }
        return items;
    }
}
