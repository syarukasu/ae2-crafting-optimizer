package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoV5Registry;

/** What add-ons registered through API v5 ({@link AcoV5Registry}): capacity providers, batch targets, planner policies. */
public final class AddOns {
    private static final AcoV5Registry REGISTRY = new AcoV5Registry();

    private AddOns() {
    }

    public static AcoV5Registry registry() {
        return REGISTRY;
    }
}
