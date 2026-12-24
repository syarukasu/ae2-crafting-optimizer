package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.FuzzyMode;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern.CraftingGridAccessor;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.api.KeyCounterLists;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;

/**
 * An immutable 3x3 layout for the ordinary item-only case. Check once per compressed input before
 * writing any cell. Substituted keys, fluid slots, split rows and tools use AE2's original fill.
 * No inventory, item stack, consumer or mutable amount is retained between calls.
 */
public final class CraftingSlots {
    private static final int CELLS = AECraftingPattern.CRAFTING_GRID_SLOTS;
    private static final CraftingSlots VANILLA = new CraftingSlots(new int[0], 0);
    private final int[] layout;
    private final AEItemKey[] keys;
    private final int[] needed;
    /** The cells {@link #place} sets, ascending, with {@link #cellKeys} the key of each: filled cells only. */
    private final int[] cells;
    private final AEItemKey[] cellKeys;

    private CraftingSlots(int[] sparse, int size) {
        layout = sparse.clone();
        keys = new AEItemKey[size];
        needed = new int[size];
        cells = filled(layout);
        cellKeys = new AEItemKey[cells.length];
    }

    private static int[] filled(int[] layout) {
        int count = 0;
        for (int row : layout) {
            count += row == -1 ? 0 : 1;
        }
        int[] cells = new int[count];
        int next = 0;
        for (int cell = 0; cell < layout.length; cell++) {
            if (layout[cell] != -1) {
                cells[next] = cell;
                next++;
            }
        }
        return cells;
    }

    /** The layout {@code CraftingGridFillMixin} keeps for {@code pattern}, or AE2's fill when it keeps none. */
    public static CraftingSlots layout(AECraftingPattern pattern) {
        return pattern instanceof Layout known ? known.aco$layout() : VANILLA;
    }

    /** Only AECraftingPattern itself has the known slot and substitution rules. */
    public static CraftingSlots of(AECraftingPattern pattern, int[] sparse) {
        if (pattern.getClass() != AECraftingPattern.class || sparse.length != CELLS) {
            return VANILLA;
        }
        CraftingSlots slots = new CraftingSlots(sparse, pattern.getInputs().length);
        return slots.index(pattern) ? slots.compact() : VANILLA;
    }

    /** Each filled cell's key, read once from its row, for {@link #place}. */
    private CraftingSlots compact() {
        for (int i = 0; i < cells.length; i++) {
            cellKeys[i] = keys[layout[cells[i]]];
        }
        return this;
    }

    private boolean index(AECraftingPattern pattern) {
        for (int i = 0; i < CELLS; i++) {
            if (layout[i] != -1 && !indexCell(pattern, i)) {
                return false;
            }
        }
        return distinctRows();
    }

    /** A single-row counter shared between two compressed slots must never pass the preflight. */
    private boolean distinctRows() {
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] == null || repeated(i)) {
                return false;
            }
        }
        return true;
    }

    private boolean repeated(int row) {
        for (int i = 0; i < row; i++) {
            if (keys[row].equals(keys[i])) {
                return true;
            }
        }
        return false;
    }

    private boolean indexCell(AECraftingPattern pattern, int cell) {
        int row = layout[cell];
        if (row < 0 || row >= keys.length || pattern.getValidFluid(cell) != null) {
            return false;
        }
        AEKey key = pattern.getSparseInputs()[cell].what();
        if (!(key instanceof AEItemKey item) || item.getFuzzySearchMaxValue() > 0) {
            return false;
        }
        keys[row] = item;
        needed[row]++;
        return true;
    }

    /**
     * The grid callback runs before that cell's debit, including when it throws. A new stack for
     * every cell keeps tags and capabilities independent. AE2's own remove retains its zero rows.
     */
    public boolean fill(KeyCounter[] inputs, CraftingGridAccessor grid) {
        if (this == VANILLA || inputs.length != keys.length || !covered(inputs)) {
            return false;
        }
        for (int cell = 0; cell < CELLS; cell++) {
            int row = layout[cell];
            if (row != -1) {
                AEItemKey key = keys[row];
                grid.set(cell, key.toStack());
                inputs[row].remove(key, 1L);
            }
        }
        return true;
    }

    /**
     * The cells {@link #fill} sets, in its order, written straight into a grid's slots, for a caller that
     * proved the copy's inputs are exactly {@link #key} times {@link #needed} per row. A new stack per cell
     * ({@code AEItemKey.toStack}: a new {@code ItemStack} with its own copy of the tag), over the filled cells
     * only.
     */
    public void place(NonNullList<ItemStack> grid) {
        for (int i = 0; i < cells.length; i++) {
            grid.set(cells[i], cellKeys[i].toStack());
        }
    }

    /** Whether the layout is known; AE2's own fill serves every other pattern. */
    public boolean plain() {
        return this != VANILLA;
    }

    /** The compressed input rows. */
    public int rows() {
        return keys.length;
    }

    /** The only key row {@code row} takes. */
    public AEItemKey key(int row) {
        return keys[row];
    }

    /** How many cells row {@code row} fills, the amount of its key one copy takes. */
    public int needed(int row) {
        return needed[row];
    }

    private boolean covered(KeyCounter[] inputs) {
        for (int row = 0; row < keys.length; row++) {
            KeyCounter counter = inputs[row];
            AEItemKey key = keys[row];
            if (!single(counter, key) || counter.get(key) < needed[row]) {
                return false;
            }
        }
        return true;
    }

    private static boolean single(KeyCounter counter, AEItemKey key) {
        return singlePrimary(counter)
                && counter.findFuzzy(key, FuzzyMode.IGNORE_ALL) instanceof Object2LongMap.FastEntrySet<?> rows
                && rows.size() == 1;
    }

    private static boolean singlePrimary(Object counter) {
        return counter instanceof KeyCounterLists view ? view.aco$lists().size() == 1
                : counter instanceof KeyCounter table && table.size() == 1;
    }

    /** An {@code AECraftingPattern} that keeps its audited grid layout ({@code CraftingGridFillMixin}). */
    public interface Layout {
        /** The pattern's layout, computed once; {@link CraftingSlots#plain} is false for AE2's own fill. */
        CraftingSlots aco$layout();
    }
}
