package cn.dancingsnow.neoecoae.api.me.provider;

/** The parallel providers other mods registered: none. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public final class ECOParallelCraftingProviders {
    private ECOParallelCraftingProviders() {
    }

    public static ECOParallelCraftingProvider find(Object provider) {
        return provider instanceof ECOParallelCraftingProvider parallel ? parallel : null;
    }
}
