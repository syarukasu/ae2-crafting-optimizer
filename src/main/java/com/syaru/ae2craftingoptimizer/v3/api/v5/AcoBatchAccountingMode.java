package com.syaru.ae2craftingoptimizer.v3.api.v5;

/** Defines how a committed batch counts against the crafting CPU's per-tick operation budget. */
public enum AcoBatchAccountingMode {
    PER_LOGICAL_EXECUTION,
    SINGLE_PHYSICAL_OPERATION
}
