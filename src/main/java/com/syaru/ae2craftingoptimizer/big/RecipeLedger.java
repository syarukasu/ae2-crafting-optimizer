package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * What a recipe pass takes from the network: the snapshot's amounts less what the pass took so far, the root's own key
 * never toward its demand (an order crafts what it asks for), only as the seed a loop lends and gets back. A slot
 * walks its valid stock before its node is asked to craft ({@link RecipeSlotWalk}).
 */
final class RecipeLedger {
    private final BigStock network;
    private final AEKey root;
    private final PlanWorld world;
    private final RecipeLedger parent;
    private final Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> taken = new Object2ObjectLinkedOpenHashMap<>();

    RecipeLedger(BigStock network, AEKey root, PlanWorld world) {
        this(network, root, world, null);
    }

    private RecipeLedger(BigStock network, AEKey root, PlanWorld world, RecipeLedger parent) {
        this.network = network;
        this.root = root;
        this.world = world;
        this.parent = parent;
    }

    /**
     * A ledger over this one for a probe: it reads what this one left and keeps only its own takes, so it costs the keys
     * the probe takes, never a copy of this one's.
     */
    RecipeLedger overlay() {
        return new RecipeLedger(network, root, world, this);
    }

    /** What the network still holds of {@code key} for this pass. */
    BigInteger left(AEKey key) {
        return key.equals(root) ? BigInteger.ZERO : available(key);
    }

    /** What is left of {@code key}, the root's own key too. */
    private BigInteger available(AEKey key) {
        BigInteger amount = parent == null ? network.amount(key) : parent.available(key);
        BigInteger used = taken.get(key);
        return used == null ? amount : amount.subtract(used);
    }

    /** Takes up to {@code max} of {@code key}; what it took. */
    BigInteger take(AEKey key, BigInteger max) {
        return key.equals(root) ? BigInteger.ZERO : lend(key, max);
    }

    /** Takes up to {@code max} of {@code key} as a seed that comes back, the root's own key too; what it took. */
    BigInteger lend(AEKey key, BigInteger max) {
        if (max.signum() <= 0) {
            return BigInteger.ZERO;
        }
        BigInteger amount = available(key).min(max);
        if (amount.signum() > 0) {
            taken.merge(key, amount, BigInteger::add);
            return amount;
        }
        return BigInteger.ZERO;
    }

    /** Gives back {@code amount} of {@code key} this ledger took. */
    void giveBack(AEKey key, BigInteger amount) {
        taken.computeIfPresent(key, (ignored, used) -> used.subtract(amount));
    }

    /** Whether the snapshot lists {@code key} (a family walk meets it). */
    boolean lists(AEKey key) {
        return network.lists(key);
    }

    /** The snapshot's keys of {@code key}'s family, in the network's order. */
    Iterable<AEKey> family(AEKey key) {
        return network.family(key);
    }

    /** Whether the slot accepts {@code key} ({@code isValid}). */
    boolean valid(IPatternDetails.IInput input, AEKey key) {
        return world.valid(input, key);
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
