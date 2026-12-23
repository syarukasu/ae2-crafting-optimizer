package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.JobMeta;
import com.syaru.ae2craftingoptimizer.v3.job.TaskRows;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.PlanHeader;
import com.syaru.ae2craftingoptimizer.v3.plan.SlotTakes;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;

/**
 * Saves a v3 job with its CPU: exact amounts as two's-complement bytes, keys and patterns through
 * {@link JobCodecs}, never ids (ids are per server run), each task with what its slots may still take where its plan
 * said ({@code SlotBudget}; a job saved without it chooses as AE2's CPU does). A task whose pattern no longer decodes is
 * dropped; the job then ends once its other work is done and returns what it holds.
 */
public final class JobCodec {
    private static final String KEY = "k";
    private static final String AMOUNT = "a";
    private static final String SLOTS = "s";
    private static final String SLOT = "i";

    private JobCodec() {
    }

    public static CompoundTag write(UnifiedJob job, JobCodecs codecs) {
        JobMeta meta = job.meta();
        CompoundTag tag = new CompoundTag();
        tag.putUUID("id", meta.jobId());
        tag.put("target", codecs.keyTag(KeyIndex.GLOBAL.keyOf(meta.targetKeyId())));
        putBig(tag, "total", meta.totalTarget());
        putBig(tag, "done", meta.completedTarget());
        tag.putLong("started", meta.startedGameTick());
        tag.put("inv", writeTable(job.cpuInventory(), codecs));
        tag.put("wait", writeTable(job.waitingFor(), codecs));
        tag.put("tasks", writeTasks(job, codecs));
        return tag;
    }

    /** The job saved in {@code tag} on CPU slot {@code slotId}, or null if its target is gone. */
    public static UnifiedJob read(CompoundTag tag, int slotId, Level level, JobCodecs codecs) {
        AEKey target = codecs.key(tag.getCompound("target"));
        BigInteger total = big(tag, "total");
        if (target == null || total.signum() <= 0) {
            return null;
        }
        PlanHeader header = new PlanHeader(KeyIndex.GLOBAL.idOf(target), total, BigInteger.ZERO, false);
        JobMeta meta = new JobMeta(tag.getUUID("id"), slotId, header, tag.getLong("started"));
        meta.addCompleted(big(tag, "done"));
        UnifiedJob job = new UnifiedJob(meta, readTasks(tag.getList("tasks", Tag.TAG_COMPOUND), level, codecs));
        readTable(tag.getList("inv", Tag.TAG_COMPOUND), job.cpuInventory(), codecs);
        BigCountTable waiting = new BigCountTable();
        readTable(tag.getList("wait", Tag.TAG_COMPOUND), waiting, codecs);
        waiting.forEachNonZero(id -> job.restoreWaiting(id, waiting.getBig(id)));
        return job;
    }

    private static ListTag writeTasks(UnifiedJob job, JobCodecs codecs) {
        ListTag list = new ListTag();
        for (TaskState task : job.tasks()) {
            IPatternDetails details = PatternIds.details(task.patternId());
            if (!task.isDone() && details != null) {
                CompoundTag entry = entry(codecs.patternTag(details), task.remainingExecutions());
                if (task.budget() != null) {
                    entry.put(SLOTS, writeTakes(task.budget().remaining(), codecs));
                }
                list.add(entry);
            }
        }
        return list;
    }

    private static ObjectArrayList<TaskState> readTasks(ListTag list, Level level, JobCodecs codecs) {
        ObjectArrayList<TaskState> tasks = new ObjectArrayList<>(list.size());
        TaskRows rows = new TaskRows(list.size());
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            IPatternDetails details = codecs.pattern(entry.getCompound(KEY), level);
            BigInteger remaining = big(entry, AMOUNT);
            if (details != null && remaining.signum() > 0) {
                SlotTakes takes = entry.contains(SLOTS) ? readTakes(entry.getList(SLOTS, Tag.TAG_COMPOUND), codecs)
                        : null;
                tasks.add(rows.add(PatternIds.id(details), remaining, takes));
            }
        }
        return tasks;
    }

    /** What a task's slots may still take, per slot and key ({@code SlotBudget}). */
    private static ListTag writeTakes(SlotTakes takes, JobCodecs codecs) {
        ListTag list = new ListTag();
        for (int row = 0; row < takes.size(); row++) {
            AEKey key = KeyIndex.GLOBAL.keyOf(takes.key(row));
            if (key != null) {
                CompoundTag entry = entry(codecs.keyTag(key), takes.amount(row));
                entry.putInt(SLOT, takes.slot(row));
                list.add(entry);
            }
        }
        return list;
    }

    /**
     * A task's saved slot budget, or null (its slots then choose as AE2's CPU does) where a key of it no longer decodes:
     * a budget without that key would keep its slot from what the plan gave it.
     */
    private static SlotTakes readTakes(ListTag list, JobCodecs codecs) {
        SlotTakes.Builder builder = new SlotTakes.Builder();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            AEKey key = codecs.key(entry.getCompound(KEY));
            if (key == null) {
                return null;
            }
            builder.add(entry.getInt(SLOT), KeyIndex.GLOBAL.idOf(key), big(entry, AMOUNT));
        }
        return builder.build();
    }

    /** Every non-zero slot of {@code table}. */
    public static ListTag writeTable(BigCountTable table, JobCodecs codecs) {
        ListTag list = new ListTag();
        table.forEachNonZero(id -> {
            AEKey key = KeyIndex.GLOBAL.keyOf(id);
            if (key != null) {
                list.add(entry(codecs.keyTag(key), table.getBig(id)));
            }
        });
        return list;
    }

    /** Adds every entry of {@code list} whose key still exists to {@code table}. */
    public static void readTable(ListTag list, BigCountTable table, JobCodecs codecs) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            AEKey key = codecs.key(entry.getCompound(KEY));
            BigInteger amount = big(entry, AMOUNT);
            if (key != null && amount.signum() > 0) {
                table.addBig(KeyIndex.GLOBAL.idOf(key), amount);
            }
        }
    }

    private static CompoundTag entry(CompoundTag key, BigInteger amount) {
        CompoundTag entry = new CompoundTag();
        entry.put(KEY, key);
        putBig(entry, AMOUNT, amount);
        return entry;
    }

    static void putBig(CompoundTag tag, String name, BigInteger value) {
        tag.putByteArray(name, value.toByteArray());
    }

    static BigInteger big(CompoundTag tag, String name) {
        byte[] bytes = tag.getByteArray(name);
        return bytes.length == 0 ? BigInteger.ZERO : new BigInteger(bytes);
    }
}
