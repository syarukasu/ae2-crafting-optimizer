package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Arrays;
import net.minecraft.world.level.Level;

/**
 * A job's network items. At submit the plan's whole network use is owed and drawn at once, as AE2's own
 * submit takes a job's items up front ({@link #drawAll}): up to a long per key, from what the network holds
 * then. A submit whose draw comes short is refused ({@link #drewShort}); only the part of a key beyond a long stays
 * owed: a
 * task short of inputs then draws a few ticks of work for each of its input slots, from the keys the job
 * still owes that the slot accepts (substitutes and fuzzy variants included).
 */
public final class JobDraws {
    private final BigCountTable owed;
    private final BigCountTable held;
    private final Int2ObjectOpenHashMap<Keys> slotKeys = new Int2ObjectOpenHashMap<>();
    private final PassPlanner planner;

    JobDraws(BigCountTable owed, UnifiedJob job) {
        this.owed = owed;
        this.held = job.cpuInventory();
        this.planner = new PassPlanner(job);
    }

    /**
     * Draws every key {@code owed} lists into {@code held}, as much as the network gives now (up to a long
     * per key); what it does not give stays owed. Cold path: once per submit. As AE2's
     * {@code CraftingCpuHelper.tryExtractInitialItems}, the network's storage is extracted from directly: taking a
     * job's items into its CPU costs no energy (AE2 charges energy per pattern pushed, not per item taken).
     */
    public static void drawAll(IGrid grid, IActionSource src, BigCountTable owed, BigCountTable held) {
        for (int id = 0; id < owed.capacity(); id++) {
            if (!owed.isZero(id)) {
                moved(owed, held, id, extract(grid, src, id, owed.getLongClamped(id)));
            }
        }
    }

    /**
     * Whether the up-front draw ({@link #drawAll}) left a key short of what it had to take: all of a key up to a long,
     * so a key still owed must have had a whole long drawn (the rest of such a key, which no AE2 job holds, stays owed
     * by design). AE2's {@code tryExtractInitialItems} refuses a job whose items the network no longer holds in full,
     * and so does the submit then, instead of starting the job with the gap owed. Cold path: once per submit.
     */
    public static boolean drewShort(BigCountTable owed, BigCountTable held) {
        for (int id = 0; id < owed.capacity(); id++) {
            if (!owed.isZero(id) && held.getLongClamped(id) < Long.MAX_VALUE) {
                return true;
            }
        }
        return false;
    }

