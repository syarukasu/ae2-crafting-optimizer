package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.stacks.AEKey;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * The bulk port of AE2's {@link PatternProviderLogic} (its mixin delegates here): AE2's push gates, the
 * provider's targets of the tick, and the state AE2 leaves after a push, through the provider's own
 * private helpers ({@link ProviderAccess}).
 */
public final class PatternProviderPorts {
    private static final boolean PATTERN_VETOED = ForeignMixins.patternVetoed(AEProcessingPattern.class);

    private PatternProviderPorts() {
    }

    /**
     * AE2's gates of {@code pushPattern} (empty send list, active node, the pattern listed, no crafting
     * lock), and what a bulk push needs beyond them: a class that keeps AE2's push, blocking mode off, a
     * lock mode that never locks on a push, and AE2's processing pattern, whose external push is plain.
     */
    public static boolean ready(Object provider, IPatternDetails details) {
        return provider instanceof PatternProviderLogic logic && provider instanceof ProviderAccess access
                && plainPattern(details) && open(logic, access, details);
    }

    private static boolean open(PatternProviderLogic logic, ProviderAccess access, IPatternDetails details) {
        return Lanes.standard(logic) && configPlain(logic) && idle(access) && logic.getAvailablePatterns().contains(details);
    }

    /**
     * The first two of AE2's {@code pushPattern} gates, shared by every lane that pushes for the provider: its send list
     * is empty and its grid node is active (powered, with a channel). AE2's {@code getProviders} keeps a provider that
     * lost its channel, and its push refuses.
     */
    static boolean idle(ProviderAccess access) {
        return !access.aco$sendsPending() && access.aco$mainNode().isActive();
    }

    private static boolean plainPattern(IPatternDetails details) {
        return details.getClass() == AEProcessingPattern.class && !PATTERN_VETOED
                && details.supportsPushInputsToExternalInventory();
    }

    static boolean configPlain(PatternProviderLogic logic) {
        return !logic.isBlocking() && logic.getCraftingLockedReason() == LockCraftingMode.NONE
                && logic.getConfigManager().getSetting(Settings.LOCK_CRAFTING_MODE) == LockCraftingMode.NONE;
    }

    /** Whether the tick's targets may take a bulk push: some target, and no crafting machine beside. */
    public static boolean pushable(BulkTargets targets) {
        return targets.count() > 0 && !targets.hasMachine();
    }

    /** The provider's targets of server tick {@code tick}, resolved into {@code cache} once in it. */
    public static BulkTargets targets(Object provider, BulkTargets cache, long tick) {
        if (!cache.resolvedAt(tick) && provider instanceof ProviderAccess access) {
            resolve(access, cache, tick);
        }
        return cache;
    }

    /** As AE2's push walks the active sides: a crafting machine beside, else the side's adapter. */
    private static void resolve(ProviderAccess access, BulkTargets cache, long tick) {
        cache.begin(tick);
        BlockEntity host = access.aco$host().getBlockEntity();
        Level level = host.getLevel();
        if (level == null) {
            return;
        }
        for (Direction side : access.aco$activeSides()) {
            BlockPos pos = host.getBlockPos().relative(side);
            BlockEntity beside = level.getBlockEntity(pos);
            if (ICraftingMachine.of(level, pos, side.getOpposite(), beside) != null) {
                cache.markMachine();
            }
            PatternProviderTarget target = access.aco$findAdapter(side);
            if (target != null) {
                cache.add(side, target, beside, side.getOpposite());
            }
        }
    }

    /** AE2's round robin index of the provider. */
    public static int rotation(Object provider) {
        return provider instanceof ProviderAccess access ? access.aco$roundRobin() : 0;
    }

    /** Whether the provider's send list holds items; a provider without one reads as busy. */
    public static boolean busy(Object provider) {
        return !(provider instanceof ProviderAccess access) || access.aco$sendsPending();
    }

    /** Queues a remainder on {@code side}, as AE2's push does. */
    public static void queue(Object provider, AEKey what, long amount, Direction side) {
        if (provider instanceof ProviderAccess access) {
            access.aco$addToSendList(what, amount, side);
        }
    }

    /** What AE2 does after each push into a target, once for the whole batch. */
    public static void pushed(Object provider, Direction side, int advance) {
        if (provider instanceof PatternProviderLogic logic && provider instanceof ProviderAccess access) {
            logic.resetCraftingLock();
            access.aco$setSendDirection(side);
            access.aco$sendStacksOut();
            access.aco$setRoundRobin(access.aco$roundRobin() + advance);
        }
    }
}
