package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodec;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodecs;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.math.BigInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;

/**
 * The v3 state of one job on a CPU: the job (registered with the runtime of the grid the CPU is on),
 * its sink, its {@link Tables}, and saved state waiting for a level to decode its patterns. A CPU
 * holds its jobs in {@link ClusterJobs}. Server thread only.
 */
public final class UnifiedSlot {
    private static final String BYTES = "bytes";
    private static final String STANDARD = "standard";
    private final Tables tables = new Tables();
    private UnifiedJob job;
    private JobSink sink;
    private GridRuntime<AEKey> runtime;
    private CompoundTag saved;
    private StandardFront front;

    /** A slot for a new job. */
    public UnifiedSlot() {
        // The job is bound once it is registered with its runtime.
    }

    /** A slot over saved state ({@link #state}), restored once the CPU is formed. */
    static UnifiedSlot saved(CompoundTag state) {
        UnifiedSlot slot = new UnifiedSlot();
        slot.saved = state.copy();
        return slot;
    }

    public Tables tables() {
        return tables;
    }

    /** The job, or null. */
    public UnifiedJob job() {
        return job;
    }

    JobSink sink() {
        return sink;
    }

    GridRuntime<AEKey> runtime() {
        return runtime;
    }

    /**
     * Whether the slot holds a job, or saved state not yet restored. Items a finished or cancelled job
     * could not store are moved to the {@code ReturnStore} at once and never hold the CPU.
     */
    public boolean busy() {
        return job != null || saved != null;
    }

    /** The logic front of a standard craft, or null for an ACO order. */
    public StandardFront front() {
        return front;
    }

    /** Whether the player paused the standard craft with another mod's button: it then pushes nothing. */
    public boolean paused() {
        return front != null && front.paused();
    }

    /** The job is about to end early: as done, where it is a standard craft and {@code done}, else as cancelled. */
    void endAsDone(boolean done) {
        if (front != null) {
            front.endAsDone(done);
        }
    }

    /** The job is the standard craft of {@code standardFront}. */
    public void front(StandardFront standardFront) {
        this.front = standardFront;
    }

    /** Whether the saved job is a standard craft (fronted by its CPU logic). */
    boolean savedStandard() {
        return saved != null && saved.getBoolean(STANDARD);
    }

    /** The bytes the saved job reserved (0 for state saved before reservations were saved). */
    BigInteger savedBytes() {
        return saved == null ? BigInteger.ZERO : JobCodec.big(saved, BYTES);
    }

    /** Binds a job just registered with {@code jobRuntime}. */
    public void bind(UnifiedJob newJob, GridRuntime<AEKey> jobRuntime) {
        this.job = newJob;
        this.sink = new JobSink(newJob, tables.owed());
        this.runtime = jobRuntime;
    }

    /** The job ended (finished or cancelled): its runtime no longer holds it. */
    void unbind() {
        this.job = null;
        this.sink = null;
    }

    /**
     * Registers the job with the runtime of the grid the CPU is on now. A parked job (see {@link #park})
     * registers its waits with the mask again; a job moving between grids keeps them (the mask is shared).
     */
    void moveTo(GridRuntime<AEKey> current) {
        if (job == null || runtime == current) {
            return;
        }
        if (runtime != null) {
            runtime.jobs().remove(job.meta().jobId());
        } else {
            job.attach(current.waitingMask());
        }
        current.adopt(job);
        runtime = current;
    }

    /**
     * The CPU left its grid (no grid node, as after its core's chunk unloaded or its cable was cut): the
     * job leaves the grid's runtime and the waiting mask, so nothing inserted into that grid reaches it,
     * as AE2's {@code insertIntoCpus} only reaches the CPUs of the grid. The job itself is kept;
     * {@link #moveTo} registers it again once the CPU is on a grid.
     */
    void park() {
        if (job != null && runtime != null) {
            runtime.jobs().remove(job.meta().jobId());
            job.detach(runtime.waitingMask());
        }
        runtime = null;
    }

    /**
     * The CPU's core unloaded with its chunk, which saved the CPU first: the live job leaves the grid's
     * runtime and the waiting mask, and this slot forgets it. Nothing is returned or stashed: the chunk's
     * saved state holds the job, and the CPU re-formed on reload restores it from there.
     */
    void unload() {
        drop();
        saved = null;
        tables.owed().clearAll();
        tables.leftovers().clearAll();
    }

    /**
     * Decodes saved state with {@code codecs} (the CPU is formed, so {@code level} is known) as a job of
     * CPU slot {@code slotId}; the job joins {@code current}. Returns the job, or null.
     */
    UnifiedJob restore(Level level, GridRuntime<AEKey> current, JobCodecs codecs, int slotId) {
        if (saved == null) {
            return null;
        }
        CompoundTag state = saved;
        saved = null;
        JobCodec.readTable(state.getList("owed", Tag.TAG_COMPOUND), tables.owed(), codecs);
        UnifiedJob restored = state.contains("job", Tag.TAG_COMPOUND)
                ? JobCodec.read(state.getCompound("job"), slotId, level, codecs) : null;
        if (restored != null) {
            current.adopt(restored);
            restored.attach(current.waitingMask());
            bind(restored, current);
        }
        return restored;
    }

    /**
     * The CPU's blocks are broken before its saved state was restored: the held items of the saved job
     * are added to {@code into} (read with {@code codecs}; no pattern needs to decode) and the saved state
     * is gone. Returns whether there was saved state.
     */
    public boolean takeSavedInventory(BigCountTable into, JobCodecs codecs) {
        if (saved == null) {
            return false;
        }
        CompoundTag state = saved;
        saved = null;
        if (state.contains("job", Tag.TAG_COMPOUND)) {
            JobCodec.readTable(state.getCompound("job").getList("inv", Tag.TAG_COMPOUND), into, codecs);
        }
        return true;
    }

    /** The CPU was taken apart: the live job is dropped, its saved state lives on in the re-formed CPU. */
    void drop() {
        park();
        unbind();
    }

    /**
     * A stamp of everything the slot saves that changes outside a push: the held and awaited items of the
     * job (an awaited insert changes them between ticks) and the owed counts.
     */
    long stamp() {
        long owed = tables.owed().version();
        return job == null ? owed : owed + job.cpuInventory().version() + job.waitingFor().version();
    }

    /**
     * The slot's state as saved with {@code codecs}, the job reserving {@code bytes} ({@code standard}
     * for a standard craft fronted by its CPU logic); null if idle.
     */
    CompoundTag state(JobCodecs codecs, BigInteger bytes, boolean standard) {
        if (saved != null) {
            return saved.copy();
        }
        if (!busy()) {
            return null;
        }
        CompoundTag state = new CompoundTag();
        state.put("job", JobCodec.write(job, codecs));
        state.put("owed", JobCodec.writeTable(tables.owed(), codecs));
        JobCodec.putBig(state, BYTES, bytes);
        if (standard) {
            state.putBoolean(STANDARD, true);
        }
        return state;
    }

    /**
     * A CPU's items outside its job: {@code owed}, the plan's network items the job has not drawn yet (the
     * job draws them as its tasks need them), and {@code leftovers}, what an ending job could not store,
     * moved on to the {@code ReturnStore} in the same tick.
     */
    public static final class Tables {
        private final BigCountTable leftovers = new BigCountTable();
        private final BigCountTable owed = new BigCountTable();

        public BigCountTable leftovers() {
            return leftovers;
        }

        public BigCountTable owed() {
            return owed;
        }
    }
}
