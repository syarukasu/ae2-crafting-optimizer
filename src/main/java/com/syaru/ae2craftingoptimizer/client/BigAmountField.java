package com.syaru.ae2craftingoptimizer.client;

/** AE2's number entry widget with ACO's exact amounts: enabled by the craft amount screen only. */
public interface BigAmountField {
    /** The field's exact-amount state, or null when the field is AE2's own. */
    BigAmountState aco$bigState();

    void aco$setBigState(BigAmountState state);
}
