package com.lhy.ae2utility.card;

import appeng.me.service.CraftingService;

/** The crafting service whose providers this thread is asked about. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public final class NbtTearSimulationEnv {
    private static final ThreadLocal<CraftingService> CONTEXT = new ThreadLocal<>();

    private NbtTearSimulationEnv() {
    }

    public static NbtTearScope enter(CraftingService value) {
        return NbtTearScope.enter(CONTEXT, value);
    }

    public static CraftingService get() {
        return CONTEXT.get();
    }
}
