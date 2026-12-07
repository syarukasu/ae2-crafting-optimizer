package com.syaru.ae2craftingoptimizer.diagnostics;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingLink;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingTaskProgressAccess;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import com.syaru.ae2craftingoptimizer.optimization.ServerTickClock;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicLong;
import jdk.jfr.Enabled;
import jdk.jfr.Event;
import jdk.jfr.EventType;
import jdk.jfr.Name;
import jdk.jfr.StackTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Observes the calls already made by an ordinary CPU provider attempt.
 * The CPU-to-provider correlation follows the design of AE2 Lattice by aaronmahlke (MIT).
 * Per-face attribution follows ME Access by syaru (LGPL-3.0-only).
 * Design references, with no upstream code or runtime dependencies included:
 * <a href="https://github.com/aaronmahlke/ae2-lattice/tree/e078b0f948093b7e82583544c60aec693e5624b5">AE2 Lattice</a>
 * and <a href="https://github.com/syarukasu/me-access/tree/79f37c163bb40568e5f0d20de2c69bd63563f5a6">ME Access</a>.
 */
public final class ProviderTransferTrace {
    public static final boolean REQUESTED = Boolean.getBoolean("aco.measure.providerTransferTrace");
    public static final boolean INCLUDE_SHARED = REQUESTED && Boolean.getBoolean("aco.measure.providerTransferSharedTrace");
    private static final ThreadLocal<Attempt> ACTIVE = new ThreadLocal<>();
    private static final ThreadLocal<Attempt> AWAITING_ACCOUNTING = new ThreadLocal<>();
    private static final AtomicLong NEXT_ATTEMPT = new AtomicLong();
    private static final String UNKNOWN = "";

    private ProviderTransferTrace() {}

    public static boolean observePush(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs,
            Object cpu, ICraftingLink job) {
        try (var trace = open(cpu, job, provider, pattern)) {
            if (INCLUDE_SHARED && trace != null) {
                AWAITING_ACCOUNTING.remove();
                trace.accountingStart(cpu, pattern);
            }
            boolean accepted = provider.pushPattern(pattern, inputs);
            if (INCLUDE_SHARED && trace != null && accepted && trace.owningJob != null) {
                AWAITING_ACCOUNTING.set(trace);
            }
            return trace == null ? accepted : trace.finish(accepted);
        }
    }

    public static void account(long remaining, Object cpu) {
        var trace = AWAITING_ACCOUNTING.get();
        AWAITING_ACCOUNTING.remove();
        if (trace == null || trace.cpu != System.identityHashCode(cpu) || trace.reentered
                || !(cpu instanceof NativeCraftingExecutionOwner owner)
                || owner.aco$getExecutingJob() != trace.owningJob) return;
        trace.emit(null, null, "task_commit", null, trace.taskBefore, remaining);
        trace.observeWaiting("waiting_after");
    }

    public static Attempt open(Object cpu, Object job, ICraftingProvider provider, IPatternDetails pattern) {
        if (!REQUESTED || !Recording.TYPE.isEnabled()) return null;
        var attempt = new Attempt(ACTIVE.get(), cpu, job, provider, pattern);
        ACTIVE.set(attempt);
        return attempt;
    }

    private static final class Recording {
        private static final EventType TYPE = EventType.getEventType(Transfer.class);
    }

    public static void enterProvider(Object provider) {
        var attempt = ACTIVE.get();
        if (attempt != null && attempt.provider == provider && ++attempt.depth != 1) {
            attempt.reentered = true;
        }
    }

    public static void leaveProvider(Object provider) {
        var attempt = ACTIVE.get();
        if (attempt != null && attempt.provider == provider && attempt.depth > 0) attempt.depth--;
    }

    public static void observeEndpoint(Object provider, Level level, BlockPos pos, Direction face, BlockEntity tile) {
        var attempt = active(provider);
        if (attempt != null) {
            attempt.faces.put(face, new Endpoint(level.dimension().location().toString(), pos.asLong(),
                    tile == null ? UNKNOWN : tile.getClass().getName()));
        }
    }

    public static void resolved(Object provider, Direction outward, PatternProviderTarget target) {
        var attempt = active(provider);
        if (attempt == null) return;
        var face = outward.getOpposite();
        var endpoint = attempt.faces.get(face);
        if (target != null) {
            // Shared wrappers can represent several sides. Keep the positive result but drop attribution.
            if (!attempt.targets.containsKey(target)) attempt.targets.put(target, new Binding(face, endpoint));
            else {
                var previous = attempt.targets.get(target);
                if (previous != null && previous.face() != face) attempt.targets.put(target, null);
            }
        }
        attempt.emit(endpoint, face, target == null ? "no_adapter" : "resolved", null, 0, 0);
    }

    public static void emptyLaneResult(String stage) {
        var attempt = ACTIVE.get();
        if (attempt != null && attempt.depth == 1 && !attempt.reentered) {
            attempt.emit(null, null, stage, null, 0, 0);
        }
    }

    public static void insert(Object provider, PatternProviderTarget target, AEKey key, long offered, long accepted,
            String stage) {
        var attempt = active(provider);
        if (attempt == null) return;
        var binding = "resend".equals(stage) ? attempt.resendTarget : attempt.targets.get(target);
        attempt.emit(binding == null ? null : binding.endpoint(), binding == null ? null : binding.face(),
                stage, key, offered, accepted);
    }

