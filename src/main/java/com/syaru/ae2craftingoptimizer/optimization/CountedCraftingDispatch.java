package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.CountedProviderListAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingJobTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingLogicTransactionAccess;
import com.syaru.ae2craftingoptimizer.access.CraftingTaskProgressAccess;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingJobAccess;
import com.syaru.ae2craftingoptimizer.api.batch.CountedProcessingTransfers;
import com.syaru.ae2craftingoptimizer.api.batch.v2.BatchSourceReceiptStore;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import net.minecraft.world.level.Level;

/** Native AE2 accounting only; the original CPU grant is not enlarged. */
public final class CountedCraftingDispatch {
    public static final int NOT_HANDLED = -1;
    private CountedCraftingDispatch() {}

    public static int execute(Object logic, int grant, CraftingService service,
            IEnergyService energy, Level level, CraftingProviderAttempt attempt) {
        if (!CountedProcessingTransfers.enabled() || grant <= 1
                || !(logic instanceof CraftingLogicTransactionAccess access)) return NOT_HANDLED;
        if (logic instanceof BatchSourceReceiptStore receipts
                && (!receipts.aco$isBatchSourceReceiptLedgerHealthy()
                    || receipts.aco$hasAnyUnresolvedBatchSourceReceipt())) return 0;
        var rawJob = access.aco$getExecutingJob();
        if (rawJob instanceof ExactCraftingJobAccess exact && exact.aco$isExactJob()) return NOT_HANDLED;
        if (!(rawJob instanceof CraftingJobTransactionAccess job)) return NOT_HANDLED;
        var iterator = job.aco$getTasks().entrySet().iterator();
        boolean inspected = false;
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (!(entry.getValue() instanceof CraftingTaskProgressAccess progress)) return NOT_HANDLED;
            BigInteger remaining = progress.aco$getExactTaskProgress();
            if (remaining.signum() <= 0) continue;
            var continuation = attempt.route(service, entry.getKey());
            continuation.useCurrentRoute(service.getProviders(entry.getKey()));
            var route = continuation.source();
            if (route == Collections.<ICraftingProvider>emptyList()) continue;
            if (!(route instanceof CountedProviderListAccess topology)) return NOT_HANDLED;
            int count = topology.aco$countedProviderCount();
            if (count == 0) continue;
            if (count < 0 || grant <= count) return NOT_HANDLED;
            var providers = new ArrayList<CraftingProviderAttempt.Candidate>(count);
            // Only the selected counted route advances the live cycle. Preserve the original
            // complete rotation before any provider gets a callback.
            for (var candidate : continuation.candidates()) {
                providers.add(candidate);
            }
            inspected = true;
            int accepted = 0;
            for (int i = 0; i < providers.size() && accepted < grant && remaining.signum() > 0; i++) {
                int left = grant - accepted;
                int share = (int) (((long) left + providers.size() - i - 1) / (providers.size() - i));
                var candidate = providers.get(i);
                var result = CountedProcessingTransfers.transfer(entry.getKey(), remaining, share,
                        access.aco$getCraftingInventory(), job.aco$getWaitingFor(),
                        candidate.provider(), energy, level, candidate, continuation::rememberInputs);
                if (result == null) return accepted == 0 ? NOT_HANDLED : accepted;
                if (result.executions() == 0) {
                    candidate.blockCounted();
                    continue;
                }
                // Acceptance has occurred. Fail closed, never retry or fabricate outputs.
                for (var output : result.expectedOutputs().entrySet()) {
                    long amount = output.getValue().longValueExact();
                    job.aco$getWaitingFor().insert(output.getKey(), amount, Actionable.MODULATE);
                }
                remaining = remaining.subtract(BigInteger.valueOf(result.executions()));
                progress.aco$setExactTaskProgress(remaining);
                accepted = Math.addExact(accepted, result.executions());
                access.aco$getCraftingOwner().aco$markCraftingOwnerDirty();
            }
            if (accepted > 0) {
                if (remaining.signum() == 0) iterator.remove();
                return accepted;
            }
            continuation.blockCountedRoute();
            // #242: inspect the next task, not the same blocked task through native fallback.
        }
        return inspected ? 0 : NOT_HANDLED;
    }
}
