package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;

/** The {@link DispatchLane} of one recorded push; {@link Lanes#classify} in the game. */
@FunctionalInterface
interface LaneClassifier {
    DispatchLane classify(Object provider, IPatternDetails details);
}
