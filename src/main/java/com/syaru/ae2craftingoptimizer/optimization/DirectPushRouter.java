package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Owns an ordinary single-face offer from preflight through AE2's original accounting boundary. */
public final class DirectPushRouter {
    public static final boolean ENABLED = Boolean.getBoolean("aco.measure.directPushRouter");
    private static final boolean COMPARE_ADMISSION =
            InfinityRefreshTrace.TICKS > 0 && Boolean.getBoolean("aco.measure.directPushCompareAdmission");
    public static final int FALLBACK = -1;
    public static final int REJECTED = 0;
    public static final int ACCEPTED = 1;

    public interface Sink {
        boolean isLive();
        boolean matches(KeyCounter[] inputs);
        boolean supports(AEKey key);
        long insert(AEKey key, long amount, Actionable mode, IActionSource source);
        int preview(IPatternDetails pattern, KeyCounter[] inputs, IActionSource source);
    }

    public interface Host {
        boolean aco$directSupportsMode();
        BlockEntity aco$directHostBlock();
        Set<Direction> aco$directActiveSides();
        boolean aco$directCanPush(IPatternDetails pattern);
        IActionSource aco$directSource();
        void aco$directRoundRobinIndex(int index);
        void aco$directAdvanceRoundRobin();
        void aco$directOnSuccess(IPatternDetails pattern);
        void aco$directQueue(AEKey key, long amount);
        void aco$directSetSendDirection(Direction direction);
        Direction aco$directSendDirection();
        List<GenericStack> aco$directSendList();
        void aco$directSend();
        PatternProviderTarget aco$directReferenceTarget(Direction direction);
    }

    private DirectPushRouter() {}

    public static int push(Host host, ProviderSideTable sides, IPatternDetails pattern, KeyCounter[] inputs) {
        if (pattern == null || pattern.getClass() != AEProcessingPattern.class) {
            InfinityRefreshTrace.decline("directPush.unownedPattern", pattern);
            return FALLBACK;
        }
        if (!host.aco$directSupportsMode()) return FALLBACK;
        var block = host.aco$directHostBlock();
        if (block == null || !(block.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            return FALLBACK;
        if (!host.aco$directCanPush(pattern)) return REJECTED;
        if (!DirectPushMachineLookupWitness.verified() && !CraftingMachineAdmission.usesNativeMachineLookup()) {
            count("directPush.entryMachineLookupUnproven");
            return FALLBACK;
        }
        var destinations = host.aco$directActiveSides();
        var position = block.getBlockPos();
        Direction side = null;
        Sink sink = null;
        int emptyFaces = 0;
        for (var direction : destinations) {
            var route = sides.route(level, position, direction, inputs);
            if (route == null) {
                count("directPush.unregisteredFace");
                return FALLBACK;
            }
            if (route == ProviderSideTable.EmptySink.INSTANCE) {
                emptyFaces++;
            } else {
                if (sink != null) {
                    count("directPush.multipleLiveFaces");
                    return FALLBACK;
                }
                side = direction;
                sink = route;
            }
        }
        if (sink == null) {
            if (emptyFaces == 0) return FALLBACK;
            count("directPush.emptyFaces", emptyFaces);
            return REJECTED;
        }
        if (!pattern.supportsPushInputsToExternalInventory()) return REJECTED;
        var source = host.aco$directSource();
        int admission = sink.preview(pattern, inputs, source);
        if (admission == FALLBACK) return FALLBACK;
        if (COMPARE_ADMISSION && !matchesReference(host, side, sink, inputs, admission)) return FALLBACK;
        // A validator or a diagnostic comparison can replace the destination synchronously.
        if (!sides.stillBound(level, position, side, sink)) {
            count("directPush.entryReceiverChanged");
            return FALLBACK;
        }
        count("directPush.emptyFaces", emptyFaces);
        host.aco$directRoundRobinIndex(0);
        if (admission == REJECTED) {
            count("directPush.rejected");
            return REJECTED;
        }
        var receiver = sink;
        // Preserve the pattern's sparse slot delivery order and the provider's native remainder callback.
        pattern.pushInputsToExternalInventory(inputs, (key, amount) -> {
            long inserted = receiver.insert(key, amount, Actionable.MODULATE, source);
            if (inserted < amount) host.aco$directQueue(key, amount - inserted);
        });
        host.aco$directOnSuccess(pattern);
        host.aco$directSetSendDirection(side);
        host.aco$directSend();
        host.aco$directAdvanceRoundRobin();
        count("directPush.success");
        return ACCEPTED;
    }

    private static boolean matchesReference(Host host, Direction side, Sink sink, KeyCounter[] inputs, int admission) {
        var reference = host.aco$directReferenceTarget(side);
        if (reference == null) return InfinityRefreshTrace.decline("directPush.noReferenceTarget", sink);
        boolean vanillaAccepts = referenceAccepts(reference, inputs);
        if (vanillaAccepts != (admission == ACCEPTED)) {
            return InfinityRefreshTrace.decline(vanillaAccepts
                    ? "directPush.referenceAcceptedOnly" : "directPush.liveAcceptedOnly", sink);
        }
        count("directPush.admissionAgreed:" + sink.getClass().getSimpleName());
        return true;
    }

    private static boolean referenceAccepts(PatternProviderTarget reference, KeyCounter[] inputs) {
        for (var input : inputs) {
            for (var row : input) {
                if (reference.insert(row.getKey(), row.getLongValue(), Actionable.SIMULATE) == 0) return false;
            }
        }
        return true;
    }

    public static int send(Host host, ProviderSideTable sides) {
        var side = host.aco$directSendDirection();
        if (side == null || !host.aco$directSupportsMode()) return FALLBACK;
        var block = host.aco$directHostBlock();
        if (block == null || !(block.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            return FALLBACK;
        var sink = sides.residual(level, block.getBlockPos(), side);
        if (sink == null) return FALLBACK;
        if (sink == ProviderSideTable.EmptySink.INSTANCE) return REJECTED;
        return flushResidual(host, sink);
    }

    static int flushResidual(Host host, Sink sink) {
        var pending = host.aco$directSendList();
        if (pending.isEmpty()) {
            host.aco$directSetSendDirection(null);
            count("directPush.residualEmpty");
            return REJECTED;
        }
        for (var row : pending) {
            if (!sink.supports(row.what())) return FALLBACK;
        }
        boolean moved = false;
        var iterator = pending.listIterator();
        var source = host.aco$directSource();
        while (iterator.hasNext()) {
            var row = iterator.next();
            long inserted = sink.insert(row.what(), row.amount(), Actionable.MODULATE, source);
            if (inserted >= row.amount()) {
                iterator.remove();
                moved = true;
            } else if (inserted > 0) {
                iterator.set(new GenericStack(row.what(), row.amount() - inserted));
                moved = true;
            }
        }
        if (pending.isEmpty()) host.aco$directSetSendDirection(null);
        count("directPush.residualReused");
        return moved ? ACCEPTED : REJECTED;
    }

    public static void count(String event) {
        count(event, 1);
    }

    private static void count(String event, int amount) {
        if (InfinityRefreshTrace.TICKS > 0 && amount > 0) InfinityRefreshTrace.count(event, amount);
    }
}
