package com.syaru.ae2craftingoptimizer.runtime.routing;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.CraftingMachineAdmission;
import com.syaru.ae2craftingoptimizer.optimization.GTCountedInputPush;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Owns an ordinary provider offer from preflight through AE2's original accounting boundary. */
public final class DirectPushRouter {
    public static final boolean ENABLED = OrderedExecutionFeatures.boundProviderRequested();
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
        boolean aco$directIsUnlocked();
        boolean aco$directUsesRedstoneLock();
        IActionSource aco$directSource();
        int aco$directRoundRobinIndex();
        void aco$directRoundRobinIndex(int index);
        void aco$directAdvanceRoundRobin(int attempted);
        void aco$directOnSuccess(IPatternDetails pattern);
        void aco$directQueue(AEKey key, long amount);
        void aco$directSetSendDirection(Direction direction);
        Direction aco$directSendDirection();
        List<GenericStack> aco$directSendList();
        void aco$directSend();
        PatternProviderTarget aco$directReferenceTarget(Direction direction);
        PatternProviderTarget aco$directNativeTarget(Direction side, IPatternDetails pattern,
                KeyCounter[] inputs, boolean empty);
        boolean aco$directIsBlocking();
        boolean aco$directNativeAccepts(PatternProviderTarget target, KeyCounter[] inputs, boolean blocking);
    }

    private DirectPushRouter() {}

    public static int pushShared(Host host, ProviderSideTable sides, IPatternDetails pattern, KeyCounter[] inputs) {
        if (pattern == null || pattern.getClass() != AEProcessingPattern.class || !host.aco$directSupportsMode()) {
            return FALLBACK;
        }
        if (host.aco$directUsesRedstoneLock()) return FALLBACK;
        if (!host.aco$directCanPush(pattern)) return FALLBACK;
        var block = host.aco$directHostBlock();
        if (block == null || block.isRemoved() || !(block.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return FALLBACK;
        if (!host.aco$directIsUnlocked()) return REJECTED;
        if (!DirectPushMachineLookupWitness.verified() && !CraftingMachineAdmission.usesNativeMachineLookup()) {
            return FALLBACK;
        }
        if (!pattern.supportsPushInputsToExternalInventory()) return FALLBACK;
        var position = block.getBlockPos();
        var active = host.aco$directActiveSides();
        if (!(active instanceof EnumSet<?>)) {
            count("directPush.sharedNativeSides");
            return FALLBACK;
        }
        if (active.isEmpty()) return REJECTED;
        if (active.size() > 1) {
            if (!(host instanceof ICraftingProvider provider) || !canOwnFace(sides, level, position, active)) {
                count("directPush.sharedNativeSides");
                return FALLBACK;
            }
            return routeFaces(host, sides, provider, level, position, pattern, inputs, active);
        }
        Direction side = active.iterator().next();
        var sink = sides.routeBoundFace(level, position, side, inputs);
        if (sink == null) return FALLBACK;
        if (sink == ProviderSideTable.EmptySink.INSTANCE) return REJECTED;

        var source = host.aco$directSource();
        int admission = sink.preview(pattern, inputs, source);
        if (admission == FALLBACK || (COMPARE_ADMISSION && !matchesReference(host, side, sink, inputs, admission))
                || host.aco$directIsBlocking() || !sides.stillBound(level, position, side, sink)) return FALLBACK;
        host.aco$directRoundRobinIndex(0);
        if (admission == REJECTED) return REJECTED;

        pattern.pushInputsToExternalInventory(inputs, (key, amount) -> {
            long inserted = sink.insert(key, amount, Actionable.MODULATE, source);
            if (ProviderTransferTrace.INCLUDE_SHARED) {
                ProviderTransferTrace.direct(host, side, key, amount, inserted, "insert");
            }
            queueRemainder(host, key, amount, inserted);
        });
        finish(host, sides, pattern, side, 1, true);
        count("directPush.sharedSuccess");
        return ACCEPTED;
    }

    /** Native target order is fixed before the first external inventory offer. */
    static final class Offer {
        final Direction[] directions;
        final Object[] targets;
        int size;

        Offer(int sides) {
            directions = new Direction[sides];
            targets = new Object[sides];
        }

        void add(Direction direction, Object target) {
            directions[size] = direction;
            targets[size++] = target;
        }

        void clear() {
            Arrays.fill(targets, 0, size, null);
            size = 0;
        }
    }

    public static int push(Host host, ProviderSideTable sides, IPatternDetails pattern, KeyCounter[] inputs) {
        if (pattern == null || pattern.getClass() != AEProcessingPattern.class) {
            InfinityRefreshTrace.decline("directPush.unownedPattern", pattern);
            return FALLBACK;
        }
        if (!host.aco$directSupportsMode() || !(host instanceof ICraftingProvider provider)) return FALLBACK;
        var block = host.aco$directHostBlock();
        if (block == null || !(block.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread())
            return FALLBACK;
        if (!host.aco$directCanPush(pattern) || !host.aco$directIsUnlocked()) return REJECTED;
        if (!DirectPushMachineLookupWitness.verified() && !CraftingMachineAdmission.usesNativeMachineLookup()) {
            count("directPush.entryMachineLookupUnproven");
            return FALLBACK;
        }
        var directions = host.aco$directActiveSides();
        var position = block.getBlockPos();
        return routeFaces(host, sides, provider, level, position, pattern, inputs, directions);
    }

    private static int routeFaces(Host host, ProviderSideTable sides, ICraftingProvider provider, ServerLevel level,
            BlockPos position, IPatternDetails pattern, KeyCounter[] inputs, Set<Direction> directions) {
        // A remembered binding can survive removal or replacement by an addon machine.
        // Keep the native provider entry when none of its current faces can be owned.
        var offer = sides.offer;
        try {
            if (directions.size() == 1) {
                var direction = directions.iterator().next();
                var sink = sides.routeBoundFace(level, position, direction, inputs);
                if (sink == null) {
                    count("directPush.nativeProvider");
                    return FALLBACK;
                }
                if (collectTarget(host, provider, level, position, direction, pattern, inputs, offer, sink)) {
                    return ACCEPTED;
                }
            } else {
                if (!canOwnFace(sides, level, position, directions)) {
                    count("directPush.nativeProvider");
                    return FALLBACK;
                }
                for (var direction : directions) {
                    var sink = sides.route(level, position, direction, inputs);
                    if (collectTarget(host, provider, level, position, direction, pattern, inputs, offer, sink)) {
                        return ACCEPTED;
                    }
                }
            }
            if (!pattern.supportsPushInputsToExternalInventory() || offer.size == 0) return REJECTED;
            return dispatch(host, sides, offer, level, position, pattern, inputs);
        } finally {
            offer.clear();
        }
    }

    // A crafting machine gets the first chance in native side order even after a previous
    // side contributed an ordinary inventory target.
    private static boolean collectTarget(Host host, ICraftingProvider provider, ServerLevel level, BlockPos position,
            Direction direction, IPatternDetails pattern, KeyCounter[] inputs, Offer offer, Sink sink) {
        if (sink == ProviderSideTable.EmptySink.INSTANCE) {
            count("directPush.emptyFaces");
            return false;
        }
        if (sink != null) {
            offer.add(direction, sink);
            return false;
        }
        var adjacent = position.relative(direction);
        var blockEntity = level.getBlockEntity(adjacent);
        var receiverSide = direction.getOpposite();
        var machine = CraftingMachineAdmission.nativeMachine(provider, level, adjacent, receiverSide, blockEntity);
        if (machine != null && CraftingMachineAdmission.nativeAcceptsPlans(provider, machine)) {
            GTCountedInputPush.invalidateSharedTypes();
            if (!machine.pushPattern(pattern, inputs, receiverSide)) return false;
            host.aco$directOnSuccess(pattern);
            count("directPush.nativeMachineSuccess");
            return true;
        }
        count("directPush.nativeFace");
        var target = host.aco$directNativeTarget(direction, pattern, inputs, blockEntity == null);
        if (target != null) offer.add(direction, target);
        return false;
    }

    private static boolean canOwnFace(ProviderSideTable sides, ServerLevel level, BlockPos position,
            Set<Direction> directions) {
        for (var side : directions) {
            if (sides.mayOwnFace(level, position, side)) return true;
        }
        return false;
    }

    private static int dispatch(Host host, ProviderSideTable sides, Offer offer, ServerLevel level,
            BlockPos position, IPatternDetails pattern, KeyCounter[] inputs) {
        int start = host.aco$directRoundRobinIndex() % offer.size;
        host.aco$directRoundRobinIndex(start);
        var source = host.aco$directSource();
        for (int attempted = 0; attempted < offer.size; attempted++) {
            int index = (start + attempted) % offer.size;
            var side = offer.directions[index];
            var target = offer.targets[index];
            boolean blocking = host.aco$directIsBlocking();
            if (target instanceof Sink sink && !blocking && sides.stillBound(level, position, side, sink)) {
                int admission = sink.preview(pattern, inputs, source);
                boolean agrees = admission != FALLBACK
                        && (!COMPARE_ADMISSION || matchesReference(host, side, sink, inputs, admission));
                if (agrees && sides.stillBound(level, position, side, sink)) {
                    if (admission == REJECTED) {
                        count("directPush.rejected");
                        continue;
                    }
                    pattern.pushInputsToExternalInventory(inputs, (key, amount) ->
                            queueRemainder(host, key, amount, sink.insert(key, amount, Actionable.MODULATE, source)));
                    finish(host, sides, pattern, side, attempted + 1, true);
                    count("directPush.success");
                    return ACCEPTED;
                }
            }

            // A decline affects only this face. Any earlier crafting-machine callback
            // or successful insert is never repeated by restarting the provider.
            var nativeTarget = target instanceof PatternProviderTarget existing ? existing
                    : host.aco$directNativeTarget(side, pattern, inputs, false);
            if (nativeTarget == null || !host.aco$directNativeAccepts(nativeTarget, inputs, blocking)) continue;
            pattern.pushInputsToExternalInventory(inputs, (key, amount) ->
                    queueRemainder(host, key, amount, nativeTarget.insert(key, amount, Actionable.MODULATE)));
            finish(host, sides, pattern, side, attempted + 1, false);
            count("directPush.nativeFaceSuccess");
            return ACCEPTED;
        }
        return REJECTED;
    }

    private static void finish(Host host, ProviderSideTable sides, IPatternDetails pattern, Direction side,
            int attempted, boolean direct) {
        host.aco$directOnSuccess(pattern);
        host.aco$directSetSendDirection(side);
        // Receipt ownership belongs to this send buffer, not to a remembered binding.
        sides.directResidual(direct ? side : null);
        host.aco$directSend();
        host.aco$directAdvanceRoundRobin(attempted);
    }

    private static void queueRemainder(Host host, AEKey key, long amount, long inserted) {
        if (inserted < amount) host.aco$directQueue(key, amount - inserted);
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
        if (!sides.ownsResidual(side) || !host.aco$directSupportsMode()) {
            sides.directResidual(null);
            return FALLBACK;
        }
        if (OrderedExecutionFeatures.boundProviderSharesExecution() && !host.aco$directSendList().isEmpty()) {
            // The initial accepted quantity is final. Let the installed provider own the first
            // and later residual callbacks, including a destination change during the real offer.
            sides.directResidual(null);
            count("directPush.sharedNativeResidual");
            return FALLBACK;
        }
        var block = host.aco$directHostBlock();
        if (block == null || !(block.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            sides.directResidual(null);
            return FALLBACK;
        }
        var sink = sides.residual(level, block.getBlockPos(), side);
        if (sink == null) {
            sides.directResidual(null);
            return FALLBACK;
        }
        if (sink == ProviderSideTable.EmptySink.INSTANCE) return REJECTED;
        int result = flushResidual(host, sink);
        if (result == FALLBACK || host.aco$directSendDirection() == null) sides.directResidual(null);
        return result;
    }

    static int flushResidual(Host host, Sink sink) {
        var pending = host.aco$directSendList();
        var side = host.aco$directSendDirection();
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
            if (ProviderTransferTrace.INCLUDE_SHARED) {
                ProviderTransferTrace.direct(host, side, row.what(), row.amount(), inserted, "resend");
            }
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
