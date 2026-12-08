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

    private static boolean plain(PatternProviderLogic logic) {
        return logic.getClass() == PatternProviderLogic.class && !PROVIDER_VETOED && !logic.isBusy()
                && !logic.isBlocking() && logic.getCraftingLockedReason() == LockCraftingMode.NONE;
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
                : new DispatchLane.FastBatch(flat, new AdapterSink(access, target, targetPos));
    }
}
