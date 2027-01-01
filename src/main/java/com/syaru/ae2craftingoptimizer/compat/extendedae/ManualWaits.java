package com.syaru.ae2craftingoptimizer.compat.extendedae;

import com.extendedae_plus.api.crafting.IManualCraftingState;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;

/**
 * What ExtendedAE Plus' hooks on a CPU logic await beside its job: items missing from a craft the player started all the
 * same, which the logic takes as they come. Set as the craft is submitted, they only become fewer until it ends. No class of
 * the mod is loaded without those hooks.
 */
public final class ManualWaits {
    private static final boolean ACTIVE = ForeignMixins.manualWaits();

    private ManualWaits() {
    }

    /** Whether {@code logic}, a crafting CPU's, awaits any such item. */
    public static boolean any(Object logic) {
        return ACTIVE && State.any(logic);
    }

    /** Linked only with the mod's hooks there. */
    private static final class State {
        private State() {
        }

        static boolean any(Object logic) {
            return logic instanceof IManualCraftingState state && !state.eap$getManualWaitingSnapshot().isEmpty();
        }
    }
}
