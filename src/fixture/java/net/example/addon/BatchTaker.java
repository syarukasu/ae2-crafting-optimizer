package net.example.addon;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import java.util.UUID;

/** A provider that takes many crafts at once, for the craft {@code job}. */
public interface BatchTaker extends ICraftingProvider {
    /** How many crafts it takes now. */
    long room();

    boolean takeBatch(IPatternDetails pattern, long crafts, UUID job);
}
