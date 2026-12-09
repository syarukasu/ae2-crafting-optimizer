package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.CountWatcher;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;

/**
 * A v3 job's CPU inventory ({@link BigCountTable} over {@link KeyIndex#GLOBAL} ids) as AE2's
 * {@link ICraftingInventory}, so AE2's own {@link CraftingCpuHelper#extractPatternInputs} picks a slow-lane
 * push's inputs (substitutes, container items) exactly as on an AE2 CPU. Amounts beyond a long are
 * offered as {@link Long#MAX_VALUE}. Fuzzy templates are, as in AE2's list inventory, every held key of
 * the same primary key: an index from primary key to the keys held (a positive count), in the order they
 * came, kept by the table's {@link CountWatcher} (a key enters when its count turns positive, leaves when
 * it turns zero, all leave on clear), so a lookup never walks the table, however many slots are empty.
 */
public final class JobInventory implements ICraftingInventory, CountWatcher {
    private final BigCountTable table;
    private final Object2ObjectOpenHashMap<Object, ObjectLinkedOpenHashSet<AEKey>> held =
            new Object2ObjectOpenHashMap<>();
    private final ObjectArrayList<AEKey> templates = new ObjectArrayList<>();

    public JobInventory(BigCountTable table) {
        this.table = table;
        table.forEachNonZero(this::positive);
        table.watch(this);
    }

    @Override
    public void insert(AEKey what, long amount, Actionable mode) {
        if (amount > 0 && mode == Actionable.MODULATE) {
            table.addLong(KeyIndex.GLOBAL.id(what), amount);
        }
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode) {
        int id = KeyIndex.GLOBAL.peek(what);
        long taken = id < 0 ? 0 : Math.min(table.getLongClamped(id), amount);
        if (taken <= 0) {
            return 0;
        }
        if (mode == Actionable.MODULATE) {
            table.subtractUpToLong(id, taken);
        }
        return taken;
    }

    /** The held keys of {@code input}'s primary key, in the order they came; only that key's bucket is read. */
    @Override
    public Iterable<AEKey> findFuzzyTemplates(AEKey input) {
        templates.clear();
        ObjectLinkedOpenHashSet<AEKey> keys = held.get(input.getPrimaryKey());
        if (keys != null) {
            templates.addAll(keys);
        }
        return templates;
    }

    @Override
    public void positive(int id) {
        AEKey key = KeyIndex.GLOBAL.key(id);
        if (key != null) {
            held.computeIfAbsent(key.getPrimaryKey(), primary -> new ObjectLinkedOpenHashSet<>()).add(key);
        }
    }

    @Override
    public void zero(int id) {
        AEKey key = KeyIndex.GLOBAL.key(id);
        ObjectLinkedOpenHashSet<AEKey> keys = key == null ? null : held.get(key.getPrimaryKey());
        if (keys != null && keys.remove(key) && keys.isEmpty()) {
            held.remove(key.getPrimaryKey());
        }
    }

    @Override
    public void cleared() {
        held.clear();
    }

    /** How many primary keys have held keys (for tests: the index holds no empty slots). */
    int heldPrimaryKeys() {
        return held.size();
    }
}
