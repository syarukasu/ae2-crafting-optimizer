package com.syaru.ae2craftingoptimizer.access;

import com.syaru.ae2craftingoptimizer.optimization.waiting.CraftingWaitingIndex;

/** A crafting CPU (or its logic) whose {@code waitingFor} keys are tracked by a grid's waiting index. */
public interface WaitingKeyHost {
    /**
     * Re-registers every waiting key of this CPU into a freshly cleared index.
     *
     * @return false when this CPU cannot be tracked, so the index must stay on the native path
     */
    boolean aco$bindWaiting(CraftingWaitingIndex index, int epoch);
}
