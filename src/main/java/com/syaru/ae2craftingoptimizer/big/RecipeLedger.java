package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * What a recipe pass takes from the network: the snapshot's amounts less what the pass took so far. The root's own key
 * never meets the root's demand (an order crafts what it asks for, as AE2 ignores the output's stock); a slot may take
 * it from the stock as a last resort ({@link RecipeSlotWalk}), which the order's crafts must make up for, as the job
 * hands every product of that key to the requester ({@link RecipePass}). A slot walks its valid stock before its node
 * is asked to craft.
 */
final class RecipeLedger {
    private final BigStock network;
    private final AEKey root;
    private final PlanWorld world;
    private final Object2ObjectLinkedOpenHashMap<AEKey, BigInteger> taken = new Object2ObjectLinkedOpenHashMap<>();

    RecipeLedger(BigStock network, AEKey root, PlanWorld world) {
        this.network = network;
        this.root = root;
        this.world = world;
    }

    /**
     * What the network still holds of {@code key} for this pass toward demand: none of the order's own key, which
     * never meets the order (the planner's prices and shares read this too).
     */
    BigInteger left(AEKey key) {
        return key.equals(root) ? BigInteger.ZERO : stock(key);
    }

    /** What the network still holds of {@code key} for a slot: the order's own key too ({@link RecipeSlotWalk}). */
    BigInteger stock(AEKey key) {
        return network.amount(key).subtract(took(key));
    }

    /** What the network held of {@code key} before this pass. */
    BigInteger snapshot(AEKey key) {
        return network.amount(key);
    }

    /** {@code getRemainingKey}: what a unit of {@code key} in the slot leaves, or null. */
    AEKey remaining(IPatternDetails.IInput input, AEKey key) {
        return world.remaining(input, key);
    }

    /** What this pass took of {@code key}. */
    BigInteger took(AEKey key) {
        BigInteger used = taken.get(key);
        return used == null ? BigInteger.ZERO : used;
    }

    /** The order's own key. */
    AEKey root() {
        return root;
    }

    /** Takes up to {@code max} of {@code key}; what it took. */
    BigInteger take(AEKey key, BigInteger max) {
        return lend(key, max);
    }

    /** Takes up to {@code max} of {@code key} as a seed that comes back; what it took. */
    BigInteger lend(AEKey key, BigInteger max) {
        if (max.signum() <= 0) {
            return BigInteger.ZERO;
        }
        BigInteger amount = stock(key).min(max);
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
