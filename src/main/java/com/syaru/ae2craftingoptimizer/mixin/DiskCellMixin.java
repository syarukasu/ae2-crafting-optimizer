package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.integration.storage.SmallStock;
import com.syaru.ae2craftingoptimizer.integration.storage.SmallStockEndpoint;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets = "io.github.projectet.ae2things.storage.DISKCellInventory", remap = false)
public abstract class DiskCellMixin implements SmallStockEndpoint {
    @Shadow(remap = false) private Object2LongMap<AEKey> storedAmounts;
    @Unique private SmallStock aco$orderedtracker;

    @Override public SmallStock aco$orderedstock() {
        if (!com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || !com.syaru.ae2craftingoptimizer.integration.storage.OrderedStockOwners.knownSmallOwner(getClass())) return null;
          if (aco$orderedtracker == null) aco$orderedtracker = new SmallStock(this, this::aco$orderedrows);
          return aco$orderedtracker;
    }
    @Unique private List<SmallStock.Row> aco$orderedrows() {
        if (storedAmounts == null
                || storedAmounts.getClass() != it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap.class
                || storedAmounts.size() > 8) return null;
        var rows = new java.util.ArrayList<SmallStock.Row>(storedAmounts.size());
        for (var entry : storedAmounts.object2LongEntrySet()) {
            SmallStock.Row value = SmallStock.row(entry.getKey(), entry.getLongValue());
            if (value == null) return null;
            rows.add(value);
        }
        return rows;
    }
}
