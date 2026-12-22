package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.math.BigInteger;
import java.util.function.UnaryOperator;

/**
 * One slot's units met in the order the job extracts them ({@code getValidItemTemplates}): each possible input in the
 * slot's order, and within it every key of its family in the network's stock that the slot accepts. A key other than
 * the slot's node is taken from the stock in whole templates of its input (a substitute); the node's own key is met by
 * {@code own} where it comes in that order (or after all, where the stock lists none of it), which counts or takes it
 * as the slot needs.
 */
final class RecipeSlotWalk {
    private final RecipeLedger ledger;
    private final IPatternDetails.IInput input;
    private final AEKey node;
    private final UnaryOperator<BigInteger> own;
    private BigInteger open;
    private BigInteger covered = BigInteger.ZERO;

    RecipeSlotWalk(RecipeLedger ledger, IPatternDetails.IInput input, AEKey node, UnaryOperator<BigInteger> own) {
        this.ledger = ledger;
        this.input = input;
        this.node = node;
        this.own = own;
    }

    /** Meets {@code units}; returns this walk, its {@link #open} and {@link #covered} units set. */
    RecipeSlotWalk walk(BigInteger units) {
        open = units;
        for (GenericStack stack : input.getPossibleInputs()) {
            family(stack);
        }
        if (!ledger.lists(node)) {
            ownShare();
        }
        return this;
    }

    private void family(GenericStack stack) {
        BigInteger each = BigInteger.valueOf(stack.amount());
        for (AEKey key : ledger.family(stack.what())) {
            if (open.signum() == 0 || each.signum() <= 0) {
                return;
            }
            if (key.equals(node)) {
                ownShare();
            } else if (ledger.valid(input, key)) {
                BigInteger whole = ledger.left(key).divide(each).min(open);
                ledger.take(key, whole.multiply(each));
                open = open.subtract(whole);
            }
        }
    }

    private void ownShare() {
        BigInteger met = own.apply(open);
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
}
