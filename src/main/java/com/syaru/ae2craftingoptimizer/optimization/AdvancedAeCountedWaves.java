package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.CountedProviderListAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingTaskProgressAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.access.OrdinaryWaveEnergyAccess;
import com.syaru.ae2craftingoptimizer.access.OrdinaryWaveReceiver;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Replaces a prefix of complete native waves whose deliveries commute. */
public final class AdvancedAeCountedWaves {
    private AdvancedAeCountedWaves() {}

    public static int execute(Map<IPatternDetails, Object> tasks, int grant, CraftingService service,
            IEnergyService energy, ListCraftingInventory source, ListCraftingInventory waiting,
            BooleanSupplier stillOwnsJob, Runnable markDirty) {
        if (!(energy instanceof OrdinaryWaveEnergyAccess power) || !plainStock(source) || !plainStock(waiting)) {
            return -1;
        }
        var active = new ArrayList<ActiveTask>();
        var schedule = new ArrayList<OrdinaryWavePlanner.Task>();
        var receivers = new ArrayList<OrdinaryWaveReceiver.Reservation>();
        var identities = Collections.newSetFromMap(new IdentityHashMap<>());
        var inputUnits = new LinkedHashMap<AEKey, Long>();
        var outputUnits = new LinkedHashMap<AEKey, Long>();
        long energyPerWave = 0;
        long limit = grant / 2;
        int width = 0;
        for (var entry : tasks.entrySet()) {
            var pattern = entry.getKey();
            if (!(entry.getValue() instanceof CraftingTaskProgressAccess progress)
                    || !(service.getProviders(pattern) instanceof CountedProviderListAccess route)) return -1;
            var remaining = progress.aco$getExactTaskProgress();
            if (remaining.signum() <= 0) return -1;
            var lap = route.aco$certifiedProviderLap();
            if (lap == null || lap.isEmpty() || lap.size() > grant / 2 - width) return -1;
            width += lap.size();
            GtReceiverProgram program = null;
            for (var provider : lap) {
                if (!(provider instanceof OrdinaryWaveReceiver receiver)) return -1;
                var reservation = receiver.aco$prepareOrdinaryWaves(pattern);
                if (reservation == null || !identities.add(reservation.identity())) return -1;
                if (program == null) program = reservation.program();
                receivers.add(reservation);
                limit = Math.min(limit, reservation.capacity());
            }
            try {
                for (int i = 0; i < program.size(); i++) {
                    var key = program.key(i);
                    long units = program.units(i);
                    int perOperation = key.getAmountPerOperation();
                    if (perOperation <= 0 || units % perOperation != 0) return -1;
                    inputUnits.merge(key, Math.multiplyExact(units, lap.size()), Math::addExact);
                    energyPerWave = Math.addExact(energyPerWave,
                            Math.multiplyExact(units / perOperation, lap.size()));
                }
                var outputs = new KeyCounter();
                for (var output : pattern.getOutputs()) {
                    AEKey key = output.what();
                    if (output.amount() <= 0 || !(key instanceof AEItemKey || key instanceof AEFluidKey)) return -1;
                    outputs.add(key, output.amount());
                }
                for (var row : outputs) {
                    if (row.getLongValue() <= 0) return -1;
                    outputUnits.merge(row.getKey(), Math.multiplyExact(row.getLongValue(), lap.size()), Math::addExact);
                }
            } catch (ArithmeticException nativeBoundary) {
                return -1;
            }
            active.add(new ActiveTask(pattern, progress));
            schedule.add(new OrdinaryWavePlanner.Task(remaining, lap.size()));
        }
        for (var row : inputUnits.entrySet()) {
            limit = Math.min(limit, source.list.get(row.getKey()) / row.getValue());
        }
        for (var row : outputUnits.entrySet()) {
            long pending = waiting.list.get(row.getKey());
            if (pending < 0) return -1;
            limit = Math.min(limit, (Long.MAX_VALUE - pending) / row.getValue());
        }
        limit = power.aco$ordinaryWaveEnergyLimit(energyPerWave, limit);
        var window = OrdinaryWavePlanner.plan(schedule, grant, limit);
        if (window == null || !stillOwnsJob.getAsBoolean() || !allCurrent(receivers)) return -1;

        int waves = window.waves();
        var debited = new LinkedHashMap<AEKey, Long>();
        for (var row : inputUnits.entrySet()) {
            long requested = row.getValue() * waves;
            long actual = source.extract(row.getKey(), requested, Actionable.MODULATE);
            if (actual > 0) debited.put(row.getKey(), actual);
            if (actual != requested) {
                refund(source, debited);
                return -1;
            }
        }
        if (!stillOwnsJob.getAsBoolean() || !allCurrent(receivers)
                || power.aco$ordinaryWaveEnergyLimit(energyPerWave, waves) != waves) {
            refund(source, debited);
            return -1;
        }

        // All mutations below are owned and staged. Every skipped lap consumes one full
        // revolution, so the existing cursor remains correct for the next native tail.
        for (var receiver : receivers) receiver.commit(waves);
        try {
            long expected = energyPerWave * waves;
            if (energy.extractAEPower(expected, Actionable.MODULATE, PowerMultiplier.CONFIG) != expected) {
                throw new IllegalStateException("Certified wave power changed after acceptance");
            }
        } finally {
            for (var row : outputUnits.entrySet()) {
                waiting.insert(row.getKey(), row.getValue() * waves, Actionable.MODULATE);
            }
            for (int i = 0; i < active.size(); i++) {
                var task = active.get(i);
                var count = schedule.get(i);
                BigInteger remaining = count.remaining()
                        .subtract(BigInteger.valueOf((long) count.deliveriesPerWave() * waves));
                task.progress().aco$setExactTaskProgress(remaining);
                if (remaining.signum() == 0) tasks.remove(task.pattern());
            }
            markDirty.run();
        }
        return window.executions();
    }

    private static boolean allCurrent(ArrayList<OrdinaryWaveReceiver.Reservation> receivers) {
        for (var receiver : receivers) if (!receiver.isCurrent()) return false;
        return true;
    }

    private static boolean plainStock(ListCraftingInventory inventory) {
        return inventory.getClass() == ListCraftingInventory.class
                && (!(inventory instanceof ExactCraftingInventoryAccess exact) || !exact.aco$hasExactCounts());
    }

    private static void refund(ICraftingInventory source, Map<AEKey, Long> debited) {
        debited.forEach((key, amount) -> source.insert(key, amount, Actionable.MODULATE));
    }

    private record ActiveTask(IPatternDetails pattern, CraftingTaskProgressAccess progress) {}
}
