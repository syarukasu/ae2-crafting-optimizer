package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.integration.storage.SmallStock;
import com.syaru.ae2craftingoptimizer.integration.storage.SmallStockEndpoint;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "gripe._90.megacells.integration.appmek.item.RadioactiveCellInventory", remap = false)
public abstract class RadioactiveStockMixin implements SmallStockEndpoint {
    @Shadow private AEKey storedChemical;
    @Shadow private long chemAmount;

    @Unique private SmallStock aco$orderedtracker;

    @Unique
    private List<SmallStock.Row> aco$orderedrows() {
        if (storedChemical == null || chemAmount <= 0) return List.of();
        SmallStock.Row value = SmallStock.row(storedChemical, chemAmount);
        return value == null ? null : List.of(value);
    }

    @Override
    public SmallStock aco$orderedstock() {
        if (!com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage() || !com.syaru.ae2craftingoptimizer.integration.storage.OrderedStockOwners.knownSmallOwner(getClass())) return null;
          if (aco$orderedtracker == null) aco$orderedtracker = new SmallStock(this, this::aco$orderedrows);
          return aco$orderedtracker;
    }
}
