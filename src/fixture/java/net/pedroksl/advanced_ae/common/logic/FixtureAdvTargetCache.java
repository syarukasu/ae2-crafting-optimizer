package net.pedroksl.advanced_ae.common.logic;

import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.function.Function;
import net.minecraft.core.Direction;

/** An Advanced AE provider's look at the block beside it that finds {@link #faces} (null: the block's default face). */
public class FixtureAdvTargetCache extends AdvPatternProviderTargetCache {
    public Function<Direction, PatternProviderTarget> faces;

    private FixtureAdvTargetCache() {
        super(null, null, null, null);
    }

    @Override
    PatternProviderTarget find(Direction face) {
        return faces.apply(face);
    }
}
