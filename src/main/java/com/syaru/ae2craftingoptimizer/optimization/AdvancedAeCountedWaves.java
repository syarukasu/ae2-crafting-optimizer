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
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import com.syaru.ae2craftingoptimizer.access.OrdinaryWaveEnergyAccess;
import com.syaru.ae2craftingoptimizer.access.OrdinaryWaveReceiver;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Replaces a prefix of complete native waves whose deliveries commute. */
public final class AdvancedAeCountedWaves {
    private AdvancedAeCountedWaves() {}

    public static BooleanSupplier jobGuard(NativeCraftingExecutionOwner owner, Object job, Set<?> listeners) {
        return () -> owner.aco$getExecutingJob() == job && listeners.isEmpty();
    }

    public static int execute(Map<IPatternDetails, Object> tasks, int grant, CraftingService service,
            IEnergyService energy, ListCraftingInventory source, ListCraftingInventory waiting,
            BooleanSupplier stillOwnsJob, Runnable markDirty) {
        if (!(energy instanceof OrdinaryWaveEnergyAccess power) || !plainStock(source) || !plainStock(waiting)
                || power.aco$ordinaryWaveEnergyLimit(1, 2) < 2) {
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
                var nextProgram = reservation.program();
                if (nextProgram == null) return -1;
                if (program == null) program = nextProgram;
                else if (!sameProgram(program, nextProgram)) return -1;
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
            var count = new OrdinaryWavePlanner.Task(remaining, lap.size());
            active.add(new ActiveTask(pattern, progress, count));
            schedule.add(count);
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
        if (window == null) return -1;
        return commit(new StagedWindow(window, active, receivers, inputUnits, outputUnits, energyPerWave),
                tasks, source, waiting, energy, power, stillOwnsJob, markDirty);
    }

    static int commit(StagedWindow staged, Map<IPatternDetails, Object> tasks, ICraftingInventory source,
            ICraftingInventory waiting, IEnergyService energy, OrdinaryWaveEnergyAccess power,
            BooleanSupplier stillOwnsJob, Runnable markDirty) {
        if (!stillOwnsJob.getAsBoolean() || !allCurrent(staged.receivers())) return -1;
        int waves = staged.window().waves();
        var debited = new LinkedHashMap<AEKey, Long>();
        boolean reserved = false;
        try {
            for (var row : staged.inputUnits().entrySet()) {
                long requested = row.getValue() * waves;
                long actual = source.extract(row.getKey(), requested, Actionable.MODULATE);
                if (actual > 0) debited.put(row.getKey(), actual);
                if (actual != requested) return -1;
            }
            reserved = stillOwnsJob.getAsBoolean() && allCurrent(staged.receivers())
                    && power.aco$ordinaryWaveEnergyLimit(staged.energyPerWave(), waves) == waves;
            if (!reserved) return -1;
        } finally {
            if (!reserved) refund(source, debited);
        }

        // All mutations below are owned and staged. Every skipped lap consumes one full
        // revolution, so the existing cursor remains correct for the next native tail.
        for (var receiver : staged.receivers()) receiver.commit(waves);
        try {
            long expected = staged.energyPerWave() * waves;
            if (energy.extractAEPower(expected, Actionable.MODULATE, PowerMultiplier.CONFIG) != expected) {
                throw new IllegalStateException("Certified wave power changed after acceptance");
            }
        } finally {
            for (var row : staged.outputUnits().entrySet()) {
                waiting.insert(row.getKey(), row.getValue() * waves, Actionable.MODULATE);
            }
            for (var task : staged.active()) {
                var count = task.count();
                BigInteger remaining = count.remaining()
                        .subtract(BigInteger.valueOf((long) count.deliveriesPerWave() * waves));
                task.progress().aco$setExactTaskProgress(remaining);
                if (remaining.signum() == 0) tasks.remove(task.pattern());
            }
            markDirty.run();
        }
        return staged.window().executions();
    }

    private static boolean sameProgram(GtReceiverProgram first, GtReceiverProgram next) {
        if (first == next) return true;
        if (first.size() != next.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            if (first.key(i) != next.key(i) || first.units(i) != next.units(i)) return false;
        }
        return true;
    }

    private static boolean allCurrent(List<OrdinaryWaveReceiver.Reservation> receivers) {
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

    record ActiveTask(IPatternDetails pattern, CraftingTaskProgressAccess progress, OrdinaryWavePlanner.Task count) {}

    record StagedWindow(OrdinaryWavePlanner.Window window, List<ActiveTask> active,
            List<OrdinaryWaveReceiver.Reservation> receivers, Map<AEKey, Long> inputUnits,
            Map<AEKey, Long> outputUnits, long energyPerWave) {}
}
