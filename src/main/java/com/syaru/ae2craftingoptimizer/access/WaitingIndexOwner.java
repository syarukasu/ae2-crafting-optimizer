package com.syaru.ae2craftingoptimizer.access;

import com.syaru.ae2craftingoptimizer.optimization.waiting.CraftingWaitingIndex;

/** The AE2 crafting service that owns a waiting-key index for {@code insertIntoCpus}. */
public interface WaitingIndexOwner {
    CraftingWaitingIndex aco$waitingIndex();
}
