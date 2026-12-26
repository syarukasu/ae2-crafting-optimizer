package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.config.CpuSelectionMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodecs;
import com.syaru.ae2craftingoptimizer.unified.exec.JobPlace;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/**
 * A crafting CPU that runs v3 jobs: an AE2 crafting CPU (one job), or an Advanced AE (and AQE) quantum
 * computer (any number, beside its own sub-CPU jobs). Implemented by the cluster mixins.
 */
public interface UnifiedHost extends JobPlace {
    /** The v3 host of an AE2 CPU, a quantum computer or one of its sub-CPUs, or null. */
    static UnifiedHost of(Object cpu) {
        return JobPlace.of(cpu) instanceof UnifiedHost host ? host : null;
    }

    ClusterJobs aco$jobs();

    /** Whether the CPU was taken apart (re-formed); its job lives on in the saved state of the re-formed CPU. */
    boolean aco$cpuGone();

    /** Whether the CPU is formed, powered and on a grid. */
    boolean aco$cpuActive();

    /** Whether AE2 runs a job of its own on this CPU, so it takes no v3 job (a quantum computer never). */
    boolean aco$ownJobs();

    int aco$coProcessors();

    /** Whom the CPU is set to take orders from by itself. */
    default CpuSelectionMode aco$selectionMode() {
        return CpuSelectionMode.ANY;
    }

    /** Free crafting storage as the CPU reports it, the v3 jobs' reservations already taken out. */
    long aco$freeBytes();

    void aco$markDirty();

    /**
     * The v3 jobs' reservations changed: the CPU recounts its free storage (Advanced AE's remaining
     * storage, from which AE2 picks CPUs for its own jobs).
     */
    default void aco$capacityChanged() {
        // An AE2 CPU runs one job at a time and reports no free storage while it runs one.
    }

    /** The logic front of the standard craft {@code jobId} on this CPU, or null. */
    default StandardFront aco$frontOf(UUID jobId) {
        return null;
    }

    /**
     * Whether {@code stamp} ({@link OrderWaits#stamp}) differs from the one this CPU saw last, which it remembers: a CPU
     * whose logic reports its ACO orders' awaited items ({@link #aco$reportsOrderWaits}) keeps it.
     */
    default boolean aco$waitsChanged(long stamp) {
        return false;
    }

    /**
     * Whether what the CPU's ACO orders await reaches AE2's crafting service, as an AE2 job's on that CPU would
     * ({@link OrderWaits}): an AE2 crafting CPU, through its logic, and an Advanced AE quantum computer, through the
     * service's own hook ({@link #aco$ordersOnCluster}). An order that awaits emitted items runs only on such a CPU,
     * where the level emitters that make them see it.
     */
    default boolean aco$reportsOrderWaits() {
        return false;
    }

    /**
     * Whether the CPU's ACO orders run on the CPU itself, on no logic of its own: an Advanced AE quantum computer,
     * whose sub-CPUs each front one standard craft. The crafting service then hears of what they await from ACO's
     * hook in its tick ({@link QuantumWaits}), where Advanced AE reports its sub-CPUs' jobs.
     */
    default boolean aco$ordersOnCluster() {
        return false;
    }

    /** How the CPU's saved job writes and reads keys and patterns: AE2's own codecs ({@link Codecs}). */
    default JobCodecs aco$codecs() {
        return new Codecs(this);
    }

    /**
     * A crafting CPU block (an AE2 crafting unit, an Advanced AE quantum computer block), implemented by the
     * block entity mixins and called from {@code AENetworkBlockEntity.onChunkUnloaded}.
     */
    interface Block {
        /** The block's chunk unloads; it was saved just before. */
        void aco$chunkUnloaded();
    }

    /**
     * AE2's codecs for the jobs of {@code host}, which know the patterns another mod made while planning ({@link
     * MadePatterns}): a reloaded standard craft goes on with the made pattern the shown job read back, where the mod saves it
     * with AE2's job ({@link ShownJob}).
     */
    record Codecs(UnifiedHost host) implements JobCodecs {
        @Override
        public CompoundTag keyTag(AEKey key) {
            return AE2.keyTag(key);
        }

        @Override
        public AEKey key(CompoundTag tag) {
            return AE2.key(tag);
        }

        @Override
        public CompoundTag patternTag(IPatternDetails details) {
            return AE2.patternTag(details);
        }

        @Override
        public IPatternDetails pattern(CompoundTag tag, Level level) {
            return AE2.pattern(tag, level);
        }

        @Override
        public long crafts(IPatternDetails details) {
            return AE2.crafts(details);
        }

        @Override
        public IPatternDetails made(UUID jobId, IPatternDetails encoded, long crafts) {
            StandardFront front = host.aco$frontOf(jobId);
            return front == null ? null : front.madePattern(encoded, crafts);
        }
    }
}
