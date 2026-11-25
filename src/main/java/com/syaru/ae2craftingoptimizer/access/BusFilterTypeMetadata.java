package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;

/** A private, native bus filter can supply one representative key per known type. */
public interface BusFilterTypeMetadata {
    void aco$markNativeBusFilter();

    Iterable<AEKey> aco$filterItems();
}
