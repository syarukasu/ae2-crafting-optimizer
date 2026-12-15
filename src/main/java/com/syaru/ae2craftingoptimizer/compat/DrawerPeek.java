package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.stacks.AEItemKey;

/** Optional projection of a Storage Drawers handler. A positive answer is a definite miss. */
public interface DrawerPeek {
    boolean aco$excludes(int slot, AEItemKey wanted);
}
