package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatch;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatchPort;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;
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
 *   <li>Patterns that allow item and fluid substitutes ({@code canSubstitute}, {@code canSubstituteFluids}),
 *       with substitutes listed for every input: a copy of exactly the pattern's own keys takes the batch and
 *       leaves the matrix as the push per copy through AE2's real fill.</li>
 *   <li>Gates and fallbacks: matrix not formed, node inactive, pattern not listed take nothing, as the first
 *       {@code pushPattern} would; container items, inputs other than the pattern's keys (a substitute taken)
 *       and a cluster without its view push nothing and hand the copies back to the push per copy, which then
 *       leaves the matrix as if no batch had been tried.</li>
 *   <li>Cached matrix (1.4.17+): the same copies, the same cache path per copy and the same inputs consumed on
 *       a miss; new input counters only on a miss instead of per copy; a throw strands the copy in flight. A
 *       pattern that allows substitutes never takes the cache (1.4.18 {@code fillGrid}): new counters per copy,
 *       as per copy.</li>
 * </ul>
 */
public final class MatrixBatchFixture {
    private static final int ROUNDS = 12;
    private static final int SEEDS = 120;
    private static AEItemKey stone;
    private static AEItemKey iron;
    private static AEItemKey tagged;
    private static AEItemKey gold;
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
        gold = AEItemKey.of(Items.GOLD_INGOT);
        long[] totals = new long[4];
        for (int seed = 0; seed < SEEDS; seed++) {
            for (boolean slotsFill : new boolean[] {false, true}) {
                equivalence(seed, slotsFill, false, totals);
                equivalence(seed, slotsFill, true, totals);
            }
        }
        gatesAndFallbacks();
        substitutedFallback();
        cached(false);
        cached(true);
        com.syaru.ae2craftingoptimizer.unified.MatrixFeedProbe.verify(stone, iron, tagged);
        com.syaru.ae2craftingoptimizer.compat.MatrixCompatProbe.verify();
        System.out.println("Matrix batch fixture passed (" + SEEDS * 4 + " worlds x " + ROUNDS + " rounds, half with "
                + "substitutes allowed, " + totals[0] + " copies placed as by pushPattern per copy; grid change events "
                + totals[1] + " -> 0, crafter saves " + totals[2] + " -> " + totals[3] + "; gates, fallbacks, a substitute "
                + "taken, cached reuse, fingerprints)");
    }

    /**
     * The three crafting patterns of a world: a full 3x3 of two keys, a sparse tagged one, a single cell; with
     * {@code substitutes}, each allows item and fluid substitutes and lists one for every input.
     */
    private static List<Pattern> patterns(boolean substitutes) throws Exception {
        List<Pattern> patterns = new ArrayList<>();
        patterns.add(new Pattern(new int[] {0, 0, 0, 1, 1, 1, 0, 0, 0}, substitutes, stone, iron));
        patterns.add(new Pattern(new int[] {-1, 0, -1, 1, -1, 1, -1, 0, -1}, substitutes, tagged, iron));
        patterns.add(new Pattern(new int[] {-1, -1, -1, -1, 0, -1, -1, -1, -1}, substitutes, iron));
        return patterns;
    }

    private static List<Pattern> patterns() throws Exception {
        return patterns(false);
    }

    private static void equivalence(int seed, boolean slotsFill, boolean substitutes, long[] totals) throws Exception {
        List<Pattern> patterns = patterns(substitutes);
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
        return perCopy(host, pattern, copies, slotsFill, pattern::rows);
    }

    /** The matrix's own {@code pushPattern} per copy, each copy with fresh {@code inputs}, until it refuses. */
    private static long perCopy(MatrixModel.Host host, Pattern pattern, long copies, boolean slotsFill,
            Supplier<KeyCounter[]> inputs) {
        long taken = 0;
        host.slotsFill = slotsFill;
        while (taken < copies && host.pushPattern(pattern.details, inputs.get())) {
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

    /**
     * A pattern that allows substitutes, with a substitute taken for one input (tagged stone for stone, which
     * {@code Resolution.exact} refuses, so the feed has no exact grid; {@code MatrixFeedProbe}): the batch pushes
     * nothing, and the push per copy that follows leaves the matrix exactly as in a world that never tried it.
     */
    private static void substitutedFallback() throws Exception {
        Pattern pattern = patterns(true).get(0);
        KeyCounter[] substituted = pattern.rows(tagged, iron);
        for (boolean slotsFill : new boolean[] {false, true}) {
            // One world, reset between the two runs: which crafter takes a job follows its identity hash.
            MatrixModel.Host host = world(2, List.of(pattern));
            String tried = afterSubstitute(host, pattern, slotsFill, true);
            String plain = afterSubstitute(host, pattern, slotsFill, false);
            check(tried.equals(plain), "per copy after the refused batch, as without it\n tried " + tried
                    + "\n plain " + plain);
            check(tried.contains(tagged.toStack().getTag().toString()), "the substitute is in the grid");
        }
        check(substituted[0].get(tagged) == pattern.grid.needed(0), "substituted rows as AE2 would hand them");
    }

    /** A fresh matrix, optionally the refused batch first, then 12 copies per copy with the substitute taken. */
    private static String afterSubstitute(MatrixModel.Host host, Pattern pattern, boolean slotsFill, boolean batch)
            throws Exception {
        for (MatrixModel.Crafter crafter : host.cluster.crafters) {
            crafter.reset();
        }
        host.cluster.form();
        if (batch) {
            String before = snapshot(host);
            MatrixModel.Feed feed = new MatrixModel.Feed(null, false, () -> pattern.rows(tagged, iron));
            unsupported(host, pattern.details, feed, "a substitute taken");
            check(feed.rowsAsked == 0, "a substitute taken: no rows asked");
            CachedMatrix cache = new CachedMatrix(5, CachedMatrix.Path.HIT, -1);
            check(MatrixBatch.reuse(cache, pattern.details, 5, feed) == MatrixBatchPort.UNSUPPORTED && cache.calls == 0
                    && feed.rowsAsked == 0, "a substitute taken: no cached reuse either");
            check(snapshot(host).equals(before), "a substitute taken: the refused batch changes nothing");
        }
        long taken = perCopy(host, pattern, 12, slotsFill, () -> pattern.rows(tagged, iron));
        check(taken > 0, "a substitute taken: the push per copy places copies");
        return taken + " " + snapshot(host);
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

    /**
     * The cached matrix: its own push per copy, input counters reused while a cache hit leaves them unread; with
     * {@code substitutes}, a pattern whose threads never take the cache: every copy fills from new counters.
     */
    private static void cached(boolean substitutes) throws Exception {
        Pattern pattern = patterns(substitutes).get(0);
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
            check(!substitutes || batched.consumed == taken && vanilla.consumed == perCopy,
                    "substitutes allowed: no cache, every copy filled from its inputs: " + seed);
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

        Pattern(int[] layout, boolean substitutes, AEItemKey... keys) throws Exception {
            this.layout = layout;
            this.keys = keys;
            this.details = pattern(layout, keys);
            if (substitutes) {
                substitutable(details);
            }
            this.grid = CraftingSlots.of(details, layout);
            check(grid.plain(), "a plain layout");
            int count = 0;
            for (int row : layout) {
                count += row >= 0 ? 1 : 0;
            }
            this.cells = count;
        }

        KeyCounter[] rows() {
            return rows(keys);
        }

        /** One copy's per-slot inputs of {@code taken}, one key per slot, as many as the slot's cells. */
        KeyCounter[] rows(AEItemKey... taken) {
            KeyCounter[] rows = new KeyCounter[taken.length];
            for (int i = 0; i < taken.length; i++) {
                rows[i] = new KeyCounter();
                rows[i].add(taken[i], grid.needed(i));
            }
            return rows;
        }
    }

    /**
     * Sets {@code canSubstitute} and {@code canSubstituteFluids} and lists a substitute after each input's own
     * key (gold ingot for iron, tagged stone for anything else), as an encoded pattern with substitutes would.
     */
    public static void substitutable(AECraftingPattern pattern) throws Exception {
        CraftingSlotsFixture.set(pattern, "canSubstitute", true);
        CraftingSlotsFixture.set(pattern, "canSubstituteFluids", true);
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            GenericStack own = input.getPossibleInputs()[0];
            AEKey other = iron.equals(own.what()) ? gold : tagged.equals(own.what()) ? stone : tagged;
            CraftingSlotsFixture.set(input, "possibleInputs", new GenericStack[] {own, new GenericStack(other, 1)});
        }
        check(pattern.canSubstitute && pattern.canSubstituteFluids, "substitutes allowed");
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
            // 1.4.18 fillGrid: a pattern with canSubstitute goes to CraftingThread.fillGrid, past the cache.
            boolean uncached = details instanceof AECraftingPattern crafting && crafting.canSubstitute;
            Path step = uncached ? Path.INVALID : path;
            trace.add(step + " " + (step == Path.HIT ? "" : FixtureSupport.snapshot(inputs[0]) + " "
                    + FixtureSupport.snapshot(inputs[1])));
            if (step != Path.HIT) {
                for (KeyCounter row : inputs) {
                    row.clear();
                }
                consumed++;
                drained = true;
                path = path == Path.MISS && !uncached ? Path.HIT : path;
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
