package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetails.IInput;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.world.level.Level;

/** Input observations for one uncommitted CPU task, retained across a batch decline. */
public final class CraftingInputObservations {
    private static final ThreadLocal<Extraction> ACTIVE = new ThreadLocal<>();
    private static final AtomicInteger ACTIVE_THREADS = new AtomicInteger();
    private final IPatternDetails pattern;
    private final Level level;
    private final Map<IInput, Slot> slots = new IdentityHashMap<>();
    private IInput[] inputs;
    private GenericStack[] outputs;
    private Map<AEKey, BigInteger> countedOutputs;
    private Boolean sharedInputs;
    private CallbackFailure failure;

    CraftingInputObservations(IPatternDetails pattern, Level level) {
        this.pattern = pattern;
        this.level = level;
    }

    public IInput[] inputs() {
        if (inputs == null) inputs = observe(Access.INPUTS, null, null, () -> pattern.getInputs().clone());
        return inputs;
    }

    public boolean hasSharedInputs() {
        if (sharedInputs == null) {
            var declared = inputs();
            sharedInputs = false;
            if (declared.length < 2) return false;
            var unique = new IdentityHashMap<IInput, Boolean>();
            for (var input : declared) {
                if (unique.put(input, Boolean.TRUE) != null) {
                    sharedInputs = true;
                    break;
                }
            }
        }
        return sharedInputs;
    }

    public GenericStack[] outputs() {
        if (outputs == null) outputs = observe(Access.OUTPUTS, null, null, () -> pattern.getOutputs().clone());
        return outputs;
    }

    public Map<AEKey, BigInteger> countedOutputs() {
        if (countedOutputs == null) countedOutputs = CountedNativeContracts.countedOutputs(outputs());
        return countedOutputs;
    }

    public GenericStack[] possibleInputs(IInput input) {
        var slot = slot(input);
        if (slot.possible == null) {
            slot.possible = observe(Access.POSSIBLE, input, null, () -> input.getPossibleInputs().clone());
        }
        return slot.possible;
    }

    public long multiplier(IInput input) {
        var slot = slot(input);
        if (slot.multiplier == null) slot.multiplier = observe(Access.MULTIPLIER, input, null, input::getMultiplier);
        return slot.multiplier;
    }

    public boolean valid(IInput input, AEKey key) {
        return slot(input).valid.computeIfAbsent(key,
                candidate -> observe(Access.VALID, input, candidate, () -> input.isValid(candidate, level)));
    }

    public AEKey remainder(IInput input, AEKey key) {
        var remainders = slot(input).remainders;
        if (!remainders.containsKey(key)) {
            remainders.put(key, observe(Access.REMAINDER, input, key, () -> input.getRemainingKey(key)));
        }
        return remainders.get(key);
    }

    private <T> T observe(Access access, IInput input, AEKey key, Supplier<T> callback) {
        try {
            return callback.get();
        } catch (RuntimeException | LinkageError thrown) {
            failure = new CallbackFailure(access, input, key, thrown);
            throw thrown;
        }
    }

    private void rethrow(Access access, IInput input, AEKey key) {
        if (failure == null || failure.access != access || failure.input != input
                || !Objects.equals(failure.key, key)) return;
        if (failure.cause instanceof RuntimeException thrown) throw thrown;
        throw (LinkageError) failure.cause;
    }

    /** Use the original helper and pattern object. Its redirects bind to this extraction only. */
    public KeyCounter[] extract(ICraftingInventory inventory, KeyCounter expected, KeyCounter containers,
            boolean resume) {
        var previous = ACTIVE.get();
        boolean outermost = previous == null;
        if (outermost) ACTIVE_THREADS.incrementAndGet();
        try {
            ACTIVE.set(new Extraction(this, inventory, expected, resume));
            return CraftingCpuHelper.extractPatternInputs(pattern, inventory, level, expected, containers);
        } finally {
            if (outermost) {
                ACTIVE.remove();
                ACTIVE_THREADS.decrementAndGet();
            } else {
                ACTIVE.set(previous);
            }
        }
    }

    public static Extraction current(IPatternDetails pattern, ICraftingInventory inventory, KeyCounter expected) {
        // Every ordinary slot reads this boundary. A transactional scope only pays
        // for publication on its outermost entry and exit.
        if (ACTIVE_THREADS.get() == 0) return null;
        var context = ACTIVE.get();
        return context != null && context.observations.pattern == pattern && context.inventory == inventory
                && context.expected == expected ? context : null;
    }

    private Slot slot(IInput input) {
        return slots.computeIfAbsent(input, ignored -> new Slot());
    }

    private enum Access { INPUTS, OUTPUTS, POSSIBLE, MULTIPLIER, VALID, REMAINDER }

    private record CallbackFailure(Access access, IInput input, AEKey key, Throwable cause) {}

    private static final class Slot {
        private GenericStack[] possible;
        private Long multiplier;
        private final Map<AEKey, Boolean> valid = new HashMap<>();
        private final Map<AEKey, AEKey> remainders = new HashMap<>();
    }

    public record Extraction(CraftingInputObservations observations, ICraftingInventory inventory,
            KeyCounter expected, boolean resume) {
        public IInput[] inputs() {
            if (!resume) return observations.inputs();
            observations.rethrow(Access.INPUTS, null, null);
            var value = observations.inputs;
            observations.inputs = null;
            return value == null ? observations.pattern.getInputs() : value;
        }

        public GenericStack[] outputs() {
            if (!resume) return observations.outputs();
            observations.rethrow(Access.OUTPUTS, null, null);
            var value = observations.outputs;
            observations.outputs = null;
            return value == null ? observations.pattern.getOutputs() : value;
        }

        public GenericStack[] possibleInputs(IInput input) {
            if (!resume) return observations.possibleInputs(input);
            observations.rethrow(Access.POSSIBLE, input, null);
            var slot = observations.slots.get(input);
            if (slot == null || slot.possible == null) return input.getPossibleInputs();
            var value = slot.possible;
            slot.possible = null;
            return value;
        }

        public long multiplier(IInput input) {
            if (!resume) return observations.multiplier(input);
            observations.rethrow(Access.MULTIPLIER, input, null);
            var slot = observations.slots.get(input);
            if (slot == null || slot.multiplier == null) return input.getMultiplier();
            long value = slot.multiplier;
            slot.multiplier = null;
            return value;
        }

        public boolean valid(IInput input, AEKey key) {
            if (!resume) return observations.valid(input, key);
            observations.rethrow(Access.VALID, input, key);
            var slot = observations.slots.get(input);
            return consume(slot == null ? null : slot.valid, key, () -> input.isValid(key, observations.level));
        }

        public AEKey remainder(IInput input, AEKey key) {
            if (!resume) return observations.remainder(input, key);
            observations.rethrow(Access.REMAINDER, input, key);
            var slot = observations.slots.get(input);
            return consume(slot == null ? null : slot.remainders, key, () -> input.getRemainingKey(key));
        }

        private static <T> T consume(Map<AEKey, T> values, AEKey key, Supplier<T> otherwise) {
            return values != null && values.containsKey(key) ? values.remove(key) : otherwise.get();
        }
    }
}
