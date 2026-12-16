package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatch;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatchPort;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;

/**
 * ExtendedAE assembler matrix batch push ({@link MatrixBatch}) against the matrix's own {@code pushPattern}
 * once per copy, on the same objects, round after round.
 * <ul>
 *   <li>Pre-cache (1.4.12 = the pack's 1.4.15 matrix): the same copies taken, the same crafter and thread for
 *       each, the same thread state (plan, push side, {@code forcePlan}, {@code reboot}, awake, grid stacks by
 *       item, count and tag, one stack per cell), crafter state bits and grid alerts, the cluster's available
 *       and busy sets in iteration order and its status cache; against AE2's original grid fill and ACO's
 *       {@code CraftingSlots} fill. The batch fires no grid change event and saves each crafter once.</li>
 *   <li>Gates and fallbacks: matrix not formed, node inactive, pattern not listed take nothing, as the first
 *       {@code pushPattern} would; substitutes, container items, inputs other than the pattern's keys and a
 *       cluster without its view push nothing and hand the copies back to the push per copy.</li>
 *   <li>Cached matrix (1.4.17+): the same copies, the same cache path per copy and the same inputs consumed on
 *       a miss; new input counters only on a miss instead of per copy; a throw strands the copy in flight.</li>
 * </ul>
 */
public final class MatrixBatchFixture {
    private static final int ROUNDS = 12;
    private static final int SEEDS = 120;
    private static AEItemKey stone;
    private static AEItemKey iron;
    private static AEItemKey tagged;
    private static int definitions;

