package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import net.pedroksl.advanced_ae.common.logic.ElapsedTimeTracker;

/** Commits a delivery that the selected provider has already accepted. */
public final class AdvancedAeSuccessfulDelivery {
    private AdvancedAeSuccessfulDelivery() {}

    @FunctionalInterface
    public interface RemainderWork {
        void add(ElapsedTimeTracker tracker, long amount, AEKeyType type);
    }

    public static void settle(IEnergyService energy, double power, KeyCounter outputs, KeyCounter remainders,
            ListCraftingInventory waiting, ElapsedTimeTracker tracker, RemainderWork remainderWork) {
        energy.extractAEPower(power, Actionable.MODULATE, PowerMultiplier.CONFIG);
        var output = KeyCounterEntryIterator.forCrafting(outputs);
        while (output.hasNext()) {
            var row = output.next();
            waiting.insert(row.getKey(), row.getLongValue(), Actionable.MODULATE);
        }
        var remainder = KeyCounterEntryIterator.forCrafting(remainders);
        while (remainder.hasNext()) {
            var row = remainder.next();
            waiting.insert(row.getKey(), row.getLongValue(), Actionable.MODULATE);
            remainderWork.add(tracker, row.getLongValue(), row.getKey().getType());
        }
    }
}
