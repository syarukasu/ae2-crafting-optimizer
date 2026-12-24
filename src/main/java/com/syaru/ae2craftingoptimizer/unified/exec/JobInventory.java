package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.CountWatcher;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSets;

/**
 * A v3 job's CPU inventory ({@link BigCountTable} over {@link KeyIndex#GLOBAL} ids) as AE2's
 * {@link ICraftingInventory}, whose fuzzy lookup {@link InputResolver} reads to choose a slow-lane push's
 * inputs (substitutes, container items) as AE2's {@link CraftingCpuHelper#extractPatternInputs} does.
 * Amounts beyond a long are offered as {@link Long#MAX_VALUE}; an insertion puts taken inputs back, so it
 * is no supply ({@link BigCountTable#restoreLong}). Fuzzy templates are, as in AE2's list inventory,
 * every held key of the same primary key: an index from primary key to the keys held (a positive count),
 * in the order they came, kept by the table's {@link CountWatcher} (a key enters when its count turns
 * positive, leaves when it turns zero, all leave on clear), so a lookup never walks the table, however
 * many slots are empty.
 */
public final class JobInventory implements ICraftingInventory, CountWatcher {
    static final int ABSENT = -1;
    private static final int SEVERAL = -2;
    private final BigCountTable table;
    /** One dense id for the common case. Only simultaneous variants need an ordered set. */
    private final Object2IntOpenHashMap<Object> held = new Object2IntOpenHashMap<>();
    private final Object2ObjectOpenHashMap<Object, ObjectLinkedOpenHashSet<AEKey>> groups =
            new Object2ObjectOpenHashMap<>();
    /** Empty sets only. Returning reserved inputs must not allocate a new hash table for every key. */
    private final ObjectArrayList<ObjectLinkedOpenHashSet<AEKey>> free = new ObjectArrayList<>();

    public JobInventory(BigCountTable table) {
        this.table = table;
        held.defaultReturnValue(ABSENT);
        table.forEachNonZero(this::positive);
        table.watch(this);
    }

    @Override
    public void insert(AEKey what, long amount, Actionable mode) {
        if (amount > 0 && mode == Actionable.MODULATE) {
            table.restoreLong(KeyIndex.GLOBAL.idOf(what), amount);
        }
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode) {
        int id = KeyIndex.GLOBAL.lookup(what);
        long taken = id < 0 ? 0 : Math.min(table.getLongClamped(id), amount);
        if (taken <= 0) {
            return 0;
        }
        if (mode == Actionable.MODULATE) {
            table.subtractUpToLong(id, taken);
        }
        return taken;
    }

    /**
     * The held keys of {@code input}'s primary key, in the order they came; only that key's bucket is
     * read. This view is valid until the next edit. AE2 copies the templates before extraction.
     */
    @Override
    public Iterable<AEKey> findFuzzyTemplates(AEKey input) {
        int id = single(input);
        return id >= 0 ? ObjectSets.singleton(KeyIndex.GLOBAL.keyOf(id)) : alternatives(input, id);
    }

    /** Even when substitution is allowed, a sole candidate has no competing earlier variant. */
    int single(AEKey input) {
        return held.getInt(input.getPrimaryKey());
    }

    Iterable<AEKey> alternatives(AEKey input, int id) {
        return id == SEVERAL ? groups.get(input.getPrimaryKey()) : ObjectSets.emptySet();
    }

    @Override
    public void positive(int id) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        if (key == null) {
            return;
        }
        Object primary = key.getPrimaryKey();
        int previous = held.getInt(primary);
        if (previous == SEVERAL) {
            groups.get(primary).add(key);
        } else if (previous < 0) {
            held.put(primary, id);
        } else if (previous != id) {
            var group = free.isEmpty() ? new ObjectLinkedOpenHashSet<AEKey>(2) : free.pop();
            group.add(KeyIndex.GLOBAL.keyOf(previous));
            group.add(key);
            groups.put(primary, group);
            held.put(primary, SEVERAL);
        }
    }

    @Override
    public void zero(int id) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        if (key == null) {
            return;
        }
        Object primary = key.getPrimaryKey();
        int previous = held.getInt(primary);
        if (previous == id) {
            held.removeInt(primary);
        } else if (previous == SEVERAL) {
            retire(primary, key);
        }
    }

    private void retire(Object primary, AEKey key) {
        var group = groups.get(primary);
        if (group.remove(key) && group.size() == 1) {
            held.put(primary, KeyIndex.GLOBAL.lookup(group.first()));
            groups.remove(primary);
            group.clear();
            free.add(group);
        }
    }

    @Override
    public void cleared() {
        held.clear();
        groups.clear();
        free.clear();
    }

    /** How many primary keys have held keys (for tests: the index holds no empty slots). */
    int heldPrimaryKeys() {
        return held.size();
    }
}
