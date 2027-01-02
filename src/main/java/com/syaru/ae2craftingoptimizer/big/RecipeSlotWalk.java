package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.math.BigInteger;

/**
 * One slot's units met in the order the job extracts them ({@code getValidItemTemplates}): each possible input in the
 * slot's order, and within it every key of its family in the network's stock that the slot accepts. A key other than
 * the slot's node is taken from the stock in whole templates of its input (a substitute); the node's own key is met by
 * {@code own} where it comes in that order (or after all, where the stock lists none of it), which counts or takes it
 * as the slot needs. The job's own crafts of the node's key come where the key's possible input comes (the job holds
 * them by then), so a substitute taken after that place is told to {@code own} ({@link Own#after}): the job takes the
 * key before it where the job crafts the key. The order's own key comes last of all: its stock meets the root's own
 * slots after everything else (the job hands its crafts to the requester, so the order's crafts make up for what such a
 * slot takes, {@link RecipePass}), and a slot whose node is still to be crafted never takes it.
 */
final class RecipeSlotWalk {
    private final RecipeLedger ledger;
    private final IPatternDetails.IInput input;
    private final AEKey node;
    private final Own own;
    private BigInteger open;
    private BigInteger covered = BigInteger.ZERO;

    RecipeSlotWalk(RecipeLedger ledger, IPatternDetails.IInput input, AEKey node, Own own) {
        this.ledger = ledger;
        this.input = input;
        this.node = node;
        this.own = own;
    }

    /** Meets {@code units}; returns this walk, its {@link #open} and {@link #covered} units set. */
    RecipeSlotWalk walk(BigInteger units) {
        open = units;
        boolean passed = false;
        for (GenericStack stack : input.getPossibleInputs()) {
            passed = family(stack, passed || stack.what().getPrimaryKey().equals(node.getPrimaryKey()));
        }
        if (!ledger.lists(node) || node.equals(ledger.root())) {
            ownShare();
        } else if (own.back()) {
            rootLast(passed);
        }
        return this;
    }

    /** Takes the order's own key from the stock for the open units, where the slot takes it. */
    private void rootLast(boolean passed) {
        for (GenericStack stack : input.getPossibleInputs()) {
            if (holdsRoot(stack) && ledger.valid(input, ledger.root())) {
                substitute(ledger.root(), BigInteger.valueOf(stack.amount()), passed);
                return;
            }
        }
    }

    /** Whether the stock's keys of {@code stack}'s family hold the order's own key. */
    private boolean holdsRoot(GenericStack stack) {
        for (AEKey key : ledger.family(stack.what())) {
            if (key.equals(ledger.root())) {
                return true;
            }
        }
        return false;
    }

    /** Walks the stock's keys of {@code stack}'s family; whether the node's own place is passed after it. */
    private boolean family(GenericStack stack, boolean passed) {
        BigInteger each = BigInteger.valueOf(stack.amount());
        for (AEKey key : ledger.family(stack.what())) {
            if (open.signum() == 0 || each.signum() <= 0) {
                return passed;
            }
            meet(key, each, passed);
        }
        return passed;
    }

    /** Meets the open units from {@code key}: the node's own key, or a substitute (never the order's own key here). */
    private void meet(AEKey key, BigInteger each, boolean passed) {
        if (key.equals(node) && !key.equals(ledger.root())) {
            ownShare();
        } else if (!key.equals(ledger.root()) && ledger.valid(input, key)) {
            substitute(key, each, passed);
        }
    }

    /**
     * Takes whole templates of substitute {@code key}, {@code each} per unit, for the open units; a tool the slot leaves worn
     * for as many units as it lasts.
     */
    private void substitute(AEKey key, BigInteger each, boolean passed) {
        BigInteger lasts = each.equals(BigInteger.ONE) ? ledger.lasts(input, key) : BigInteger.ONE;
        if (lasts.compareTo(BigInteger.ONE) > 0) {
            tool(key, lasts);
            return;
        }
        BigInteger whole = ledger.stock(key).divide(each).min(open);
        ledger.take(key, whole.multiply(each));
        own.took(key, whole.multiply(each), whole);
        open = open.subtract(whole);
        if (passed && whole.signum() > 0) {
            own.after(key, whole.multiply(each), whole);
        }
    }

    /** Takes tools {@code key}, each good for {@code lasts} units, for the open units. */
    private void tool(AEKey key, BigInteger lasts) {
        RecipeLedger.Uses met = ledger.wear(key, lasts, open, input.getMultiplier());
        if (met.units().signum() > 0) {
            own.took(key, met.items(), met.units());
            own.tool(key);
            open = open.subtract(met.units());
        }
    }

    private void ownShare() {
        BigInteger met = own.own(open);
        covered = covered.add(met);
        open = open.subtract(met);
    }

    /** The units nothing met. */
    BigInteger open() {
        return open;
    }

    /** The units the node's own key met. */
    BigInteger covered() {
        return covered;
    }

    /** What meets the node's own key in a walk, and hears of the substitutes taken after its place. */
    @FunctionalInterface
    interface Own {
        /** Meets up to {@code open} units of the node's own key; the units met. */
        BigInteger own(BigInteger open);

        /** The slot took {@code amount} of substitute {@code key} from the stock for {@code units} of its units. */
        default void took(AEKey key, BigInteger amount, BigInteger units) {
            // a walk that only counts keeps no record of its substitutes
        }

        /** The slot takes tools {@code key} that it leaves worn: which of them, worn how far, the job sees as it goes. */
        default void tool(AEKey key) {
            // a walk that only counts keeps no record of its tools
        }

        /** Whether the slot's node is crafted already (a back slot): only such a slot takes the order's own key. */
        default boolean back() {
            return false;
        }

        /** {@code amount} of substitute {@code key} met {@code units} units after the node's own place. */
        default void after(AEKey key, BigInteger amount, BigInteger units) {
            // only a slot whose node may still be crafted takes them back
        }
    }
}
