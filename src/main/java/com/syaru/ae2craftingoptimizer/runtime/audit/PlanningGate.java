package com.syaru.ae2craftingoptimizer.runtime.audit;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Predicate;

/**
 * What the mixins of other mods leave of ACO's planning of normal orders ({@link PlanningVetoes}): nothing
 * ({@code vetoed}), or the orders of networks of which every one of {@code terms} holds (none: every order).
 */
public record PlanningGate(boolean vetoed, Set<PlanningTerm> terms) {
    static final PlanningGate CLEAR = new PlanningGate(false, Set.of());
    static final PlanningGate VETOED = new PlanningGate(true, Set.of());

    static PlanningGate asking(PlanningTerm term) {
        return new PlanningGate(false, Set.of(term));
    }

    /** This gate and {@code other}: closed where either is, else asking what both ask. */
    PlanningGate and(PlanningGate other) {
        EnumSet<PlanningTerm> both = EnumSet.noneOf(PlanningTerm.class);
        both.addAll(terms);
        both.addAll(other.terms);
        return new PlanningGate(vetoed || other.vetoed, Collections.unmodifiableSet(both));
    }

    /** Whether ACO plans the order of a network that {@code holds} says each term of. */
    public boolean allows(Predicate<PlanningTerm> holds) {
        if (vetoed) {
            return false;
        }
        for (PlanningTerm term : terms) {
            if (!holds.test(term)) {
                return false;
            }
        }
        return true;
    }
}
