package com.syaru.ae2craftingoptimizer.runtime;

/** Internal bridge to AE2's own, already published external storage cache. */
public interface CompositeView {
    CompositeSnapshot aco$cache();

    boolean aco$canReadCache();
}