    public static void direct(Object provider, Direction outward, AEKey key, long offered, long accepted, String stage) {
        var trace = ACTIVE.get();
        if (trace == null || trace.provider != provider || trace.reentered) return;
        var face = outward.getOpposite();
        trace.emit(trace.faces.get(face), face, stage, key, offered, accepted);
    }

    public static void residualResolved(Object provider, Direction outward, PatternProviderTarget target) {
        var attempt = active(provider);
        if (attempt == null) return;
        var face = outward.getOpposite();
        var endpoint = attempt.faces.get(face);
        attempt.resendTarget = target == null ? null : new Binding(face, endpoint);
        attempt.emit(endpoint, face, target == null ? "no_resend_adapter" : "resend_resolved", null, 0, 0);
    }

    private static Attempt active(Object provider) {
        var attempt = ACTIVE.get();
        return attempt != null && attempt.provider == provider && attempt.depth == 1 && !attempt.reentered
                ? attempt : null;
    }

    private record Endpoint(String dimension, long pos, String receiver) {}
    private record Binding(Direction face, Endpoint endpoint) {}

    public static final class Attempt implements AutoCloseable {
        private final Attempt previous;
        private final long id = NEXT_ATTEMPT.incrementAndGet();
        private final int cpu;
        private final int job;
        private final String jobUuid;
        private final int pattern;
        private final String patternOutput;
        private final ICraftingProvider provider;
        private IPatternDetails accountingPattern;
        private CraftingJobTransactionAccess owningJob;
        private long taskBefore;
        private final EnumMap<Direction, Endpoint> faces = new EnumMap<>(Direction.class);
        private final IdentityHashMap<PatternProviderTarget, Binding> targets = new IdentityHashMap<>();
        private Binding resendTarget;
        private int depth;
        private boolean reentered;
        private String result = "interrupted";

        private Attempt(Attempt previous, Object cpu, Object job, ICraftingProvider provider, IPatternDetails pattern) {
            this.previous = previous;
            this.cpu = System.identityHashCode(cpu);
            this.job = System.identityHashCode(job);
            this.jobUuid = job instanceof CraftingLink link && job.getClass() == CraftingLink.class
                    ? link.getCraftingID().toString() : UNKNOWN;
            this.provider = provider;
            this.pattern = System.identityHashCode(pattern);
            this.patternOutput = patternOutput(pattern);
        }

        public boolean finish(boolean accepted) {
            result = accepted ? "provider_accepted" : "provider_declined";
            return accepted;
        }

        private void accountingStart(Object cpu, IPatternDetails pattern) {
            if (pattern == null || pattern.getClass() != AEProcessingPattern.class
                    || !(cpu instanceof NativeCraftingExecutionOwner owner)
                    || !(owner.aco$getExecutingJob() instanceof CraftingJobTransactionAccess job)
                    || !(job.aco$getTasks().get(pattern) instanceof CraftingTaskProgressAccess task)) return;
            accountingPattern = pattern;
            owningJob = job;
            taskBefore = task.aco$getTaskProgress();
            observeWaiting("waiting_before");
        }

        private void observeWaiting(String stage) {
            for (var output : accountingPattern.getOutputs()) {
                AEKey key = output.what();
                emit(null, null, stage, key, output.amount(), owningJob.aco$getWaitingForAmount(key));
            }
        }

        private void emit(Endpoint endpoint, Direction face, String stage, AEKey key, long offered, long accepted) {
            var event = new Transfer();
            event.tick = ServerTickClock.currentTick();
            event.attempt = id;
            event.cpu = cpu;
            event.job = job;
            event.jobUuid = jobUuid;
            event.pattern = pattern;
            event.patternOutput = patternOutput;
            event.provider = System.identityHashCode(provider);
            event.providerClass = provider.getClass().getName();
            event.stage = stage;
            event.face = face == null ? UNKNOWN : face.getName();
            event.keyClass = key == null ? UNKNOWN : key.getClass().getName();
            event.keyId = keyId(key);
            event.offered = offered;
            event.accepted = accepted;
            event.hasPosition = endpoint != null;
            if (endpoint != null) {
                event.dimension = endpoint.dimension();
                event.position = endpoint.pos();
                event.receiverAtInitialProbe = endpoint.receiver();
            }
            event.commit();
        }

        @Override
        public void close() {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
            emit(null, null, reentered ? result + "_nested" : result, null, 0, 0);
        }
    }

    private static String patternOutput(IPatternDetails pattern) {
        if (pattern == null || pattern.getClass() != AEProcessingPattern.class) return UNKNOWN;
        try {
            var outputs = pattern.getOutputs();
            return outputs.length == 0 || outputs[0] == null ? UNKNOWN : keyId(outputs[0].what());
        } catch (RuntimeException | LinkageError unavailable) {
            return UNKNOWN;
        }
    }

    private static String keyId(AEKey key) {
        if (key == null || key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class) return UNKNOWN;
        try {
            var id = key.getId();
            return id == null ? UNKNOWN : id.toString();
        } catch (RuntimeException | LinkageError unavailable) {
            return UNKNOWN;
        }
    }

    @Name("aco.ProviderTransfer")
    @Enabled(false)
    @StackTrace(false)
    public static final class Transfer extends Event {
        public long tick;
        public long attempt;
        public int cpu;
        public int job;
        public String jobUuid;
        public int pattern;
        public String patternOutput;
        public int provider;
        public String providerClass;
        public String stage;
        public String dimension;
        public boolean hasPosition;
        public long position;
        public String face;
        public String receiverAtInitialProbe;
        public String keyClass;
        public String keyId;
        public long offered;
        public long accepted;
    }
}
