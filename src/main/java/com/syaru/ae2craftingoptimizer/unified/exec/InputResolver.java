package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import java.util.function.IntPredicate;
import net.minecraft.world.level.Level;

/**
 * A slow-lane push's inputs chosen in ACO, as AE2's {@code CraftingCpuHelper.extractPatternInputs}
 * chooses them, without taking anything: for each input slot in order, its possible inputs in order,
 * each with the held fuzzy variants of its key ({@link JobInventory}, no copy) that the slot accepts,
 * each taking as many whole multiples as are left after the slots before. When every slot is covered by
 * one key, the next copies choose the same keys for as long as every key covers them (what a slot
 * skipped stays short, as counts only fall): the batch is that many copies, taken at once. A slot that
 * splits over keys makes the copy a batch of one, the next batch choosing again. A pattern short of
 * any slot is a batch of none, and nothing was taken. One thing differs from AE2: a slot takes a key only as far as
 * the job's slot rule allows ({@link Rule}): what the task's plan gave the slot ({@link PlannedTakes}), or, where
 * the plan did not say, what leaves the job's other slots their needs of a key alone or first
 * ({@link ReservedTakes}), so a substitute never takes a key a task was planned to wait for; a slot leaves what
 * the plan gave the job's other slots of a key alone ({@link Rule#kept}); and a slot the plan has wear a tool takes the
 * worn one first ({@link Rule#wornFirst}), as the plan counted on it going on.
 */
final class InputResolver {
    private final JobInventory inventory;
    private final BigCountTable table;
    private final Resolution into;
    private final Rule rule;
    private Level level;
    private IPatternDetails.IInput input;

    InputResolver(BigCountTable table, Resolution into) {
        this(table, into, new ReservedTakes(new JobNeeds(null)));
    }

    InputResolver(BigCountTable table, Resolution into, Rule rule) {
        this.inventory = new JobInventory(table);
        this.table = table;
        this.into = into;
        this.rule = rule;
    }

    /** Chooses one copy of {@code details}; returns the copies the choice covers, at most {@code max}. */
    long resolve(IPatternDetails details, Level world, long max) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        level = world;
        into.begin();
        rule.begin(details);
        for (int slot = 0; slot < inputs.length; slot++) {
            into.slot(slot);
            rule.slot(slot);
            if (!slot(inputs[slot])) {
                return 0L;
            }
        }
        return copies(max, id -> false);
    }

    /**
     * The copies the last choice covers, at most {@code max}, where the keys {@code reused} accepts come back from each copy to
     * the next (a tool, worn): how many of those are held bounds nothing, and all else does as ever.
     */
    long copies(long max, IntPredicate reused) {
        return into.split() ? Math.min(1L, max) : copies(into.merged(), max, reused);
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
        AEKey worn = rule.wornFirst() ? input.getRemainingKey(possible.what()) : null;
        long left = worn == null ? remaining : remaining - held(worn, possible.amount(), remaining);
        for (AEKey key : inventory.alternatives(possible.what(), id)) {
            if (left == 0L) {
                return 0L;
            }
            left -= key.equals(worn) ? 0L : template(key, KeyIndex.GLOBAL.lookup(key), possible.amount(), left);
        }
        return left;
    }

    /** What {@code key}, where the job holds it, takes of {@code remaining}. */
    private long held(AEKey key, long amount, long remaining) {
        int id = KeyIndex.GLOBAL.lookup(key);
        return id < 0 ? 0L : template(key, id, amount, remaining);
    }

    /** AE2's {@code extractTemplates} without the extraction: the whole multiples of {@code key} left. */
    private long template(AEKey key, int id, long amount, long remaining) {
        if (amount <= 0L || !input.isValid(key, level)) {
            return 0L;
        }
        CopyInputs merged = into.merged();
        int index = merged.indexOfId(id);
        long taken = index < 0 ? 0L : merged.amount(index);
        long available = Math.min(stock(id) - taken - rule.kept(id), rule.room(key, id, taken));
        if (available < amount) {
            if (available > 0L) {
                into.row(key, 0L);
            }
            return 0L;
        }
        long multiples = Math.min(remaining, available / amount);
        long total = multiples * amount;
        into.take(key, total, id, index);
        rule.took(key, id, total);
        into.container(input, key, multiples);
        return multiples;
    }

    /** The copies every chosen key covers but the {@code reused}: its count over its amount per copy. */
    private long copies(CopyInputs merged, long max, IntPredicate reused) {
        long copies = Math.min(max, merged.maxCopies());
        for (int i = 0; i < merged.size() && copies > 0L; i++) {
            copies = reused.test(merged.keyId(i)) ? copies : Math.min(copies, stock(merged.keyId(i)) / merged.amount(i));
        }
        return copies > 0L ? rule.copies(merged, copies) : 0L;
    }

    /** The held keys of {@code key}'s family, in the order they came. */
    Iterable<AEKey> variants(AEKey key) {
        return inventory.findFuzzyTemplates(key);
    }

    /** {@code copies} copies of the last choice were pushed ({@link Rule#pushed}). */
    void pushed(long copies) {
        rule.pushed(copies);
    }

    private long stock(int id) {
        return id < 0 ? 0L : table.getLongClamped(id);
    }

    /** Takes {@code copies} copies of the choice out of the table, all or none ({@link CpuTakes#takeAll}). */
    boolean take(long copies) {
        return CpuTakes.takeAll(table, into.merged(), copies);
    }

    /**
     * How much of a key a slow-lane copy's slot may take beyond AE2's own choice ({@link InputResolver}): what the task's
     * plan gave the slot ({@link PlannedTakes}), or, where the plan did not say, what leaves the job's other tasks their
     * needs ({@link ReservedTakes}).
     */
    interface Rule {
        /** Starts a copy of {@code pattern}. */
        void begin(IPatternDetails pattern);

        /** The input slot the next takes fill. */
        void slot(int index);

        /** How much of {@code key} (id {@code id}) the current slot may still take, the copy having taken {@code taken}. */
        long room(AEKey key, int id, long taken);

        /** The current slot took {@code amount} of {@code key} (id {@code id}). */
        void took(AEKey key, int id, long amount);

        /** At most {@code copies} copies of the choice {@code merged}, as many as the rule allows. */
        long copies(CopyInputs merged, long copies);

        /** {@code copies} copies of the last choice were pushed. */
        void pushed(long copies);

        /**
         * Whether the current slot takes the key its possible input leaves worn before the others it holds: a tool the plan
         * has go on worn from craft to craft, as it counted its uses ({@code ToolUses}).
         */
        default boolean wornFirst() {
            return false;
        }

        /** What the current slot leaves of key {@code id} (what the job holds) for the task's other slots. */
        default long kept(int id) {
            return 0L;
        }
    }
}
