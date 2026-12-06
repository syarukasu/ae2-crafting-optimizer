package com.syaru.ae2craftingoptimizer.api.batch;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AEProcessingPattern;
import net.minecraft.world.level.Level;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.optimization.CountedInputPreview;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import com.syaru.ae2craftingoptimizer.optimization.CraftingProviderAttempt;
import com.syaru.ae2craftingoptimizer.optimization.GTCountedInputPush;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.Map;

/** Synchronous counted transfer. The caller retains exact order and CPU job accounting. */
public final class CountedProcessingTransfers {
    private static final Result EMPTY = new Result(0, Map.of());

    private CountedProcessingTransfers() {}

    public static int apiVersion() { return 1; }

    public static boolean enabled() {
        return ACOConfig.enableCountedProcessingTransfers();
    }

    /**
     * Null declines BEFORE extraction; zero is a supported but currently blocked route.
     * After provider acceptance no failure is caught, refunded or retried by this API.
     */
    public static Result transfer(IPatternDetails pattern, long remaining, int logicalBudget,
            ICraftingInventory source, ICraftingInventory waiting,
            ICraftingProvider provider, IEnergyService energy) {
        return transfer(pattern, BigInteger.valueOf(remaining), logicalBudget, source, waiting,
                provider, energy, null);
    }

    /** The order stays exact; only this CPU grant and native delivery use bounded quantities. */
    public static Result transfer(IPatternDetails pattern, BigInteger remaining, int logicalBudget,
            ICraftingInventory source, ICraftingInventory waiting,
            ICraftingProvider provider, IEnergyService energy, Level level) {
        return transfer(pattern, remaining, logicalBudget, source, waiting, provider, energy, level,
                null, null);
    }

    /** Internal CPU continuation for a declined counted offer with prepared single inputs. */
    public static Result transfer(IPatternDetails pattern, BigInteger remaining, int logicalBudget,
            ICraftingInventory source, ICraftingInventory waiting, ICraftingProvider provider,
            IEnergyService energy, Level level, CraftingProviderAttempt.Candidate admission,
            CraftingProviderAttempt.Route continuation) {
        return transfer(pattern, remaining, logicalBudget, source, waiting, provider, energy, level,
                admission, continuation, false);
    }

    public static Result transferOrdinaryWaves(IPatternDetails pattern, BigInteger remaining, int logicalBudget,
            ICraftingInventory source, ICraftingInventory waiting, ICraftingProvider provider,
            IEnergyService energy, Level level) {
        return transfer(pattern, remaining, logicalBudget, source, waiting, provider, energy, level,
                null, null, true);
    }

