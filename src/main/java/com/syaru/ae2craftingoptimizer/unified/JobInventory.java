package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.level.Level;

/**
 * A v3 job's CPU inventory ({@link BigCountTable} over {@link KeyIndex#GLOBAL} ids) as AE2's
 * {@link ICraftingInventory}, so AE2's own {@link CraftingCpuHelper#extractPatternInputs} picks a slow-lane
 * push's inputs (substitutes, container items) exactly as on an AE2 CPU. Amounts beyond a long are
 * offered as {@link Long#MAX_VALUE}. A dry run answers whether one push's inputs are there without
 * changing anything. Fuzzy templates are, as in AE2's list inventory, every held key of the same
 * primary key.
 */
public final class JobInventory implements ICraftingInventory {
    private final BigCountTable table;
    private final Object2LongOpenHashMap<AEKey> dryTaken = new Object2LongOpenHashMap<>();
    private final ObjectArrayList<AEKey> templates = new ObjectArrayList<>();
    private boolean dry;

    public JobInventory(BigCountTable table) {
        this.table = table;
    }

    /** Whether AE2 could extract one push of {@code details} now; nothing changes. */
    public boolean ready(IPatternDetails details, Level level) {
        dry = true;
        dryTaken.clear();
        try {
            return CraftingCpuHelper.extractPatternInputs(details, this, level, new KeyCounter(),
                    new KeyCounter()) != null;
        } finally {
            dry = false;
            dryTaken.clear();
        }
    }

    @Override
    public void insert(AEKey what, long amount, Actionable mode) {
        if (amount <= 0 || mode == Actionable.SIMULATE) {
            return;
        }
        if (dry) {
            dryTaken.addTo(what, -amount);
        } else {
            table.addLong(KeyIndex.GLOBAL.id(what), amount);
        }
    }

    @Override
    public long extract(AEKey what, long amount, Actionable mode) {
        int id = KeyIndex.GLOBAL.peek(what);
        long available = id < 0 ? 0 : table.getLongClamped(id) - (dry ? dryTaken.getLong(what) : 0);
        long taken = Math.min(available, amount);
        if (taken <= 0) {
            return 0;
        }
        if (mode == Actionable.MODULATE) {
            take(id, what, taken);
        }
        return taken;
    }

    private void take(int id, AEKey what, long amount) {
        if (dry) {
            dryTaken.addTo(what, amount);
        } else {
            table.subtractUpToLong(id, amount);
        }
    }

    @Override
    public Iterable<AEKey> findFuzzyTemplates(AEKey input) {
        templates.clear();
        Object primary = input.getPrimaryKey();
        table.forEachNonZero(id -> {
            AEKey held = KeyIndex.GLOBAL.key(id);
            if (held != null && primary.equals(held.getPrimaryKey())) {
                templates.add(held);
            }
        });
        return templates;
    }
}
