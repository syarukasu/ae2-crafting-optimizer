package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** A private, native bus filter can supply one representative key per known type. */
public interface BusFilterTypeMetadata {
    void aco$markNativeBusFilter();

    @Nullable List<AEKey> aco$filterTypeRepresentatives();
}