    private MatrixBatchFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        stone = AEItemKey.of(Items.STONE);
        iron = AEItemKey.of(Items.IRON_INGOT);
        CompoundTag tag = new CompoundTag();
        tag.putString("fixture", "tagged");
        tagged = AEItemKey.of(Items.STONE, tag);
        long[] totals = new long[4];
        for (int seed = 0; seed < SEEDS; seed++) {
            for (boolean slotsFill : new boolean[] {false, true}) {
                equivalence(seed, slotsFill, totals);
            }
        }
        gatesAndFallbacks();
        cached();
        com.syaru.ae2craftingoptimizer.unified.MatrixFeedProbe.verify(stone, iron, tagged);
        com.syaru.ae2craftingoptimizer.compat.MatrixCompatProbe.verify();
        System.out.println("Matrix batch fixture passed (" + SEEDS * 2 + " worlds x " + ROUNDS + " rounds, "
                + totals[0] + " copies placed as by pushPattern per copy; grid change events " + totals[1] + " -> 0, "
                + "crafter saves " + totals[2] + " -> " + totals[3] + "; gates, fallbacks, cached reuse, fingerprints)");
    }

    /** The three crafting patterns of a world: a full 3x3 of two keys, a sparse tagged one, a single cell. */
    private static List<Pattern> patterns() throws Exception {
        List<Pattern> patterns = new ArrayList<>();
        patterns.add(new Pattern(new int[] {0, 0, 0, 1, 1, 1, 0, 0, 0}, stone, iron));
        patterns.add(new Pattern(new int[] {-1, 0, -1, 1, -1, 1, -1, 0, -1}, tagged, iron));
        patterns.add(new Pattern(new int[] {-1, -1, -1, -1, 0, -1, -1, -1, -1}, iron));
        return patterns;
    }

    private static void equivalence(int seed, boolean slotsFill, long[] totals) throws Exception {
        List<Pattern> patterns = patterns();
        MatrixModel.Host host = world(1 + seed % 5, patterns);
        long[] perCopy = new long[3];
        List<String> vanilla = run(host, patterns, seed, slotsFill, false, perCopy);
        long[] batch = new long[3];
        List<String> batched = run(host, patterns, seed, slotsFill, true, batch);
        check(vanilla.size() == batched.size(), "same rounds");
        for (int i = 0; i < vanilla.size(); i++) {
            check(vanilla.get(i).equals(batched.get(i)), "seed " + seed + " step " + i + "\n vanilla " + vanilla.get(i)
                    + "\n batch   " + batched.get(i));
        }
        check(perCopy[0] == batch[0] && batch[1] == 0L, "the same copies, no grid event in the batch");
        totals[0] += batch[0];
        totals[1] += perCopy[1];
        totals[2] += perCopy[2];
        totals[3] += batch[2];
    }

    private static MatrixModel.Host world(int crafters, List<Pattern> patterns) {
        MatrixModel.Host host = new MatrixModel.Host();
        for (int i = 0; i < crafters; i++) {
            host.cluster.crafters.add(new MatrixModel.Crafter(host.cluster, i));
        }
        for (Pattern pattern : patterns) {
            host.patterns.add(pattern.details);
        }
        return host;
    }

    /**
     * One world's rounds from a fresh matrix: some threads busy first, then pushes of random patterns and sizes,
     * with finished crafts between them, per copy or by batch; {@code stats} counts the pushes' copies, grid
     * change events and crafter saves.
     */
    private static List<String> run(MatrixModel.Host host, List<Pattern> patterns, int seed, boolean slotsFill,
            boolean batch, long[] stats) throws Exception {
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            crafter.reset();
        }
        host.formed = true;
        host.active = true;
        host.cluster.form();
        Random random = new Random(seed * 31L + (slotsFill ? 7 : 0));
        List<String> trace = new ArrayList<>();
        perCopy(host, patterns.get(0), random.nextInt(9 * host.cluster.crafters.size()), slotsFill);
        for (int round = 0; round < ROUNDS; round++) {
            Pattern pattern = patterns.get(random.nextInt(patterns.size()));
            long copies = 1 + random.nextInt(48);
            int events = eventsOf(host);
            int saves = savesOf(host);
            int[] loaded = loaded(host);
            long taken;
            if (batch) {
                MatrixModel.Feed feed = new MatrixModel.Feed(pattern.grid, false, pattern::rows);
                taken = MatrixBatch.push(host, pattern.details, copies, feed);
                check(feed.taken == taken && feed.stranded == 0 && feed.rowsAsked == 0, "receipt per copy, no rows");
                check(savesOf(host) - saves == touched(host, loaded), "each crafter that took a copy saves once");
            } else {
                taken = perCopy(host, pattern, copies, slotsFill);
                check(eventsOf(host) - events == taken * pattern.cells && savesOf(host) - saves
                        == taken * (pattern.cells + 1L), "per copy: an event and a save per cell, a save per copy");
            }
            stats[0] += taken;
            stats[1] += eventsOf(host) - events;
            stats[2] += savesOf(host) - saves;
            trace.add("round " + round + " took " + taken + " of " + copies + " " + snapshot(host));
            finishSome(host, random);
            trace.add("finished " + snapshot(host));
        }
        return trace;
    }

    /** The matrix's own {@code pushPattern} per copy, each copy with fresh exact inputs, until it refuses. */
    private static long perCopy(MatrixModel.Host host, Pattern pattern, long copies, boolean slotsFill) {
        long taken = 0;
        host.slotsFill = slotsFill;
        while (taken < copies && host.pushPattern(pattern.details, pattern.rows())) {
            taken++;
        }
        return taken;
    }

    private static void finishSome(MatrixModel.Host host, Random random) {
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            for (MatrixModel.Core thread : crafter.threads) {
                if (thread.loaded() && random.nextBoolean()) {
                    thread.finish();
                }
            }
            host.cluster.updateCrafter(crafter);
        }
    }

    private static String snapshot(MatrixModel.Host host) {
        StringBuilder out = new StringBuilder(host.cluster.snapshot());
        IdentityHashMap<net.minecraft.world.item.ItemStack, Boolean> seen = new IdentityHashMap<>();
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            out.append(" | crafter ").append(crafter.index).append(" states ").append(crafter.states).append(" wakes ")
                    .append(crafter.wakes).append(" used ").append(crafter.usedThread());
            for (MatrixModel.Core thread : crafter.threads) {
                out.append(" {").append(thread.snapshot(seen)).append('}');
            }
        }
        return out.toString();
    }

    private static int[] loaded(MatrixModel.Host host) {
        int[] loaded = new int[host.cluster.crafters.size()];
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            for (MatrixModel.Core thread : crafter.threads) {
                loaded[crafter.index] += thread.loaded() ? 1 : 0;
            }
        }
        return loaded;
    }

    private static int touched(MatrixModel.Host host, int[] before) {
        int[] after = loaded(host);
        int touched = 0;
        for (int i = 0; i < after.length; i++) {
            touched += after[i] != before[i] ? 1 : 0;
        }
        return touched;
    }

    private static int eventsOf(MatrixModel.Host host) {
        int events = 0;
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            events += crafter.events;
        }
        return events;
    }

    private static int savesOf(MatrixModel.Host host) {
        int saves = 0;
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            saves += crafter.saves;
        }
        return saves;
    }

    private static void gatesAndFallbacks() throws Exception {
        List<Pattern> patterns = patterns();
        Pattern pattern = patterns.get(0);
        MatrixModel.Host host = world(2, patterns);
        host.cluster.form();
        String before = snapshot(host);
        host.formed = false;
        gate(host, pattern, "not formed");
        host.formed = true;
        host.active = false;
        gate(host, pattern, "node inactive");
        host.active = true;
        host.patterns.remove(pattern.details);
        gate(host, pattern, "pattern not listed");
        host.patterns.add(pattern.details);
        check(snapshot(host).equals(before), "a closed gate changes nothing");
        unsupported(host, pattern.details, new MatrixModel.Feed(pattern.grid, true, pattern::rows), "container items");
        unsupported(host, pattern.details, new MatrixModel.Feed(null, false, pattern::rows), "inexact inputs");
        AECraftingPattern substitute = pattern(pattern.layout, stone, iron);
        CraftingSlotsFixture.set(substitute, "canSubstitute", true);
        host.patterns.add(substitute);
        unsupported(host, substitute, new MatrixModel.Feed(pattern.grid, false, pattern::rows), "substitutes");
        MatrixModel.Host viewless = new MatrixModel.Host() {
            @Override
            public com.syaru.ae2craftingoptimizer.compat.MatrixViews.Cluster aco$cluster() {
                return null;
            }
        };
        viewless.patterns.add(pattern.details);
        unsupported(viewless, pattern.details, new MatrixModel.Feed(pattern.grid, false, pattern::rows), "no cluster view");
        check(snapshot(host).equals(before), "a fallback changes nothing");
    }

    private static void gate(MatrixModel.Host host, Pattern pattern, String why) {
        MatrixModel.Feed feed = new MatrixModel.Feed(pattern.grid, false, pattern::rows);
        check(MatrixBatch.push(host, pattern.details, 5, feed) == 0L && feed.taken == 0L, why + ": nothing taken");
        check(!host.pushPattern(pattern.details, pattern.rows()), why + ": as the first pushPattern refuses");
    }

    private static void unsupported(MatrixModel.Host host, AECraftingPattern details, MatrixModel.Feed feed, String why) {
        check(MatrixBatch.push(host, details, 5, feed) == MatrixBatchPort.UNSUPPORTED && feed.taken == 0L
                && feed.stranded == 0L, why + ": back to the push per copy, nothing handed over");
    }

    /** The cached matrix: its own push per copy, input counters reused while a cache hit leaves them unread. */
    private static void cached() throws Exception {
        Pattern pattern = patterns().get(0);
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            int capacity = random.nextInt(30);
            long copies = 1 + random.nextInt(40);
            CachedMatrix.Path start = CachedMatrix.Path.values()[random.nextInt(3)];
            CachedMatrix vanilla = new CachedMatrix(capacity, start, -1);
            long perCopy = 0;
            while (perCopy < copies && vanilla.pushPattern(pattern.details, pattern.rows())) {
                perCopy++;
            }
            CachedMatrix batched = new CachedMatrix(capacity, start, -1);
            MatrixModel.Feed feed = new MatrixModel.Feed(pattern.grid, false, pattern::rows);
            long taken = MatrixBatch.reuse(batched, pattern.details, copies, feed);
            check(taken == perCopy && feed.taken == taken, "the same copies taken: " + seed);
            check(vanilla.trace.equals(batched.trace), "the same cache path and inputs per copy: " + seed);
            check(feed.rowsAsked == 1 + batched.refills, "new counters only after a consuming fill: " + seed);
            check(batched.refills <= batched.consumed && feed.rowsAsked <= vanilla.calls, "never more counters than per copy");
        }
        CachedMatrix throwing = new CachedMatrix(10, CachedMatrix.Path.HIT, 4);
        MatrixModel.Feed feed = new MatrixModel.Feed(pattern.grid, false, pattern::rows);
        try {
            MatrixBatch.reuse(throwing, pattern.details, 10, feed);
            throw new AssertionError("exception lost");
        } catch (IllegalStateException expected) {
            check(feed.taken == 3 && feed.stranded == 1, "copies before the throw taken, the one in flight stranded");
        }
        MatrixModel.Feed containers = new MatrixModel.Feed(pattern.grid, true, pattern::rows);
        check(MatrixBatch.reuse(new CachedMatrix(5, CachedMatrix.Path.HIT, -1), pattern.details, 5, containers)
                == MatrixBatchPort.UNSUPPORTED && containers.rowsAsked == 0, "container items stay per copy");
    }

    /** A crafting pattern of {@code layout}; its definition (what AE2's {@code equals} compares) is its own. */
    public static AECraftingPattern pattern(int[] layout, AEItemKey... keys) throws Exception {
        AECraftingPattern pattern = CraftingSlotsFixture.pattern(layout, keys);
        CompoundTag tag = new CompoundTag();
        tag.putInt("fixture pattern", ++definitions);
        CraftingSlotsFixture.set(pattern, "definition", AEItemKey.of(Items.PAPER, tag));
        return pattern;
    }

    /** One crafting pattern of the fixture with its audited layout and exact inputs per copy. */
    private static final class Pattern {
        final int[] layout;
        final AECraftingPattern details;
        final CraftingSlots grid;
        final AEItemKey[] keys;
        final int cells;

        Pattern(int[] layout, AEItemKey... keys) throws Exception {
            this.layout = layout;
            this.keys = keys;
            this.details = pattern(layout, keys);
            this.grid = CraftingSlots.of(details, layout);
            check(grid.plain(), "a plain layout");
            int count = 0;
            for (int row : layout) {
                count += row >= 0 ? 1 : 0;
            }
            this.cells = count;
        }

        KeyCounter[] rows() {
            KeyCounter[] rows = new KeyCounter[keys.length];
            for (int i = 0; i < keys.length; i++) {
                rows[i] = new KeyCounter();
                rows[i].add(keys[i], grid.needed(i));
            }
            return rows;
        }
    }

    /**
     * A cached matrix (1.4.18 {@code CraftingMatrixThread.fillGrid}) with {@code capacity} free threads: a cache
     * hit leaves the inputs unread; a miss fills from them (AE2's fill empties every row) and caches the
     * result; an invalid entry fills from them every time.
     */
    private static final class CachedMatrix implements ICraftingProvider {
        enum Path { HIT, MISS, INVALID }

        final List<String> trace = new ArrayList<>();
        final int throwAt;
        int capacity;
        Path path;
        int consumed;
        int refills;
        int calls;
        boolean drained;

        CachedMatrix(int capacity, Path path, int throwAt) {
            this.capacity = capacity;
            this.path = path;
            this.throwAt = throwAt;
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            refills += drained ? 1 : 0;
            drained = false;
            if (++calls == throwAt) {
                throw new IllegalStateException("matrix failed");
            }
            if (capacity == 0) {
                return false;
            }
            capacity--;
            trace.add(path + " " + (path == Path.HIT ? "" : FixtureSupport.snapshot(inputs[0]) + " "
                    + FixtureSupport.snapshot(inputs[1])));
            if (path != Path.HIT) {
                for (KeyCounter row : inputs) {
                    row.clear();
                }
                consumed++;
                drained = true;
                path = path == Path.MISS ? Path.HIT : path;
            }
            return true;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        @Override
        public boolean isBusy() {
            return capacity == 0;
        }
    }
}
