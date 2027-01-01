package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.function.Supplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The adapters a provider's targets were looked up with, kept across ticks for as long as a look-up would find the same
 * handlers: the block stands as it did ({@link TargetStamp}) and its face is as it was ({@link SideState}). An adapter only
 * wraps those handlers; what it lists of what is in them is not used ({@link KeptTarget}). In the world of a factory cell of
 * AE2 Machines the mod puts targets of its own in their place as it goes, so none is kept there.
 */
public final class KeptTargets {
    private static final String CELLS = "ae2machines";
    private final Kept[] kept;

    public KeptTargets(int slots) {
        this.kept = new Kept[slots];
    }

    /** One adapter and what it was looked up on. */
    public record Kept(TargetStamp stamp, SideState state, PatternProviderTarget target, BlockEntity block) {
    }

    /** The adapter kept in {@code slot} if it still stands, else null. */
    public Kept at(int slot, Level level) {
        Kept last = kept[slot];
        if (last != null && !(last.stamp.unchanged(level) && last.state.same())) {
            kept[slot] = null;
            return null;
        }
        return last;
    }

    /** Keeps {@code target}, just looked up by {@code look} at {@code place}; what is kept, or null. */
    public Kept keep(int slot, TargetPlace place, PatternProviderTarget target, Supplier<PatternProviderTarget> look) {
        boolean none = target == null || place.block() == null
                || CELLS.equals(place.level().dimension().location().getNamespace());
        SideState state = none ? null : SinkTargets.state(place.block(), place.face());
        TargetStamp stamp = state == null ? null : TargetStamp.take(place.level(), place.pos());
        kept[slot] = stamp == null ? null : new Kept(stamp, state, KeptTarget.of(target, state, look), place.block());
        return kept[slot];
    }
}
