package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * The substitutes a pass's slots took from the stock after their node's own place in the job's order
 * ({@link RecipeSlotWalk.Own#after}), per node, and how many slots asked each node. Where the node is then crafted
 * and another slot asks it too, the job holds its crafts before it reaches those substitutes and takes them first, so a
 * slot the plan gave a substitute would eat crafts the other slot waits for: the pass gives the substitutes back and
 * asks the node for the units they met, so the plan takes what the job will take. A node only one slot asks keeps them:
 * whichever of the key and the substitutes that slot's crafts take first, they take them all.
 */
final class RecipeReclaims {
    private final Int2ObjectOpenHashMap<Asked> nodes = new Int2ObjectOpenHashMap<>();

    /** A substitute's {@code amount} that met {@code items} of a node's key. */
    private record Taken(AEKey key, BigInteger amount, BigInteger items) {
    }

    /** The slots that asked a node, and the substitutes they took after its place. */
    private static final class Asked {
        private final ObjectArrayList<Taken> taken = new ObjectArrayList<>();
        private int slots;
    }

    private Asked of(int node) {
        return nodes.computeIfAbsent(node, ignored -> new Asked());
    }

    /** Counts a slot that asks {@code node}. */
    void asked(int node) {
        of(node).slots++;
    }

    /** Records that {@code amount} of {@code key} met {@code items} of {@code node}'s key after its place. */
    void add(int node, AEKey key, BigInteger amount, BigInteger items) {
        of(node).taken.add(new Taken(key, amount, items));
    }

    /**
     * Gives back to {@code ledger} what slots took after {@code node}'s place, where another slot asks it too; the items
     * of the node they met (0 when none are given back).
     */
    BigInteger reclaim(int node, RecipeLedger ledger) {
        Asked asked = nodes.remove(node);
        ObjectArrayList<Taken> list = asked != null && asked.slots > 1 ? asked.taken : null;
        BigInteger items = BigInteger.ZERO;
        for (int i = 0; list != null && i < list.size(); i++) {
            ledger.giveBack(list.get(i).key(), list.get(i).amount());
            items = items.add(list.get(i).items());
        }
        return items;
    }
}
