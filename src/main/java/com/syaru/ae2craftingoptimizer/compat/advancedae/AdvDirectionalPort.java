package com.syaru.ae2craftingoptimizer.compat.advancedae;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * An AdvancedAE pattern provider ({@code AdvPatternProviderLogic}) that takes a batch of a directional
 * processing pattern in one call ({@link AdvDirectionalBatch}): each method is one step of its own
 * {@code pushPattern} / {@code pushInputsDirectionally}, added by {@code AdvDirectionalBatchMixin}.
 */
public interface AdvDirectionalPort {
    /** The gate of its {@code pushPattern}: nothing queued ({@code !isBusy()}), node active, pattern listed. */
    boolean aco$open(IPatternDetails details);

    /**
     * No crafting lock ({@code getCraftingLockedReason() == NONE}), blocking mode off and no lock configured
     * ({@code LOCK_CRAFTING_MODE == NONE}): a configured lock engages after its first copy, so its batch is one copy.
     */
    boolean aco$plain();

    /** {@code getActiveSides}: the sides it pushes to, in side order. */
    Set<Direction> aco$activeSides();

    /**
     * Whether side {@code side} faces a crafting machine that accepts plans ({@code ICraftingMachine}); also true
     * (the provider's own push) while its host, block entity or level is missing.
     */
    boolean aco$machineAt(Direction side);

    /**
     * {@code findAdapter(side, face)}: face {@code face} of the block on side {@code side}; null face for its default.
     */
    PatternProviderTarget aco$adapter(Direction side, Direction face);

    /**
     * The block entity on side {@code side} of the provider, whose faces its targets insert into; null while its host,
     * block entity or level is missing.
     */
    BlockEntity aco$beside(Direction side);

    /** The block entity the provider is in, or null. */
    BlockEntity aco$host();

    /** Its round robin index ({@code roundRobinIndex}). */
    int aco$rotation();

    /** {@code addToSendList}: queues what a face did not take. */
    void aco$queue(AEKey what, long amount);

    /**
     * Ends a batch as {@code pushInputsDirectionally} ends its last copy: {@code onPushPatternSuccess},
     * {@code sendDirection} and {@code directionMap} set, {@code sendStacksOut}, then the round robin index.
     */
    void aco$finished(IPatternDetails pattern, Direction side, int rotation);

    /** What a push runs at its end, {@code times} times more, for hooks that count each push. */
    void aco$repeated(IPatternDetails pattern, long times);

    /** Its push targets, resolved at most once per server tick. */
    AdvTargets aco$targets();
}
