package com.syaru.ae2craftingoptimizer.optimization;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.core.Direction;

public final class ProviderTargetDirections {
    private static final EnumSet<Direction> ALL = EnumSet.allOf(Direction.class);
    private static final List<EnumSet<Direction>> SINGLES = createSingles();

    private ProviderTargetDirections() {}

    public static EnumSet<Direction> all() {
        return ALL.clone();
    }

    public static EnumSet<Direction> one(Direction direction) {
        return SINGLES.get(direction.ordinal()).clone();
    }

    private static List<EnumSet<Direction>> createSingles() {
        var sets = new ArrayList<EnumSet<Direction>>();
        for (var direction : Direction.values()) {
            sets.add(EnumSet.of(direction));
        }
        return List.copyOf(sets);
    }
}
