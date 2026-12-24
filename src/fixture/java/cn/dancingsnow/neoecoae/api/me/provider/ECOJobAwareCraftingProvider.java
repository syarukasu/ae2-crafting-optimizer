package cn.dancingsnow.neoecoae.api.me.provider;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import java.util.UUID;

/** A provider told which craft a push is for. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public interface ECOJobAwareCraftingProvider extends ICraftingProvider {
    boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs, UUID craftingJobId);
}
