package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.Set;
import java.util.function.Supplier;

/**
 * An adapter that outlives its tick ({@link KeptTargets}). Items go straight into the machine's slots where they are known
 * ({@link ItemSlots}), all else through the adapter. The adapter lists what the machine holds once and again only after an
 * insert of its own, so what a machine holds (blocking mode) is asked of one looked up now, as AE2 does at each push.
 */
final class KeptTarget implements PatternProviderTarget {
    private final PatternProviderTarget plain;
    private final ItemSlots slots;
    private final SideState state;
    private final Supplier<PatternProviderTarget> look;

    private KeptTarget(PatternProviderTarget plain, SideState state, Supplier<PatternProviderTarget> look) {
        this.plain = plain;
        this.slots = state.slots();
        this.state = state;
        this.look = look;
    }

    /** {@code found}, just looked up by {@code look}, to be kept. */
    static PatternProviderTarget of(PatternProviderTarget found, SideState state, Supplier<PatternProviderTarget> look) {
        KeptTarget kept = new KeptTarget(SplitTarget.plain(found), state, look);
        return found instanceof SplitTarget split ? new Split(split, kept) : kept;
    }

    @Override
    public long insert(AEKey what, long amount, Actionable mode) {
        if (what instanceof AEItemKey item) {
            return slots != null ? slots.insert(item, amount, mode) : plain.insert(what, amount, mode);
        }
        return state.room(what) <= 0L ? 0L : plain.insert(what, amount, mode);
    }

    @Override
    public boolean containsPatternInput(Set<AEKey> inputs) {
        PatternProviderTarget now = look.get();
        return now != null && now.containsPatternInput(inputs);
    }

    /** A kept adapter some crafts go into several tanks of. */
    private record Split(SplitTarget split, KeptTarget plain) implements SplitTarget {
        @Override
        public boolean splits(IPatternDetails details) {
            return split.splits(details);
        }

        @Override
        public boolean takes(CopyInputs copy) {
            return split.takes(copy);
        }

        @Override
        public long insert(AEKey what, long amount, Actionable mode) {
            return split.insert(what, amount, mode);
        }

        @Override
        public boolean containsPatternInput(Set<AEKey> inputs) {
            return plain.containsPatternInput(inputs);
        }
    }
}
