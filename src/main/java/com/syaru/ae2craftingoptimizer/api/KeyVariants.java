package com.syaru.ae2craftingoptimizer.api;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;

/**
 * Whether what a pattern takes or makes may differ from its keys in NBT alone, as an optional integration knows it (AE2
 * Utility's NBT tear card). The planner asks here and never names the integration; until one is installed nothing may.
 */
public final class KeyVariants {
    private static volatile Rules rules = new Rules() {
        @Override
        public boolean active() {
            return false;
        }

        @Override
        public boolean variant(AEKey key, AEKey made) {
            return false;
        }

        @Override
        public Scope asking(ICraftingService service, IPatternDetails details) {
            return null;
        }
    };

    private KeyVariants() {
    }

    /** Installs an integration's rules, at mod construction. */
    public static void install(Rules installed) {
        rules = installed;
    }

    public static Rules rules() {
        return rules;
    }

    /** An integration's answers; asked at the first plan at the earliest, never when installed. */
    public interface Rules {
        /** Whether any pattern may take or make a variant. */
        boolean active();

        /** Whether {@code made} may stand for {@code key}, which it differs from in NBT alone. */
        boolean variant(AEKey key, AEKey made);

        /** From now on this thread asks the slots of {@code details} in {@code service}'s network; null where it need not say. */
        Scope asking(ICraftingService service, IPatternDetails details);
    }

    /** The questions asked until it is closed are about one pattern in one network. */
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
