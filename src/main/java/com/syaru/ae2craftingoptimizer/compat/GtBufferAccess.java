package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import com.google.common.collect.BiMap;

/** GTCEu's ME pattern buffer's own slot of each pattern, for its batch port ({@link GtBufferBatch}). */
public interface GtBufferAccess {
    /** The buffer's {@code detailsSlotMap}: the internal slot each of its patterns pushes into. */
    BiMap<IPatternDetails, ?> aco$gtSlots();
}
