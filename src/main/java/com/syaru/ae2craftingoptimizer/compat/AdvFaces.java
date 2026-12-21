package com.syaru.ae2craftingoptimizer.compat;

import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.TargetCells;
import com.syaru.ae2craftingoptimizer.runtime.TargetSpaces;
import java.util.Arrays;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The faces of an AdvancedAE provider's targets in one tick ({@link AdvTargets}), each looked up once: the target
 * {@code findAdapter(side, face)} gives, and the space of that face ({@link TargetSpaces}: what AdvancedAE's target
 * cache inserts into, its block on the side, the named face or, for the default, the side facing the provider).
 */
final class AdvFaces {
    private final PatternProviderTarget[] targets;
    private final TargetSpaces spaces;
    private long looked;

    AdvFaces(int slots) {
        this.targets = new PatternProviderTarget[slots];
        this.spaces = new TargetSpaces(slots);
    }

    void clear() {
        Arrays.fill(targets, null);
        spaces.clear();
        looked = 0L;
    }

    /** Whether a block a face was looked up on was removed since ({@link TargetSpaces#anyRemoved}). */
    boolean anyRemoved() {
        return spaces.anyRemoved();
    }

    boolean looked(int slot) {
        return (looked & 1L << slot) != 0L;
    }

    /**
     * Remembers slot {@code slot}: its target, and face {@code face} of {@code block} for its space (without a block,
     * the target's own view of it, {@link TargetCells#of}).
     */
    void remember(int slot, PatternProviderTarget target, BlockEntity block, Direction face) {
        targets[slot] = target;
        if (target != null && block != null) {
            spaces.lookUp(slot, block, face);
        } else {
            spaces.keep(slot, TargetCells.of(target));
        }
        looked |= 1L << slot;
    }

    PatternProviderTarget target(int slot) {
        return targets[slot];
    }

    TargetCells cells(int slot) {
        return spaces.cells(slot);
    }
}
