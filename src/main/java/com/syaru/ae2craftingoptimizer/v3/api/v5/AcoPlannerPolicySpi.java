package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.util.Optional;

/** Contract 4 of 4: Planner Policy SPI (AE2 Patterns composite & adaptive redistribution). */
public interface AcoPlannerPolicySpi {

    String id();

    int priority();

    Optional<AcoPlannerSession> openSession(Object grid, Object rootKey);
}
