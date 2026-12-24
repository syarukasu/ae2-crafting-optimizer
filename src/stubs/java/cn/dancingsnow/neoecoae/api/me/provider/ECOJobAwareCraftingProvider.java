package cn.dancingsnow.neoecoae.api.me.provider;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import java.util.UUID;

/** A provider told which craft a push is for. Compile-only signature of NeoECOAE 20.5.12. Never bundled. */
public interface ECOJobAwareCraftingProvider extends ICraftingProvider {
    boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs, UUID craftingJobId);
}
