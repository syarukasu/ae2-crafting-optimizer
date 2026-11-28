package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;

public interface NativeCraftingExtractionAccess {
    long NOT_HANDLED = Long.MIN_VALUE;

    /** Returns the number of whole templates, or declines before any inventory change. */
    long aco$extractWholeTemplates(AEKey key, long unit, long maximumTemplates);
}
