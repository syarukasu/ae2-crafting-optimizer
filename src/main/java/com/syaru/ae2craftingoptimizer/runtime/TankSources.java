package com.syaru.ae2craftingoptimizer.runtime;

import java.util.function.Supplier;

/**
 * Where {@link TargetSpaces} gets its views of tanks other than fluids ({@link ExtraTanks}): none until an optional
 * integration installs a factory at mod construction (only when its mods are loaded, so the core loads none of their
 * classes). A factory may answer null (its structural checks failed): the target then shows its fluid tanks only.
 */
public final class TankSources {
    private static volatile Supplier<ExtraTanks> factory;

    private TankSources() {
    }

    /** Installs the factory of the extra views; the last one installed wins. */
    public static void install(Supplier<ExtraTanks> views) {
        factory = views;
    }

    /** A new view, or null when no integration is installed or it declines. */
    static ExtraTanks create() {
        Supplier<ExtraTanks> views = factory;
        return views == null ? null : views.get();
    }
}
