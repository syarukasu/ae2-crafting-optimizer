package com.syaru.ae2craftingoptimizer.runtime.audit;

/**
 * What a network must be, asked at every order, for ACO to plan the order although a mixin read in {@link AuditedMixins}
 * is on AE2's planning classes: where it holds, that mixin leaves AE2's plan as it is.
 */
public enum PlanningTerm {
    /** ACO runs every CPU of the grid: the mixin plans differently for its own mod's CPUs alone. */
    KNOWN_CPUS,
    /** Thunderbolt 2 has AE2's calculation, and none of its planning engines, chosen for the grid. */
    THUNDERBOLT_STANDARD,
    /**
     * No provider of the grid offers a composite pattern of AE2 Patterns (ae2mrp), or that mod registered the planner
     * policy by which ACO's planner spreads it.
     */
    NO_COMPOSITES
}
