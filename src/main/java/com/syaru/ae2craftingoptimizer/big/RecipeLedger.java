package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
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
    /** The uses left in the tools taken so far, per tool and how many one of it lasts. */
    private final Object2ObjectOpenHashMap<Tool, BigInteger> spare = new Object2ObjectOpenHashMap<>();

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

    /** How many units of the slot one item of {@code key} meets, more than one of a tool it leaves worn. */
    BigInteger lasts(IPatternDetails.IInput input, AEKey key) {
        long uses = world.uses(input, key);
        return uses > 1 && !root.equals(world.remaining(input, key)) ? BigInteger.valueOf(uses) : BigInteger.ONE;
    }

    /** What this pass took of {@code key}. */    BigInteger took(AEKey key) {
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

    /** A tool, and how many units one of it lasts in a slot. */
    private record Tool(AEKey key, BigInteger lasts) {
    }

    /** The units tools met, and how many more of them were taken for it. */
    record Uses(BigInteger units, BigInteger items) {
    }

    /**
     * Meets up to {@code units} from tools {@code key}, each of which lasts {@code lasts}, in a slot of {@code lanes} lanes
     * ({@link ToolLanes}): by what is left in those taken before, whichever slot they were taken for, where a craft holds
     * one tool; then by more of them.
     */
    Uses wear(AEKey key, BigInteger lasts, BigInteger units, long lanes) {
        BigInteger left = lanes > 1 ? BigInteger.ZERO : spare(key, lasts, units);
        BigInteger open = units.subtract(left);
        BigInteger items = lend(key, ToolLanes.tools(open, lanes, lasts.longValueExact()));
        BigInteger met = ToolLanes.units(items, lanes, lasts.longValueExact()).min(open);
        spare.merge(new Tool(key, lasts), items.multiply(lasts).subtract(met), BigInteger::add);
        return new Uses(left.add(met), items);
    }

    /** {@code units} uses are left in the tools {@code key} taken from the stock. */
    void spared(AEKey key, BigInteger lasts, BigInteger units) {
        if (units.signum() > 0) {
            spare.merge(new Tool(key, lasts), units, BigInteger::add);
        }
    }

    /** Up to {@code units} uses of what is left in the tools {@code key} taken so far. */
    BigInteger spare(AEKey key, BigInteger lasts, BigInteger units) {
        Tool tool = new Tool(key, lasts);
        BigInteger left = spare.getOrDefault(tool, BigInteger.ZERO);
        BigInteger met = left.min(units);
        if (met.signum() > 0) {
            spare.put(tool, left.subtract(met));
        }
        return met;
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
