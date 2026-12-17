package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.compat.MatrixFeed;
import com.syaru.ae2craftingoptimizer.runtime.CraftingLayout;
import com.syaru.ae2craftingoptimizer.runtime.CraftingSlots;
import com.google.gson.internal.UnsafeAllocator;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;

/**
 * The slow-lane side of a matrix batch: {@link Resolution#exact} accepts only a copy that is, slot by slot,
 * the pattern's own key times its cells and nothing else (the inputs AE2's fill consumes to the last unit);
 * {@link BatchFeed} reports copies to the step's receipt as AE2's push per copy; {@link ProviderPort} picks
 * the batch only for a crafting pattern into a ready matrix. A pattern that allows substitutes
 * ({@code canSubstitute}, {@code canSubstituteFluids}) keeps its exact grid for a copy of its own keys and loses
 * it as soon as a substitute is taken.
 */
public final class MatrixFeedProbe {
    private static final int[] LAYOUT = {0, 0, 0, 1, 1, 1, 0, 0, 0};

    private MatrixFeedProbe() {
    }

    public static void verify(AEItemKey stone, AEItemKey iron, AEItemKey tagged) throws Exception {
        AECraftingPattern pattern = pattern(stone, iron);
        CraftingSlots grid = CraftingSlots.of(pattern, LAYOUT);
        check(exact(grid, new AEKey[] {stone, iron}, new long[] {6, 3}, new int[] {0, 1}), "the pattern's own keys");
        check(!exact(grid, new AEKey[] {stone, iron}, new long[] {6, 4}, new int[] {0, 1}), "one unit more");
        check(!exact(grid, new AEKey[] {stone, iron}, new long[] {5, 3}, new int[] {0, 1}), "one unit less");
        check(!exact(grid, new AEKey[] {tagged, iron}, new long[] {6, 3}, new int[] {0, 1}), "another variant");
        check(!exact(grid, new AEKey[] {iron, stone}, new long[] {3, 6}, new int[] {1, 0}), "slots out of order");
        check(!exact(grid, new AEKey[] {tagged, stone, iron}, new long[] {0, 6, 3}, new int[] {0, 0, 1}),
                "a zero row beside the key (AE2's fill would see two variants)");
        check(!exact(grid, new AEKey[] {stone}, new long[] {6}, new int[] {0}), "a slot missing");
        Resolution choice = resolution(new AEKey[] {stone, iron}, new long[] {6, 3}, new int[] {0, 1});
        PushReceipt receipt = new PushReceipt();
        MatrixFeed feed = new BatchFeed(receipt, choice).bind(pattern);
        check(feed.exactGrid() == null, "no layout kept for the pattern (no CraftingGridFillMixin here): per copy");
        check(!feed.leavesContainers(), "no container items");
        KeyCounter[] rows = feed.rows();
        check(rows.length == 2 && rows[0].get(stone) == 6 && rows[1].get(iron) == 3 && rows != feed.rows(),
                "fresh AE2 per-slot inputs");
        feed.handing();
        feed.handed(true);
        feed.handing();
        check(receipt.taken() == 1 && receipt.stranded() == 1, "copies reported as AE2's push per copy");
        feed.handed(false);
        check(receipt.taken() == 1 && receipt.stranded() == 0, "a refusal takes nothing");
        substitutes(stone, iron, tagged);
        ports(pattern);
    }

    /**
     * A pattern with substitutes allowed and listed, whose layout {@code CraftingGridFillMixin} keeps (as in the
     * game): its own keys give the feed the exact grid; a substitute taken for one slot gives none.
     */
    private static void substitutes(AEItemKey stone, AEItemKey iron, AEItemKey tagged) throws Exception {
        AECraftingPattern twin = pattern(stone, iron);
        com.syaru.ae2craftingoptimizer.runtime.MatrixBatchFixture.substitutable(twin);
        CraftingSlots grid = CraftingSlots.of(twin, LAYOUT);
        check(grid.plain(), "a pattern with substitutes allowed keeps its plain layout");
        AECraftingPattern laid = Laid.of(twin, grid);
        Resolution own = resolution(new AEKey[] {stone, iron}, new long[] {6, 3}, new int[] {0, 1});
        check(new BatchFeed(new PushReceipt(), own).bind(laid).exactGrid() == grid, "its own keys: the exact grid");
        Resolution substituted = resolution(new AEKey[] {tagged, iron}, new long[] {6, 3}, new int[] {0, 1});
        check(!substituted.exact(grid), "a substitute taken is not exact");
        check(new BatchFeed(new PushReceipt(), substituted).bind(laid).exactGrid() == null,
                "a substitute taken: no exact grid, per copy");
        Resolution mixed = resolution(new AEKey[] {stone, tagged, iron}, new long[] {3, 3, 3}, new int[] {0, 0, 1});
        check(new BatchFeed(new PushReceipt(), mixed).bind(laid).exactGrid() == null,
                "own key and substitute in one slot: no exact grid, per copy");
    }

    private static void ports(AECraftingPattern pattern) throws Exception {
        check(ProviderPort.slow(new Matrix(true), pattern, 0) == ProviderPort.MATRIX_BATCH, "a ready matrix batches");
        check(ProviderPort.slow(new Matrix(false), pattern, 0) == ProviderPort.AE2, "a vetoed matrix pushes per copy");
        IPatternDetails other = UnsafeAllocator.INSTANCE.newInstance(Plain.class);
        check(ProviderPort.slow(new Matrix(true), other, 0) == ProviderPort.AE2, "only AECraftingPattern itself");
    }

    private static boolean exact(CraftingSlots grid, AEKey[] keys, long[] amounts, int[] slots) {
        return resolution(keys, amounts, slots).exact(grid);
    }

    private static Resolution resolution(AEKey[] keys, long[] amounts, int[] slots) {
        Resolution resolution = new Resolution();
        resolution.begin();
        for (int i = 0; i < keys.length; i++) {
            resolution.slot(slots[i]);
            resolution.row(keys[i], amounts[i]);
        }
        return resolution;
    }

    private static AECraftingPattern pattern(AEItemKey a, AEItemKey b) throws Exception {
        return com.syaru.ae2craftingoptimizer.runtime.MatrixBatchFixture.pattern(LAYOUT, a, b);
    }

    /** A provider that is a matrix batch port, ready or vetoed. */
    private record Matrix(boolean ready) implements ICraftingProvider, MatrixBatchPort {
        @Override
        public boolean aco$batchReady() {
            return ready;
        }

        @Override
        public long aco$pushCopies(AECraftingPattern pattern, long copies, MatrixFeed feed) {
            return UNSUPPORTED;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            return false;
        }

        @Override
        public boolean isBusy() {
            return false;
        }
    }

    /** {@code twin} with the layout {@code CraftingGridFillMixin} keeps for it (no mixin runs in a fixture). */
    private static final class Laid extends AECraftingPattern implements CraftingLayout {
        private CraftingSlots layout;

        private Laid() {
            super(null, null);
        }

        static Laid of(AECraftingPattern twin, CraftingSlots layout) throws Exception {
            Laid laid = UnsafeAllocator.INSTANCE.newInstance(Laid.class);
            for (Field field : AECraftingPattern.class.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    field.setAccessible(true);
                    field.set(laid, field.get(twin));
                }
            }
            laid.layout = layout;
            return laid;
        }

        @Override
        public CraftingSlots aco$layout() {
            return layout;
        }
    }

    /** A crafting pattern subclass: not AECraftingPattern itself. */
    private static final class Plain extends AECraftingPattern {
        private Plain() {
            super(null, null);
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
