package appeng.helpers.patternprovider;

/** A pattern provider's look at the block beside it that finds {@link #target}, whatever is there. */
public class FixtureTargetCache extends PatternProviderTargetCache {
    public PatternProviderTarget target;

    private FixtureTargetCache() {
        super(null, null, null, null);
    }

    @Override
    PatternProviderTarget find() {
        return target;
    }
}
