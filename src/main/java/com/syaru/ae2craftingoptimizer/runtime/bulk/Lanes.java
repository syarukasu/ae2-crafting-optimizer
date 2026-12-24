package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.runtime.target.SinkTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetStamp;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Finds the direct sink of a provider of a v3 job's pattern ({@link #fastSink}). A direct sink needs a direct
 * pattern and a standard AE2 pattern provider in its plain configuration (blocking off, no crafting
 * lock) with exactly one active side whose block is a whitelisted target; its send list is checked at
 * each push. Everything else takes AE2's own push.
 */
public final class Lanes {
    private static final boolean STANDARD = PlainProviders.plain(PatternProviderLogic.class);

    private Lanes() {
    }

    /**
     * The direct sink of a provider for a pattern by its configuration and target alone, whatever its send
     * list holds now, or null for AE2's own push: a job may cache it while its provider's patterns and
     * target are unchanged, checking {@link #configPlain} and a free send list at each push.
     */
    public static DirectBatchSink fastSink(Object provider, IPatternDetails details) {
        FlatPattern flat = FlatPatterns.of(details);
        AdapterSink sink = flat != null && configPlain(provider) ? sink((PatternProviderLogic) provider, flat) : null;
        return sink == null ? null : sink.pattern(details);
    }

    /** A provider inheriting AE2's actual push logic, with blocking and crafting locks off. */
    public static boolean configPlain(Object provider) {
        return provider instanceof PatternProviderLogic logic && standard(logic) && PatternProviderPorts.configPlain(logic);
    }

    public static boolean standard(PatternProviderLogic logic) {
        return logic.getClass() == PatternProviderLogic.class ? STANDARD : PlainProviders.plain(logic.getClass());
    }

    /**
     * {@code sink}'s target as {@code provider} sees it now, or null: a cached fast lane is valid while it
     * is {@link #unchanged} (the block, Mekanism side configuration, GTCEu facing and covers).
     */
    public static TargetStamp stamp(Object provider, DirectBatchSink sink) {
        return TargetStamp.take(level(provider), BlockPos.of(sink.targetPos()));
    }

    /** Whether {@code stamp}'s target is still loaded and unchanged, as {@code provider} sees it. */
    public static boolean unchanged(Object provider, TargetStamp stamp) {
        return stamp != null && stamp.unchanged(level(provider));
    }

    private static Level level(Object provider) {
        return provider instanceof ProviderAccess access ? access.aco$host().getBlockEntity().getLevel() : null;
    }

    private static AdapterSink sink(PatternProviderLogic logic, FlatPattern flat) {
        if (!(logic instanceof ProviderAccess access) || !(logic instanceof SinkTargets.VerdictHolder holder)) {
            return null;
        }
        Set<Direction> sides = access.aco$activeSides();
        return sides.size() == 1 ? sink(access, holder, flat, sides.iterator().next()) : null;
    }

    private static AdapterSink sink(ProviderAccess access, SinkTargets.VerdictHolder holder, FlatPattern flat,
            Direction side) {
        BlockEntity host = access.aco$host().getBlockEntity();
        int kind = holder.aco$verdict().kind(host.getLevel(), host.getBlockPos(), side);
        if (!SinkTargets.takes(kind, flat)) {
            return null;
        }
        PatternProviderTarget target = access.aco$findAdapter(side);
        long targetPos = BlockPos.offset(host.getBlockPos().asLong(), side);
        return target == null ? null : new AdapterSink(access, target, side, targetPos);
    }
}
