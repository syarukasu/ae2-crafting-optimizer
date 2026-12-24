package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodecs;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobOrigin;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobReservation;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumClusterEngine;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;

/**
 * The v3 jobs of one CPU: an AE2 crafting CPU runs one, an Advanced AE (and AQE) quantum computer any
 * number beside its own sub-CPU jobs, each with its own {@link UnifiedSlot}. The {@link
 * QuantumClusterEngine} orders them, reserves their storage exactly and runs each with the CPU's whole
 * budget every tick. Saved state not yet restored waits in its own slots. Server thread only.
 */
public final class ClusterJobs {
    public static final String TAG = "aco:v3_jobs";
    /** The single-job state saved by ACO 3.0. */
    static final String LEGACY_TAG = "aco:v3_job";
    private final int slotId = UnifiedTicker.nextSlotId();
    private final QuantumClusterEngine engine;
    private final Object2ObjectLinkedOpenHashMap<UUID, UnifiedSlot> live = new Object2ObjectLinkedOpenHashMap<>();
    private final ObjectArrayList<UnifiedSlot> saved = new ObjectArrayList<>();
    private long marked;
    private long lastTicked = Long.MIN_VALUE;

    private ClusterJobs(int maxJobs) {
        this.engine = new QuantumClusterEngine(maxJobs, BigInteger.ZERO);
    }

    /** The jobs of an AE2 crafting CPU: one at a time. */
    public static ClusterJobs cpu() {
        return new ClusterJobs(1);
    }

    /** The jobs of a quantum computer: as many as its storage holds. */
    public static ClusterJobs quantum() {
        return new ClusterJobs(Integer.MAX_VALUE);
    }

    /** The CPU's id in v5 snapshots, stable for this server run. */
    public int slotId() {
        return slotId;
    }

    public QuantumClusterEngine engine() {
        return engine;
    }

    /** True the first time tick {@code serverTick} is claimed (the jobs then run), false on a repeat. */
    public boolean tryClaimTick(long serverTick) {
        if (lastTicked == serverTick) {
            return false;
        }
        lastTicked = serverTick;
        return true;
    }

    /** Whether the CPU's jobs already ran in server tick {@code serverTick}. */
    public boolean tickedIn(long serverTick) {
        return lastTicked == serverTick;
    }

    /** Whether the CPU has a job, or saved state not yet restored. */
    public boolean busy() {
        return !live.isEmpty() || !saved.isEmpty();
    }

    /** The live jobs and saved states. */
    public int count() {
        return live.size() + saved.size();
    }

    /** The first live job, or null. */
    public UnifiedJob job() {
        return live.isEmpty() ? null : live.get(live.firstKey()).job();
    }

    /** The live jobs, in submission order. */
    public ObjectArrayList<UnifiedJob> jobs() {
        ObjectArrayList<UnifiedJob> jobs = new ObjectArrayList<>(live.size());
        for (UnifiedSlot slot : live.values()) {
            jobs.add(slot.job());
        }
        return jobs;
    }

    /** Whether a new job may start: all saved state restored, and the CPU's job limit not reached. */
    public boolean accepts() {
        return saved.isEmpty() && engine.hasRoom();
    }

    UnifiedSlot slot(UUID jobId) {
        return live.get(jobId);
    }

    UUID[] liveIds() {
        return live.keySet().toArray(new UUID[0]);
    }

    /** The saved states not yet restored, each taken out of the CPU. */
    UnifiedSlot[] takeSaved() {
        UnifiedSlot[] taken = saved.toArray(new UnifiedSlot[0]);
        saved.clear();
        return taken;
    }

    /** {@code slot}'s job was just submitted and reserved; it runs from the next tick. */
    public void add(UnifiedSlot slot) {
        live.put(slot.job().meta().jobId(), slot);
    }

    UnifiedSlot remove(UUID jobId) {
        return live.remove(jobId);
    }

    /**
     * The reservation of a job of this CPU reserving {@code bytes}: an ACO order of any size, or a
     * standard craft, whose storage the CPU accounts itself (AE2's busy CPU, Advanced AE's sub-CPU).
     */
    public JobReservation reservation(UnifiedJob job, BigInteger bytes, boolean standard) {
        return new JobReservation(job.meta().jobId(), slotId, standard ? JobOrigin.STANDARD_CRAFT : JobOrigin.BIG_ORDER,
                job.meta().targetKeyId(), bytes, job.meta().remainingTarget());
    }

