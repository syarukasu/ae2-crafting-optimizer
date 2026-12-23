package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import net.minecraft.world.level.Level;

/**
 * A slow-lane push's inputs chosen in ACO, as AE2's {@code CraftingCpuHelper.extractPatternInputs}
 * chooses them, without taking anything: for each input slot in order, its possible inputs in order,
 * each with the held fuzzy variants of its key ({@link JobInventory}, no copy) that the slot accepts,
 * each taking as many whole multiples as are left after the slots before. When every slot is covered by
 * one key, the next copies choose the same keys for as long as every key covers them (what a slot
 * skipped stays short, as counts only fall): the batch is that many copies, taken at once. A slot that
 * splits over keys makes the copy a batch of one, the next batch choosing again. A pattern short of
 * any slot is a batch of none, and nothing was taken. One thing differs from AE2: a slot that could take
 * something else leaves what the job's other slots still need of a key alone or first ({@link ReservedTakes}),
 * so a substitute never takes a key a task was planned to wait for.
 */
final class InputResolver {
    private final JobInventory inventory;
    private final BigCountTable table;
    private final Resolution into;
    private final ReservedTakes reserved;
    private Level level;
    private IPatternDetails.IInput input;

    InputResolver(BigCountTable table, Resolution into) {
        this(table, into, new JobNeeds(null));
    }

    InputResolver(BigCountTable table, Resolution into, JobNeeds needs) {
        this.inventory = new JobInventory(table);
        this.table = table;
        this.into = into;
        this.reserved = new ReservedTakes(needs);
    }

    /** Chooses one copy of {@code details}; returns the copies the choice covers, at most {@code max}. */
    long resolve(IPatternDetails details, Level world, long max) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        level = world;
        into.begin();
        reserved.begin(details);
        for (int slot = 0; slot < inputs.length; slot++) {
            into.slot(slot);
            reserved.slot(slot);
            if (!slot(inputs[slot])) {
                return 0L;
            }
        }
        return into.split() ? Math.min(1L, max) : copies(into.merged(), max);
    }

    /** One slot as AE2 fills it; whether it is covered. */
    private boolean slot(IPatternDetails.IInput slotInput) {
        input = slotInput;
        long remaining = slotInput.getMultiplier();
        GenericStack[] possible = slotInput.getPossibleInputs();
        for (int i = 0; i < possible.length && remaining > 0L; i++) {
            remaining = variants(possible[i], remaining);
        }
        return remaining == 0L;
    }

    /** The held variants of one possible input, in order, each taking what it can of {@code remaining}. */
    private long variants(GenericStack possible, long remaining) {
        int id = inventory.single(possible.what());
        if (id >= 0) {
            return remaining - template(KeyIndex.GLOBAL.keyOf(id), id, possible.amount(), remaining);
        }
        if (id == JobInventory.ABSENT) {
            return remaining;
        }
        long left = remaining;
        for (AEKey key : inventory.alternatives(possible.what(), id)) {
            left -= template(key, KeyIndex.GLOBAL.lookup(key), possible.amount(), left);
            if (left == 0L) {
                return 0L;
            }
        }
        return left;
    }

    /** AE2's {@code extractTemplates} without the extraction: the whole multiples of {@code key} left. */
    private long template(AEKey key, int id, long amount, long remaining) {
        if (amount <= 0L || !input.isValid(key, level)) {
            return 0L;
        }
        CopyInputs merged = into.merged();
        int index = merged.indexOfId(id);
        long taken = index < 0 ? 0L : merged.amount(index);
        long available = Math.min(stock(id) - taken, reserved.room(key, id, taken));
        if (available < amount) {
            if (available > 0L) {
                into.row(key, 0L);
            }
            return 0L;
        }
        long multiples = Math.min(remaining, available / amount);
        long total = multiples * amount;
        into.take(key, total, id, index);
        reserved.took(key, id);
        into.container(input, key, multiples);
        return multiples;
    }

    /** The copies every chosen key covers: its count over its amount per copy. */
    private long copies(CopyInputs merged, long max) {
        long copies = Math.min(max, merged.maxCopies());
        for (int i = 0; i < merged.size() && copies > 0L; i++) {
            copies = Math.min(copies, stock(merged.keyId(i)) / merged.amount(i));
        }
        return copies > 0L ? reserved.copies(merged, copies) : 0L;
    }

    private long stock(int id) {
        return id < 0 ? 0L : table.getLongClamped(id);
    }

    /** Takes {@code copies} copies of the choice out of the table, all or none ({@link CpuTakes#takeAll}). */
    boolean take(long copies) {
        return CpuTakes.takeAll(table, into.merged(), copies);
    }
}
