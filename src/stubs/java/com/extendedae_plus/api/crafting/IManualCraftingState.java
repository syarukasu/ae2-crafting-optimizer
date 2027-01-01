package com.extendedae_plus.api.crafting;

import appeng.api.stacks.AEKey;
import java.util.Map;

/** Compile-only stub of ExtendedAE Plus 1.5.5: a CPU logic's items a player is to bring, beside its job's own. */
public interface IManualCraftingState {
    Map<AEKey, Long> eap$getManualWaitingSnapshot();
}
