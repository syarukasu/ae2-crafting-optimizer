package jp.main.taikun.insaneae.provider;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import java.util.List;

/** Fixture stand-in with the class name of InsaneAE's pattern provider logic; never pushed in the fixtures. */
public class InsanePatternProviderLogic implements ICraftingProvider {
    @Override
    public List<IPatternDetails> getAvailablePatterns() {
        return List.of();
    }

    @Override
    public boolean pushPattern(IPatternDetails patternDetails, KeyCounter[] inputHolder) {
        return false;
    }

    @Override
    public boolean isBusy() {
        return false;
    }
}