    private static long extract(IGrid grid, IActionSource src, int id, long amount) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        return key == null ? 0L : grid.getStorageService().getInventory().extract(key, amount, Actionable.MODULATE, src);
    }

    private static void moved(BigCountTable owed, BigCountTable held, int id, long got) {
        if (got > 0L) {
            owed.subtractUpToLong(id, got);
            held.addLong(id, got);
        }
    }

    /** The job's pass plan, made with the job. */
    PassPlanner planner() {
        return planner;
    }

    /** Draws inputs for {@code executions} executions of pattern {@code patternId}; whether any came. */
    boolean draw(int patternId, long executions, SinkContext context) {
        IPatternDetails details = PatternIds.details(patternId);
        if (details == null || owed.nonZeroCount() == 0 || context.grid() == null) {
            return false;
        }
        Keys keys = cachedKeys(patternId, details, context);
        IPatternDetails.IInput[] inputs = details.getInputs();
        keys.begin();
        boolean drew = false;
        for (int slot = 0; slot < inputs.length; slot++) {
            if (keys.start(slot) != keys.start(slot + 1)) {
                drew |= drawSlot(keys, slot, need(inputs[slot], executions), context);
            }
        }
        return drew;
    }

    private Keys cachedKeys(int patternId, IPatternDetails details, SinkContext context) {
        Keys keys = slotKeys.get(patternId);
        if (keys == null) {
            try (TearCards.Scope ignored = context.asking(details)) {
                keys = keysOf(details, context.level());
            }
            slotKeys.put(patternId, keys);
        }
        return keys;
    }

    private static long need(IPatternDetails.IInput input, long executions) {
        GenericStack[] possible = input.getPossibleInputs();
        long perExecution = AmountMath.saturatingMultiply(input.getMultiplier(), possible[0].amount());
        return AmountMath.saturatingMultiply(perExecution, executions);
    }

    /** Covers {@code need} from what is held and not yet claimed by another slot, then draws the rest. */
    private boolean drawSlot(Keys keys, int slot, long need, SinkContext context) {
        long missing = need;
        boolean drew = false;
        for (int i = keys.start(slot); i < keys.start(slot + 1) && missing > 0; i++) {
            int id = keys.id(i);
            long use = Math.min(Math.max(0, held.getLongClamped(id) - keys.claimed(i)), missing);
            if (use < missing) {
                long got = drawKey(id, missing - use, context);
                drew |= got > 0;
                use += got;
            }
            keys.claim(i, use);
            missing -= use;
        }
        return drew;
    }

    private long drawKey(int id, long amount, SinkContext context) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        long want = Math.min(owed.getLongClamped(id), amount);
        if (key == null || want <= 0) {
            return 0;
        }
        long got = context.grid().getStorageService().getInventory().extract(key, want, Actionable.MODULATE,
                context.src());
        owed.subtractUpToLong(id, got);
        held.addLong(id, got);
        return got;
    }

    /** For each input slot, the owed keys it accepts: the listed inputs first, then fuzzy variants. */
    private Keys keysOf(IPatternDetails details, Level level) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        int[] boundaries = new int[inputs.length + 1];
        IntArrayList keys = new IntArrayList(inputs.length);
        IntArrayList scratch = new IntArrayList();
        for (int slot = 0; slot < inputs.length; slot++) {
            scratch.clear();
            for (GenericStack possible : inputs[slot].getPossibleInputs()) {
                addOwed(scratch, KeyIndex.GLOBAL.lookup(possible.what()));
            }
            IPatternDetails.IInput input = inputs[slot];
            owed.forEachNonZero(id -> addValid(scratch, id, input, level));
            keys.addElements(keys.size(), scratch.elements(), 0, scratch.size());
            boundaries[slot + 1] = keys.size();
        }
        return new Keys(boundaries, keys.toIntArray());
    }

    private void addOwed(IntArrayList keys, int id) {
        if (id >= 0 && !owed.isZero(id) && !keys.contains(id)) {
            keys.add(id);
        }
    }

    private static void addValid(IntArrayList keys, int id, IPatternDetails.IInput input, Level level) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        if (key != null && !keys.contains(id) && input.isValid(key, level)) {
            keys.add(id);
        }
    }

    /**
     * Candidate order is fixed per pattern and job. Slot boundaries and key IDs are contiguous.
     * Only keys shared by more than one slot need a claim. Keep their first row as the local index
     * instead of hashing server-wide IDs on every attempted draw.
     */
    static final class Keys {
        private static final int[] DISTINCT = new int[0];
        private final int[] offsets;
        private final int[] ids;
        private final int[] first;
        private final long[] claims;

        Keys(int[] boundaries, int[] candidates) {
            offsets = boundaries;
            ids = candidates;
            first = sharedRows(ids);
            claims = first.length == 0 ? null : new long[ids.length];
        }

        private static int[] sharedRows(int[] ids) {
            if (ids.length < 2) {
                return DISTINCT;
            }
            Int2IntOpenHashMap rows = new Int2IntOpenHashMap(ids.length);
            rows.defaultReturnValue(-1);
            int[] index = new int[ids.length];
            boolean shared = false;
            for (int i = 0; i < ids.length; i++) {
                int old = rows.putIfAbsent(ids[i], i);
                index[i] = old < 0 ? i : old;
                shared |= old >= 0;
            }
            return shared ? index : DISTINCT;
        }

        int start(int slot) {
            return offsets[slot];
        }

        int id(int row) {
            return ids[row];
        }

        void begin() {
            if (claims != null) {
                Arrays.fill(claims, 0L);
            }
        }

        long claimed(int row) {
            return claims == null ? 0L : claims[first[row]];
        }

        void claim(int row, long count) {
            if (claims != null) {
                claims[first[row]] += count;
            }
        }
    }
}
