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

    /** Registers the job with the runtime of the grid the CPU is on now. */
    void moveTo(GridRuntime<AEKey> current) {
        if (job == null || runtime == current) {
            return;
        }
        if (runtime != null) {
            runtime.jobs().remove(job.meta().jobId());
        }
        current.adopt(job);
        runtime = current;
    }

    /** Decodes saved state once a level is known; the job joins {@code current}. */
    void restore(Level level, GridRuntime<AEKey> current) {
        if (saved == null || level == null) {
            return;
        }
        CompoundTag state = saved;
        saved = null;
        JobCodec.readTable(state.getList("owed", Tag.TAG_COMPOUND), tables.owed(), JobCodecs.AE2);
        UnifiedJob restored = state.contains("job", Tag.TAG_COMPOUND)
                ? JobCodec.read(state.getCompound("job"), slotId, level, JobCodecs.AE2) : null;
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
        if (job != null && runtime != null) {
            runtime.jobs().remove(job.meta().jobId());
            job.detach(runtime.waitingMask());
        }
        unbind();
    }

    public void write(CompoundTag data) {
        if (saved != null) {
            data.put(TAG, saved.copy());
            return;
        }
        if (!busy()) {
            return;
        }
        CompoundTag state = new CompoundTag();
        if (job != null) {
            state.put("job", JobCodec.write(job, JobCodecs.AE2));
        }
        state.put("owed", JobCodec.writeTable(tables.owed(), JobCodecs.AE2));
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
