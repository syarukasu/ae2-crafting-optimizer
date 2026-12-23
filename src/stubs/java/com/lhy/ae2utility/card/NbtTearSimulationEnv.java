package com.lhy.ae2utility.card;

import appeng.me.service.CraftingService;

/** The crafting service whose providers this thread is asked about. Compile-only signature of AE2 Utility 1.20.1.3. Never bundled. */
public final class NbtTearSimulationEnv {
    private NbtTearSimulationEnv() {
    }

    public static NbtTearScope enter(CraftingService service) {
        throw new AssertionError();
    }
}
