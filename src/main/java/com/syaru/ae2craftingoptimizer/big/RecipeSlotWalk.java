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
 * key before it where the job crafts the key.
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
        if (!ledger.lists(node)) {
            ownShare();
        }
        return this;
    }

    /** Walks the stock's keys of {@code stack}'s family; whether the node's own place is passed after it. */
    private boolean family(GenericStack stack, boolean passed) {
        BigInteger each = BigInteger.valueOf(stack.amount());
        for (AEKey key : ledger.family(stack.what())) {
            if (open.signum() == 0 || each.signum() <= 0) {
                return passed;
            }
            if (key.equals(node)) {
                ownShare();
            } else if (ledger.valid(input, key)) {
                substitute(key, each, passed);
            }
        }
        return passed;
    }

    /** Takes whole templates of substitute {@code key}, {@code each} per unit, for the open units. */
    private void substitute(AEKey key, BigInteger each, boolean passed) {
        BigInteger whole = ledger.left(key).divide(each).min(open);
        ledger.take(key, whole.multiply(each));
        own.took(key, whole.multiply(each), whole);
        open = open.subtract(whole);
        if (passed && whole.signum() > 0) {
            own.after(key, whole.multiply(each), whole);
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

        /** {@code amount} of substitute {@code key} met {@code units} units after the node's own place. */
        default void after(AEKey key, BigInteger amount, BigInteger units) {
            // only a slot whose node may still be crafted takes them back
        }
    }
}
