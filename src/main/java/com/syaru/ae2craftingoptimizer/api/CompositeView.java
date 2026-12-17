package com.syaru.ae2craftingoptimizer.api;

import com.syaru.ae2craftingoptimizer.runtime.CompositeSnapshot;

/** Internal bridge to AE2's own, already published external storage cache. */
public interface CompositeView {
    CompositeSnapshot aco$cache();

    boolean aco$canReadCache();
}