    private static Result transfer(IPatternDetails pattern, BigInteger remaining, int logicalBudget,
            ICraftingInventory source, ICraftingInventory waiting, ICraftingProvider provider,
            IEnergyService energy, Level level, CraftingProviderAttempt.Candidate admission,
            CraftingProviderAttempt.Route continuation, boolean ordinaryWaves) {
        if (!enabled() || pattern == null
                || !(provider instanceof CountedPatternBatchTarget target)) return null;
        if (ordinaryWaves && !target.aco$canCombineOrdinaryDelivery(pattern)) return null;
        if (logicalBudget <= 0 || remaining.signum() <= 0
                || (admission == null ? provider.isBusy() : admission.isBusy())) return EMPTY;
        boolean supported = target.aco$supportsCountedPattern(pattern);
        if (!supported && target.aco$extractsUnsupportedInputsNatively()) return null;
        boolean nativePreview = pattern.getClass() == AEProcessingPattern.class
                && source.getClass() == ListCraftingInventory.class
                && (!(source instanceof ExactCraftingInventoryAccess access) || !access.aco$hasExactCounts());
        if (ordinaryWaves && !nativePreview) return null;
        if (!supported && !nativePreview) return null;
        var observations = continuation != null && !nativePreview
                ? continuation.inputObservations(pattern, level) : null;
        var inputs = observations == null ? pattern.getInputs() : observations.inputs();
        if (inputs.length == 0 || (observations != null && observations.hasSharedInputs())) return null;
        long offered = remaining.bitLength() > 31 ? logicalBudget : Math.min(logicalBudget, remaining.longValue());
        var memo = nativePreview && continuation == null
                && pattern instanceof CountedNativeContracts.NativeRecipeMemoAccess nativeRecipe
                        ? nativeRecipe.aco$getCountedRecipeMemo() : null;
        Map<AEKey, BigInteger> nativeRequirements = null;
        if (nativePreview) {
            if (continuation != null) nativeRequirements = continuation.processingRequirements(inputs);
            else if (memo != null) nativeRequirements = memo.requirements(inputs);
            else nativeRequirements = CountedNativeContracts.processingRequirements(inputs);
        }
        if (ordinaryWaves && nativeRequirements == null) return null;
        var exact = nativeRequirements == null ? null : previewNativeInputs(nativeRequirements, source, offered, supported);
        if (exact == NativePreview.BLOCKED) return EMPTY;
        if (!supported) return null;
        // Item counter creation can invoke Forge durability hooks. Only pure fluid declarations
        // can bypass the temporary counters before the provider boundary.
        var fixedInputs = exact != null && CraftingMaterialFlowOwnership.orderedItemMutationConfirmed()
                && CraftingMaterialFlowOwnership.orderedFluidKeyConfirmed() && exact.hasOnlyPlainFluids() ? exact : null;
        Map<AEKey, BigInteger> required;
        KeyCounter[] perSlot;
        var singleOutputs = new KeyCounter();
        KeyCounter singleContainers = null;
        if (exact != null) {
            offered = exact.limit();
            required = exact.required();
            perSlot = fixedInputs == null ? exact.slots() : null;
        } else {
            for (var input : inputs) {
                var alternatives = observations == null ? input.getPossibleInputs() : observations.possibleInputs(input);
                long multiplier = observations == null ? input.getMultiplier() : observations.multiplier(input);
                if (alternatives.length == 0 || multiplier <= 0) return null;
                for (var alternative : alternatives) {
                    if (alternative == null || alternative.amount() <= 0
                            || (observations == null ? input.getRemainingKey(alternative.what())
                                    : observations.remainder(input, alternative.what())) != null
                            || alternative.amount() > Long.MAX_VALUE / multiplier) return null;
                }
            }
            singleContainers = new KeyCounter();
            var preview = new CountedInputPreview(source);
            perSlot = observations == null
                    ? CraftingCpuHelper.extractPatternInputs(pattern, preview, level, singleOutputs, singleContainers)
                    : observations.extract(preview, singleOutputs, singleContainers, false);
            if (perSlot == null) return EMPTY;
            if (!singleContainers.isEmpty()) return decline(continuation, perSlot, singleOutputs, singleContainers);
            required = new LinkedHashMap<>();
            for (var slot : perSlot) {
                for (var input : slot) {
                    if (input.getLongValue() < 0) return null;
                    if (input.getLongValue() > 0)
                        required.merge(input.getKey(), BigInteger.valueOf(input.getLongValue()), BigInteger::add);
                }
            }
            if (required.isEmpty()) return decline(continuation, perSlot, singleOutputs, singleContainers);
        }
        var declaredOutputs = observations == null ? pattern.getOutputs() : null;
        Map<AEKey, BigInteger> produced;
        if (observations != null) {
            produced = observations.countedOutputs();
        } else if (exact != null && continuation != null) {
            produced = continuation.processingOutputTotals(declaredOutputs);
        } else if (exact != null && memo != null) {
            produced = memo.outputs(declaredOutputs);
        } else {
            produced = CountedNativeContracts.countedOutputs(declaredOutputs);
        }
        if (produced == null) {
            return exact == null ? decline(continuation, perSlot, singleOutputs, singleContainers) : null;
        }
        if (exact != null && (continuation != null || !canSkipScratchOutputWrites(declaredOutputs))) {
            for (var output : declaredOutputs) singleOutputs.add(output.what(), output.amount());
        }
        if (produced.isEmpty()) return decline(continuation, perSlot, fixedInputs, singleOutputs, singleContainers);
        if (exact == null) {
            for (var entry : required.entrySet()) {
                long available = source.extract(entry.getKey(), Long.MAX_VALUE, Actionable.SIMULATE);
                if (available < 0) throw new IllegalStateException("negative native CPU stock");
                offered = bounded(offered, available, entry.getValue());
            }
        }
        for (var entry : produced.entrySet()) {
            long pending = waiting.extract(entry.getKey(), Long.MAX_VALUE, Actionable.SIMULATE);
            if (pending < 0) throw new IllegalStateException("negative native waiting count");
            offered = bounded(offered, Long.MAX_VALUE - pending, entry.getValue());
        }
        var requiredView = exact == null ? Collections.unmodifiableMap(required) : required;
        long initialOffer = offered;
        long targetLimit = admission == null ? target.aco$countedExecutionLimit(pattern, requiredView, initialOffer)
                : admission.observeMachine(() -> target.aco$countedExecutionLimit(pattern, requiredView, initialOffer));
        if (targetLimit == -1) {
            return decline(continuation, perSlot, fixedInputs, singleOutputs, singleContainers);
        }
        if (targetLimit < 0 || targetLimit > offered) throw new IllegalStateException("invalid counted target limit");
        offered = targetLimit;
        if (offered == 0) return EMPTY;
        var payload = fixedInputs == null ? scale(perSlot, offered) : null;
        double power = patternPower(fixedInputs, payload, offered);
        if (!Double.isFinite(power) || power <= 0) {
            return decline(continuation, perSlot, fixedInputs, singleOutputs, singleContainers);
        }
        double availablePower = energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG);
        if (Double.isNaN(availablePower) || availablePower < 0) return EMPTY;
        if (availablePower < power - 0.01) {
            double perExecution = patternPower(fixedInputs, perSlot, 1);
            if (!Double.isFinite(perExecution) || perExecution <= 0) {
                return decline(continuation, perSlot, fixedInputs, singleOutputs, singleContainers);
            }
            long powered = (long) Math.floor(Math.max(0, availablePower) / perExecution);
            offered = Math.min(offered, powered);
            if (offered <= 0) return EMPTY;
            if (fixedInputs == null) payload = scale(perSlot, offered);
            power = patternPower(fixedInputs, payload, offered);
            double simulated = energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG);
            if (Double.isNaN(simulated) || simulated < 0) return EMPTY;
            if (simulated < power - 0.01) {
                if (offered <= 1) return EMPTY;
                offered--;
                if (fixedInputs == null) payload = scale(perSlot, offered);
                power = patternPower(fixedInputs, payload, offered);
                if (!(energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG) >= power - 0.01)) return EMPTY;
            }
        }
        // Resolve the bounded waiting-for deltas before extracting or calling the provider.
        // The public result still carries exact values for existing external owners.
        Map<AEKey, BigInteger> outputs = produced.size() == 1 ? null : new LinkedHashMap<>();
        for (var entry : produced.entrySet()) {
            var perExecution = entry.getValue();
            if (perExecution.bitLength() > 63 || perExecution.longValue() > Long.MAX_VALUE / offered) {
                // The live admission probes have run. Stop this counted offer without
                // faulting an uncommitted CPU or retrying the offer through another route.
                return EMPTY;
            }
            var amount = BigInteger.valueOf(perExecution.longValue() * offered);
            if (outputs == null) outputs = Map.of(entry.getKey(), amount);
            else outputs.put(entry.getKey(), amount);
        }
        var result = new Result(Math.toIntExact(offered), outputs);
        if (continuation != null) continuation.invalidateInputSelection();
        var extracted = extract(source, fixedInputs, payload, offered);
        if (extracted == null) return EMPTY;
        // #242: new admission callbacks cannot strand inputs before provider acceptance.
        boolean stillValid = true;
        try {
            for (int i = 0; i < extracted.length; i++) {
                for (var entry : extracted[i]) {
                    if (inputs[i].getRemainingKey(entry.getKey()) != null
                            || (level != null && !inputs[i].isValid(entry.getKey(), level))) {
                        stillValid = false;
                    }
                }
            }
            stillValid &= !provider.isBusy()
                    && target.aco$countedExecutionLimit(pattern, requiredView, offered) >= offered
                    && energy.extractAEPower(power, Actionable.SIMULATE, PowerMultiplier.CONFIG) >= power - 0.01
                    && (!ordinaryWaves || target.aco$canCombineOrdinaryDelivery(pattern));
        } catch (RuntimeException | LinkageError failure) {
            CraftingCpuHelper.reinjectPatternInputs(source, extracted);
            throw failure;
        }
        if (!stillValid) {
            CraftingCpuHelper.reinjectPatternInputs(source, extracted);
            return EMPTY;
        }
        // Issue #161: the real provider still performs formed/active/pattern/input acceptance.
        if (!GTCountedInputPush.pushNewExtraction(provider, pattern, extracted)) {
            CraftingCpuHelper.reinjectPatternInputs(source, extracted);
            return EMPTY;
        }
        // Same native ordering: acceptance, then actual ME power. No fallback after this point.
        energy.extractAEPower(power, Actionable.MODULATE, PowerMultiplier.CONFIG);
        return result;
    }

    private static Result decline(CraftingProviderAttempt.Route continuation, KeyCounter[] inputs,
            KeyCounter outputs, KeyCounter containers) {
        return decline(continuation, inputs, null, outputs, containers);
    }

    private static boolean canSkipScratchOutputWrites(GenericStack[] outputs) {
        for (var output : outputs) {
            if (!(output.what() instanceof AEFluidKey fluid) || fluid.hasTag()) return false;
        }
        return CraftingMaterialFlowOwnership.orderedItemMutationConfirmed()
                && CraftingMaterialFlowOwnership.orderedFluidKeyConfirmed();
    }

    private static Result decline(CraftingProviderAttempt.Route continuation, KeyCounter[] inputs, NativePreview fixed,
            KeyCounter outputs, KeyCounter containers) {
        if (continuation != null) continuation.rememberInputs(fixed == null ? inputs : fixed.slots(), outputs, containers);
        return null;
    }

    private static NativePreview previewNativeInputs(Map<AEKey, BigInteger> required, ICraftingInventory source,
            long offered, boolean buildPayload) {
        for (var entry : required.entrySet()) {
            long available = source.extract(entry.getKey(), Long.MAX_VALUE, Actionable.SIMULATE);
            if (available < 0) throw new IllegalStateException("negative native CPU stock");
            offered = Math.min(offered, available / entry.getValue().longValueExact());
            if (offered == 0) return NativePreview.BLOCKED;
        }
        // A native-only route uses the stock proof to skip blocked work, never a second payload.
        if (!buildPayload) return null;
        return new NativePreview(required, offered);
    }

    private record NativePreview(Map<AEKey, BigInteger> required, long limit) {
        private static final NativePreview BLOCKED = new NativePreview(Map.of(), 0);

        private boolean hasOnlyPlainFluids() {
            for (var key : required.keySet()) {
                if (!(key instanceof AEFluidKey fluid) || fluid.hasTag()) return false;
            }
            return true;
        }

        private KeyCounter[] slots() {
            var slots = new KeyCounter[required.size()];
            int slot = 0;
            for (var entry : required.entrySet()) {
                var counter = new KeyCounter();
                counter.add(entry.getKey(), entry.getValue().longValueExact());
                slots[slot++] = counter;
            }
            return slots;
        }
    }

    private static double patternPower(NativePreview fixed, KeyCounter[] slots, long count) {
        if (fixed == null) return CraftingCpuHelper.calculatePatternPower(slots);
        double power = 0;
        for (var input : fixed.required().entrySet()) {
            long amount = Math.multiplyExact(input.getValue().longValueExact(), count);
            power += (double) amount / input.getKey().getAmountPerOperation();
        }
        return power;
    }

    private static KeyCounter[] extract(ICraftingInventory source, NativePreview fixed, KeyCounter[] payload, long count) {
        var extracted = new KeyCounter[fixed == null ? payload.length : fixed.required().size()];
        if (fixed != null) {
            int slot = 0;
            for (var input : fixed.required().entrySet()) {
                var counter = new KeyCounter();
                extracted[slot++] = counter;
                long amount = Math.multiplyExact(input.getValue().longValueExact(), count);
                if (!extractEntry(source, counter, input.getKey(), amount)) {
                    CraftingCpuHelper.reinjectPatternInputs(source, extracted);
                    return null;
                }
            }
        } else {
            for (int slot = 0; slot < payload.length; slot++) {
                var counter = new KeyCounter();
                extracted[slot] = counter;
                for (var input : payload[slot]) {
                    if (!extractEntry(source, counter, input.getKey(), input.getLongValue())) {
                        CraftingCpuHelper.reinjectPatternInputs(source, extracted);
                        return null;
                    }
                }
            }
        }
        return extracted;
    }

    private static boolean extractEntry(ICraftingInventory source, KeyCounter slot, AEKey key, long requested) {
        long actual = source.extract(key, requested, Actionable.MODULATE);
        if (actual < 0 || actual > requested) throw new IllegalStateException("invalid native extraction");
        slot.add(key, actual);
        return actual == requested;
    }

    private static long bounded(long offered, long available, BigInteger perExecution) {
        // These are positive totals, but duplicate declarations can exceed a long.
        // Keep the declared value exact and only bound how much this native offer can move.
        return perExecution.bitLength() > 63 ? 0 : Math.min(offered, available / perExecution.longValue());
    }

    private static KeyCounter[] scale(KeyCounter[] inputs, long count) {
        var result = new KeyCounter[inputs.length];
        for (int i = 0; i < inputs.length; i++) {
            result[i] = new KeyCounter();
            for (var entry : inputs[i]) {
                result[i].add(entry.getKey(), Math.multiplyExact(entry.getLongValue(), count));
            }
        }
        return result;
    }

    public record Result(int executions, Map<AEKey, BigInteger> expectedOutputs) {
        public Result {
            if (executions < 0) throw new IllegalArgumentException("negative counted execution");
            expectedOutputs = Map.copyOf(expectedOutputs);
        }
    }
}
