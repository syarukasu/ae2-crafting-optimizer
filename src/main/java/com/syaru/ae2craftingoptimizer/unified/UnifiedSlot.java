package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;

/**
 * The v3 state of one CPU: its job (registered with the runtime of the grid the CPU is on), the job's
 * sink, the CPU's {@link SlotTables}, and saved state waiting for a level to decode its patterns.
 * Server thread only.
 */
public final class UnifiedSlot {
    public static final String TAG = "aco:v3_job";
    private final int slotId = UnifiedTicker.nextSlotId();
    private final SlotTables tables = new SlotTables();
    private UnifiedJob job;
    private JobSink sink;
    private GridRuntime<AEKey> runtime;
    private CompoundTag saved;

    /** The CPU's id in v5 snapshots, stable for this server run. */
    public int slotId() {
        return slotId;
    }

    public SlotTables tables() {
        return tables;
    }

    /** The CPU's job, or null. */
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
     * Whether the CPU is taken: a job, or saved state not yet restored. Items a finished or cancelled
     * job could not store are moved to the {@link ReturnStore} at once and never hold the CPU.
     */
    public boolean busy() {
        return job != null || saved != null;
    }

    /** Binds a job just registered with {@code jobRuntime}. */
    void bind(UnifiedJob newJob, GridRuntime<AEKey> jobRuntime) {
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
     * runtime and the waiting mask, and this CPU object forgets it. Nothing is returned or stashed: the
     * chunk's saved state holds the job, and the CPU re-formed on reload restores it from there.
     */
    void unload() {
        drop();
        saved = null;
        tables.owed().clearAll();
        tables.leftovers().clearAll();
    }

    /** Decodes saved state with {@code codecs} (the CPU is formed, so {@code level} is known); the job joins {@code current}. */
    void restore(Level level, GridRuntime<AEKey> current, JobCodecs codecs) {
        if (saved == null) {
            return;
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
     * A stamp of everything the CPU saves that changes outside a push: the held and awaited items of the
     * job (an awaited insert changes them between ticks) and the owed counts.
     */
    long stamp() {
        long owed = tables.owed().version();
        return job == null ? owed : owed + job.cpuInventory().version() + job.waitingFor().version();
    }

    /** {@link #write(CompoundTag, JobCodecs)} with AE2's codecs. */
    public void write(CompoundTag data) {
        write(data, JobCodecs.AE2);
    }

    /** Saves the CPU's v3 state into {@code data} with {@code codecs}. */
    public void write(CompoundTag data, JobCodecs codecs) {
        if (saved != null) {
            data.put(TAG, saved.copy());
            return;
        }
        if (!busy()) {
            return;
        }
        CompoundTag state = new CompoundTag();
        if (job != null) {
            state.put("job", JobCodec.write(job, codecs));
        }
        state.put("owed", JobCodec.writeTable(tables.owed(), codecs));
        data.put(TAG, state);
    }

    /** Takes saved state from the CPU's data; returns whether there was some. */
    public boolean read(CompoundTag data) {
        drop();
        tables.leftovers().clearAll();
        tables.owed().clearAll();
        saved = data.contains(TAG, Tag.TAG_COMPOUND) ? data.getCompound(TAG).copy() : null;
        return saved != null;
    }
}