    /** The ACO orders on this CPU, live or saved; its standard crafts are its own logic's (AE2's count). */
    public int orderCount() {
        int count = 0;
        for (UnifiedSlot slot : live.values()) {
            count += slot.front() == null ? 1 : 0;
        }
        for (UnifiedSlot slot : saved) {
            count += slot.savedStandard() ? 0 : 1;
        }
        return count;
    }

    /** Whether saved state waits to be restored. */
    boolean hasSaved() {
        return !saved.isEmpty();
    }

    /** The live slots, in submission order. */
    public Iterable<UnifiedSlot> liveSlots() {
        return live.values();
    }

    /**
     * Restores the saved states with {@code codecs} (the CPU is formed): each job joins {@code current}
     * and the engine, its reservation restored. Returns whether there was saved state.
     */
    boolean restoreAll(Level level, GridRuntime<AEKey> current, JobCodecs codecs) {
        if (saved.isEmpty()) {
            return false;
        }
        for (UnifiedSlot slot : takeSaved()) {
            BigInteger bytes = slot.savedBytes();
            boolean standard = slot.savedStandard();
            UnifiedJob job = slot.restore(level, current, codecs, slotId);
            if (job != null) {
                live.put(job.meta().jobId(), slot);
                engine.restoreFromNbt(reservation(job, bytes, standard));
            }
        }
        return true;
    }

    /** Every live job joins {@code current}. */
    void moveAll(GridRuntime<AEKey> current) {
        for (UnifiedSlot slot : live.values()) {
            slot.moveTo(current);
        }
    }

    /** The CPU left its grid: every live job is parked. */
    void parkAll() {
        for (UnifiedSlot slot : live.values()) {
            slot.park();
        }
    }

    /** The CPU was taken apart: its live jobs are dropped (they live on in the re-formed CPU's state). */
    void dropAll() {
        for (UnifiedSlot slot : live.values()) {
            slot.drop();
        }
        live.clear();
        saved.clear();
        engine.reset();
    }

    /** Records the stamp of what the CPU saves; true when it changed (the CPU must be marked dirty). */
    boolean remark() {
        long stamp = live.size() * 31L + saved.size();
        for (UnifiedSlot slot : live.values()) {
            stamp = stamp * 31L + slot.stamp();
        }
        boolean changed = stamp != marked;
        marked = stamp;
        return changed;
    }

    /** {@link #write(CompoundTag, JobCodecs)} with AE2's codecs. */
    public void write(CompoundTag data) {
        write(data, JobCodecs.AE2);
    }

    /** Saves every job and saved state into {@code data} with {@code codecs}. */
    public void write(CompoundTag data, JobCodecs codecs) {
        ListTag list = new ListTag();
        for (UnifiedSlot slot : live.values()) {
            JobReservation reservation = engine.accounting().reservation(slot.job().meta().jobId());
            add(list, slot.state(codecs, reservation == null ? BigInteger.ZERO : reservation.reservedBytes(),
                    reservation != null && reservation.origin() == JobOrigin.STANDARD_CRAFT));
        }
        for (UnifiedSlot slot : saved) {
            add(list, slot.state(codecs, BigInteger.ZERO, false));
        }
        if (!list.isEmpty()) {
            data.put(TAG, list);
        }
    }

    private static void add(ListTag list, CompoundTag state) {
        if (state != null) {
            list.add(state);
        }
    }

    /** Takes saved state from the CPU's data (also ACO 3.0's single job); returns whether there was some. */
    public boolean read(CompoundTag data) {
        dropAll();
        for (Tag state : data.getList(TAG, Tag.TAG_COMPOUND)) {
            saved.add(UnifiedSlot.saved((CompoundTag) state));
        }
        if (data.contains(LEGACY_TAG, Tag.TAG_COMPOUND)) {
            saved.add(UnifiedSlot.saved(data.getCompound(LEGACY_TAG)));
        }
        return !saved.isEmpty();
    }
}
