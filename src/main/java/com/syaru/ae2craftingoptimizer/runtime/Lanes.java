package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.api.TargetVerdictHolder;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Classifies a recorded push into a {@link DispatchLane}. FastBatch needs a flat pattern and a
 * standard AE2 pattern provider in its plain state (not busy, blocking off, no crafting lock) with
 * exactly one active side whose block is a whitelisted target. Everything else is LegacySlow.
 */
public final class Lanes {
    private static final boolean PROVIDER_VETOED = ForeignMixins.providerVetoed(PatternProviderLogic.class);

    private Lanes() {
    }

    public static DispatchLane classify(Object provider, IPatternDetails details) {
        FlatPattern flat = FlatPattern.of(details);
        return flat != null && provider instanceof PatternProviderLogic logic && plain(logic) ? lane(logic, flat)
                : DispatchLane.SLOW;
    }

    /**
     * The lane of a provider for a pattern by its configuration and target alone, whatever its send
     * list holds now: a job may cache it while its provider's patterns and target chunk are unchanged,
     * checking {@link #configPlain} and a free send list at each push.
     */
    public static DispatchLane classifyStructure(Object provider, IPatternDetails details) {
        FlatPattern flat = FlatPattern.of(details);
        return flat != null && configPlain(provider) ? lane((PatternProviderLogic) provider, flat) : DispatchLane.SLOW;
    }

    /** A standard AE2 pattern provider, blocking mode off and no crafting lock. */
    public static boolean configPlain(Object provider) {
        return provider instanceof PatternProviderLogic logic && logic.getClass() == PatternProviderLogic.class
                && !PROVIDER_VETOED && !logic.isBlocking() && logic.getCraftingLockedReason() == LockCraftingMode.NONE;
    }

    /**
     * The chunk generation of {@code sink}'s target as {@code provider} sees it: a cached fast lane is
     * valid while it is unchanged (block changes, Mekanism side configuration, GTCEu facing and covers).
     */
    public static int targetGen(Object provider, DirectBatchSink sink) {
        if (!(provider instanceof ProviderAccess access)) {
            return AcoChunkGen.UNLOADED;
        }
        Level level = access.aco$host().getBlockEntity().getLevel();
        return level == null ? AcoChunkGen.UNLOADED : AcoChunkGen.gen(level, sink.targetPos());
    }

    private static boolean plain(PatternProviderLogic logic) {
        return configPlain(logic) && !logic.isBusy();
    }

    private static DispatchLane lane(PatternProviderLogic logic, FlatPattern flat) {
        if (!(logic instanceof ProviderAccess access) || !(logic instanceof TargetVerdictHolder holder)) {
            return DispatchLane.SLOW;
        }
        Set<Direction> sides = access.aco$activeSides();
        return sides.size() == 1 ? lane(access, holder, flat, sides.iterator().next()) : DispatchLane.SLOW;
    }

    private static DispatchLane lane(ProviderAccess access, TargetVerdictHolder holder, FlatPattern flat,
            Direction side) {
        BlockEntity host = access.aco$host().getBlockEntity();
        int kind = holder.aco$verdict().kind(host.getLevel(), host.getBlockPos(), side);
        if (!SinkTargets.takes(kind, flat)) {
            return DispatchLane.SLOW;
        }
        PatternProviderTarget target = access.aco$findAdapter(side);
        long targetPos = BlockPos.offset(host.getBlockPos().asLong(), side);
        return target == null ? DispatchLane.SLOW
                : new DispatchLane.FastBatch(flat, new AdapterSink(access, target, side, targetPos));
    }
}
