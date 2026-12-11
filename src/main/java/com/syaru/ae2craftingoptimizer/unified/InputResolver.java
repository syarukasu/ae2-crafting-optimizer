package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import net.minecraft.world.level.Level;

/**
 * A slow-lane push's inputs chosen in ACO, as AE2's {@code CraftingCpuHelper.extractPatternInputs}
 * chooses them, without taking anything: for each input slot in order, its possible inputs in order,
 * each with the held fuzzy variants of its key ({@link JobInventory}, no copy) that the slot accepts,
 * each taking as many whole multiples as are left after the slots before. When every slot is covered by
 * one key, the next copies choose the same keys for as long as every key covers them (what a slot
 * skipped stays short, as counts only fall): the batch is that many copies, taken at once. A slot that
 * splits over keys makes the copy a batch of one, the next batch choosing again. A pattern short of
 * any slot is a batch of none, and nothing was taken.
 */
final class InputResolver {
    private final JobInventory inventory;
    private final BigCountTable table;
    private final Object2LongOpenHashMap<AEKey> used = new Object2LongOpenHashMap<>();
    private final Resolution into;
    private Level level;
    private IPatternDetails.IInput input;

    InputResolver(BigCountTable table, Resolution into) {
        this.inventory = new JobInventory(table);
        this.table = table;
        this.into = into;
    }

    /** Chooses one copy of {@code details}; returns the copies the choice covers, at most {@code max}. */
    long resolve(IPatternDetails details, Level world, long max) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        level = world;
        into.begin();
        used.clear();
        for (int slot = 0; slot < inputs.length; slot++) {
            into.slot(slot);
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
        long left = remaining;
        for (AEKey key : inventory.findFuzzyTemplates(possible.what())) {
            left -= template(key, possible.amount(), left);
            if (left == 0L) {
                return 0L;
            }
        }
        return left;
    }

    /** AE2's {@code extractTemplates} without the extraction: the whole multiples of {@code key} left. */
    private long template(AEKey key, long amount, long remaining) {
        if (amount <= 0L || !input.isValid(key, level)) {
            return 0L;
        }
        long multiples = Math.min(remaining, Math.max(0L, stock(key) - used.getLong(key)) / amount);
        if (multiples <= 0L) {
            return 0L;
        }
        long total = multiples * amount;
        used.addTo(key, total);
        into.take(key, total);
        AEKey container = input.getRemainingKey(key);
        if (container != null) {
            into.container(container, multiples);
        }
        return multiples;
    }

    /** The copies every chosen key covers: its count over its amount per copy. */
    private long copies(CopyInputs merged, long max) {
        long copies = Math.min(max, merged.maxCopies());
        for (int i = 0; i < merged.size() && copies > 0L; i++) {
            copies = Math.min(copies, stock(merged.key(i)) / merged.amount(i));
        }
        return copies;
    }

    private long stock(AEKey key) {
        int id = KeyIndex.GLOBAL.peek(key);
        return id < 0 ? 0L : table.getLongClamped(id);
    }

    /** Takes {@code copies} copies of the choice out of the table: one subtraction per key; a short key is counted. */
    void take(long copies) {
        CopyInputs merged = into.merged();
        for (int i = 0; i < merged.size(); i++) {
            int id = KeyIndex.GLOBAL.peek(merged.key(i));
            if (id >= 0 && !subtract(id, merged.amount(i), copies)) {
                Diag.count(Diag.Counter.BATCH_STOCK_ERRORS);
            }
        }
    }

    /** Takes {@code copies} times {@code perCopy} of {@code id}; whether the table held it all. */
    private boolean subtract(int id, long perCopy, long copies) {
        long amount = AmountMath.exactOrNegative(perCopy, copies);
        if (amount < 0L) {
            return table.trySubBig(id, BigInteger.valueOf(perCopy).multiply(BigInteger.valueOf(copies)));
        }
        return table.subtractUpToLong(id, amount) == amount;
    }
}
