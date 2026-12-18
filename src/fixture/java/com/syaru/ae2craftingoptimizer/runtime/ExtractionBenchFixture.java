package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Random;
import java.util.TreeMap;
import net.minecraft.network.chat.Component;

/**
 * The initial extraction of a standard craft ({@code tryExtractInitialItems}: every used key, MODULATE) through
 * ACO's {@link ExtractionOrder} against AE2's own {@code NetworkStorage.extract}, on many mounts in several priority
 * groups: the same amounts from the same mounts in the same order, and the time of each (the mounts' own cost
 * aside, both visit the mounts of each key in priority order until it is satisfied).
 */
public final class ExtractionBenchFixture {
    private static final int KEYS = 2_000;
    private static final int MOUNTS = 400;

    private ExtractionBenchFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        AEKey[] keys = new AEKey[KEYS];
        for (int i = 0; i < KEYS; i++) {
            keys[i] = new BigWorld.Key("key" + i, BigWorld.ITEMS, null, 0, 0);
        }
        long[] vanilla = run(keys, false);
        long[] aco = run(keys, true);
        check(vanilla[0] == aco[0] && vanilla[1] == aco[1], "the same amounts from the same mounts: " + vanilla[0] + "/"
                + vanilla[1] + " vs " + aco[0] + "/" + aco[1]);
        System.out.println("Extraction bench fixture passed (" + KEYS + " keys over " + MOUNTS + " mounts: AE2's "
                + vanilla[2] / 1_000_000 + " ms, ACO's " + aco[2] / 1_000_000 + " ms; " + vanilla[3] + " mount calls "
                + "each, the same amounts and order)");
    }

    /** {extracted total, checksum of where it came from, nanoseconds, mount calls}, best of five runs. */
    private static long[] run(AEKey[] keys, boolean aco) {
        long[] best = null;
        for (int round = 0; round < 5; round++) {
            Mount[] mounts = mounts(keys);
            // As NetworkStorage keeps its mounts: highest priority first (its PRIORITY_SORTER), walked descending.
            NavigableMap<Integer, List<MEStorage>> priorities = new TreeMap<>((a, b) -> Integer.compare(b, a));
            NetworkStorage network = new NetworkStorage();
            for (int m = 0; m < mounts.length; m++) {
                int priority = m % 7 - 3;
                network.mount(priority, mounts[m]);
                priorities.computeIfAbsent(priority, p -> new ArrayList<>()).add(mounts[m]);
            }
            ExtractionOrder order = new ExtractionOrder(priorities, storage -> false);
            long start = System.nanoTime();
            long total = 0;
            for (AEKey key : keys) {
                long want = 1 + key.hashCode() % 500L + 600;
                total += aco ? order.extract(key, want, Actionable.MODULATE, IActionSource.empty())
                        : network.extract(key, want, Actionable.MODULATE, IActionSource.empty());
            }
            long time = System.nanoTime() - start;
            long[] result = {total, checksum(mounts), time, calls(mounts)};
            best = best == null || time < best[2] ? result : best;
        }
        return best;
    }

    /** Each key in a few mounts of random priorities, some mounts empty for it. */
    private static Mount[] mounts(AEKey[] keys) {
        Random random = new Random(42);
        Mount[] mounts = new Mount[MOUNTS];
        for (int m = 0; m < MOUNTS; m++) {
            mounts[m] = new Mount();
        }
        for (AEKey key : keys) {
            for (int copies = 0; copies < 3; copies++) {
                mounts[random.nextInt(MOUNTS)].stock.addTo(key, 1 + random.nextInt(400));
            }
        }
        return mounts;
    }

    private static long checksum(Mount[] mounts) {
        long sum = 0;
        for (int m = 0; m < mounts.length; m++) {
            for (long amount : mounts[m].stock.values()) {
                sum = sum * 31 + amount * (m + 1);
            }
        }
        return sum;
    }

    private static long calls(Mount[] mounts) {
        long sum = 0;
        for (Mount mount : mounts) {
            sum += mount.calls;
        }
        return sum;
    }

    /** A storage holding some keys; an extraction costs it a lookup. */
    private static final class Mount implements MEStorage {
        final Object2LongOpenHashMap<AEKey> stock = new Object2LongOpenHashMap<>();
        long calls;

        @Override
        public long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
            calls++;
            long taken = Math.min(amount, stock.getLong(what));
            if (taken > 0 && mode == Actionable.MODULATE) {
                stock.addTo(what, -taken);
            }
            return taken;
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            for (Map.Entry<AEKey, Long> entry : stock.entrySet()) {
                out.add(entry.getKey(), entry.getValue());
            }
        }

        @Override
        public Component getDescription() {
            return Component.literal("mount");
        }
    }
}
