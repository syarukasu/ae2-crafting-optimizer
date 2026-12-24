package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.exec.JobInventory;
import com.syaru.ae2craftingoptimizer.unified.exec.ResolverProbe;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.snapshot;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The slow lane's inputs chosen in ACO against AE2's own {@link CraftingCpuHelper#extractPatternInputs},
 * called once per copy until it fails: random patterns (substitutes in order, fuzzy variants, multipliers,
 * container items) over random inventories. ACO's batches, each taken at once, give AE2's sequence of
 * copies slot for slot and key for key, the same container items, and the same inventory after; a batch
 * ends where AE2's choice would change. Counts beyond a long (10^21) are offered as AE2 sees them.
 */
public final class InputResolverFixture {
    private static final int CASES = 3_000;
    private static final int MAX_COPIES = 400;

    private InputResolverFixture() {
    }

    public static void main(String[] args) {
        long seed = Long.getLong("aco.bigSeed", 20_261_209L);
        Random random = new Random(seed);
        Object[] families = {new Object(), new Object(), new Object()};
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            AEKey key = new BigWorld.Key("k" + i, BigWorld.ITEMS, i < 6 ? families[i % 3] : null, 0, 0);
            KeyIndex.GLOBAL.idOf(key);
            keys.add(key);
        }
        AEKey tool = new BigWorld.Key("tool", BigWorld.ITEMS, null, 0, 0);
        long copies = 0;
        long batches = 0;
        for (int c = 0; c < CASES; c++) {
            long[] counted = compare(c, random, keys, tool);
            copies += counted[0];
            batches += counted[1];
        }
        shortFirstChoice(keys);
        beyondALong(keys);
        System.out.println("Input resolver fixture passed (seed " + seed + ", " + CASES + " patterns: " + copies
                + " copies as AE2 extracts them, in " + batches + " batches)");
    }

    private static BigWorld.Pattern pattern(Random random, List<AEKey> keys, AEKey tool) {
        int slots = 1 + random.nextInt(3);
        BigWorld.Input[] inputs = new BigWorld.Input[slots];
        for (int s = 0; s < slots; s++) {
            GenericStack[] possible = new GenericStack[1 + random.nextInt(3)];
            for (int p = 0; p < possible.length; p++) {
                possible[p] = new GenericStack(keys.get(random.nextInt(keys.size())), 1 + random.nextInt(3));
            }
            inputs[s] = new BigWorld.Input(possible, 1 + random.nextInt(3), random.nextInt(3) == 0 ? tool : null,
                    random.nextBoolean());
        }
        return new BigWorld.Pattern("p", new GenericStack[] {new GenericStack(tool, 1)}, inputs);
    }

    private static BigCountTable inventory(Random random, List<AEKey> keys) {
        BigCountTable table = new BigCountTable();
        for (AEKey key : keys) {
            if (random.nextInt(3) > 0) {
                table.addLong(KeyIndex.GLOBAL.idOf(key), random.nextInt(random.nextBoolean() ? 12 : 400));
            }
        }
        return table;
    }

    private static BigCountTable copyOf(BigCountTable table) {
        BigCountTable copy = new BigCountTable();
        table.forEachNonZero(id -> copy.setExact(id, table.getBig(id)));
        return copy;
    }

    private static long[] compare(int c, Random random, List<AEKey> keys, AEKey tool) {
        BigWorld.Pattern details = pattern(random, keys, tool);
        BigCountTable theirs = inventory(random, keys);
        BigCountTable ours = copyOf(theirs);
        List<String> ae2 = ae2Copies(details, theirs);
        List<String> aco = new ArrayList<>();
        ResolverProbe probe = new ResolverProbe(ours);
        long batches = 0;
        while (aco.size() < MAX_COPIES) {
            long batch = probe.resolve(details, MAX_COPIES - aco.size());
            if (batch <= 0) {
                break;
            }
            String copy = describe(probe.counters(details.getInputs().length), probe.containers());
            for (long i = 0; i < batch; i++) {
                aco.add(copy);
            }
            probe.take(batch);
            batches++;
        }
        check(aco.equals(ae2), "case " + c + ": ACO's copies " + aco + " are AE2's " + ae2);
        for (AEKey key : keys) {
            int id = KeyIndex.GLOBAL.idOf(key);
            check(ours.getBig(id).equals(theirs.getBig(id)), "case " + c + ": the same " + key + " is left");
        }
        return new long[] {aco.size(), batches};
    }

    private static List<String> ae2Copies(BigWorld.Pattern details, BigCountTable table) {
        JobInventory inventory = new JobInventory(table);
        List<String> copies = new ArrayList<>();
        while (copies.size() < MAX_COPIES) {
            KeyCounter outputs = new KeyCounter();
            KeyCounter containers = new KeyCounter();
            KeyCounter[] inputs = CraftingCpuHelper.extractPatternInputs(details, inventory, null, outputs, containers);
            if (inputs == null) {
                break;
            }
            copies.add(describe(inputs, containers));
        }
        return copies;
    }

    private static String describe(KeyCounter[] slots, KeyCounter containers) {
        List<Map<AEKey, Long>> parts = new ArrayList<>();
        for (KeyCounter slot : slots) {
            parts.add(snapshot(slot));
        }
        return parts + "+" + snapshot(containers);
    }

    /** Zero extracted by AE2 is observable in the raw KeyCounter and can change the order of other keys. */
    private static void shortFirstChoice(List<AEKey> keys) {
        AEKey a = keys.get(8);
        AEKey b = keys.get(2);
        var options = new GenericStack[] {new GenericStack(a, 2), new GenericStack(b, 3), new GenericStack(a, 1)};
        var details = new BigWorld.Pattern("short", new GenericStack[0],
                new BigWorld.Input[] {new BigWorld.Input(options, 3L, null, false)});
        var ours = new BigCountTable();
        ours.addLong(KeyIndex.GLOBAL.idOf(a), 1L);
        ours.addLong(KeyIndex.GLOBAL.idOf(b), 24L);
        var theirs = new JobInventory(copyOf(ours));
        var resolver = new ResolverProbe(ours);
        for (long copies : new long[] {2L, 1L, 1L}) {
            var reference = CraftingCpuHelper.extractPatternInputs(details, theirs, null, new KeyCounter(), new KeyCounter());
            check(resolver.resolve(details, 50L) == copies, "a zero entry consumes no inventory or batch capacity");
            check(rows(reference[0]).equals(rows(resolver.counters(1)[0])), "same raw variant order including zero");
            resolver.take(1L);
        }
        check(ours.nonZeroCount() == 0, "the last copy consumed one A and six B");
    }

    private static List<String> rows(KeyCounter slot) {
        List<String> rows = new ArrayList<>();
        for (var entry : slot) {
            rows.add(entry.getKey() + "=" + entry.getLongValue());
        }
        return rows;
    }

    /** Counts beyond a long: a batch is bounded by what a long offers, and the rest stays exact. */
    private static void beyondALong(List<AEKey> keys) {
        BigWorld.Pattern details = new BigWorld.Pattern("big", new GenericStack[0], new BigWorld.Input[] {
            new BigWorld.Input(new GenericStack[] {new GenericStack(keys.get(7), 3)}, 1, null, false)});
        BigCountTable table = new BigCountTable();
        int id = KeyIndex.GLOBAL.idOf(keys.get(7));
        BigInteger huge = BigInteger.TEN.pow(21);
        table.setExact(id, huge);
        ResolverProbe probe = new ResolverProbe(table);
        long batch = probe.resolve(details, Long.MAX_VALUE);
        check(batch == Long.MAX_VALUE / 3, "a batch covers what a long offers: " + batch);
        probe.take(1_000_000L);
        check(table.getBig(id).equals(huge.subtract(BigInteger.valueOf(3_000_000L))),
                "taking from 10^21 stays exact: " + table.getBig(id));
    }
}
