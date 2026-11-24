package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetails.IInput;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.world.level.Level;

/** Input observations for one uncommitted CPU task, retained across a batch decline. */
public final class CraftingInputObservations {
    private static final ThreadLocal<Extraction> ACTIVE = new ThreadLocal<>();
    private final IPatternDetails pattern;
    private final Level level;
    private final Map<IInput, Slot> slots = new IdentityHashMap<>();
    private IInput[] inputs;
    private GenericStack[] outputs;
    private boolean failed;

    CraftingInputObservations(IPatternDetails pattern, Level level) {
        this.pattern = pattern;
        this.level = level;
    }

    public IInput[] inputs() {
        if (inputs == null) inputs = observe(() -> pattern.getInputs().clone());
        return inputs;
    }

    public GenericStack[] outputs() {
        if (outputs == null) outputs = observe(() -> pattern.getOutputs().clone());
        return outputs;
    }

    public GenericStack[] possibleInputs(IInput input) {
        var slot = slot(input);
        if (slot.possible == null) slot.possible = observe(() -> input.getPossibleInputs().clone());
        return slot.possible;
    }

    public long multiplier(IInput input) {
        var slot = slot(input);
        if (slot.multiplier == null) slot.multiplier = observe(input::getMultiplier);
        return slot.multiplier;
    }

    public boolean valid(IInput input, AEKey key) {
        return slot(input).valid.computeIfAbsent(key, candidate -> observe(() -> input.isValid(candidate, level)));
    }

    public AEKey remainder(IInput input, AEKey key) {
        var remainders = slot(input).remainders;
        if (!remainders.containsKey(key)) remainders.put(key, observe(() -> input.getRemainingKey(key)));
        return remainders.get(key);
    }

    boolean failed() {
        return failed;
    }

    private <T> T observe(Supplier<T> callback) {
        try {
            return callback.get();
        } catch (RuntimeException | LinkageError failure) {
            failed = true;
            throw failure;
        }
    }

    /** Use the original helper and pattern object. Its redirects bind to this extraction only. */
    public KeyCounter[] extract(ICraftingInventory inventory, KeyCounter expected, KeyCounter containers,
            boolean resume) {
        var previous = ACTIVE.get();
        ACTIVE.set(new Extraction(this, inventory, expected, resume));
        try {
            return CraftingCpuHelper.extractPatternInputs(pattern, inventory, level, expected, containers);
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    public static Extraction current(IPatternDetails pattern, ICraftingInventory inventory, KeyCounter expected) {
        var context = ACTIVE.get();
        return context != null && context.observations.pattern == pattern && context.inventory == inventory
                && context.expected == expected ? context : null;
    }

    private Slot slot(IInput input) {
        return slots.computeIfAbsent(input, ignored -> new Slot());
    }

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
            var value = observations.inputs;
            observations.inputs = null;
            return value == null ? observations.pattern.getInputs() : value;
        }

        public GenericStack[] outputs() {
            if (!resume) return observations.outputs();
            var value = observations.outputs;
            observations.outputs = null;
            return value == null ? observations.pattern.getOutputs() : value;
        }

        public GenericStack[] possibleInputs(IInput input) {
            if (!resume) return observations.possibleInputs(input);
            var slot = observations.slots.get(input);
            if (slot == null || slot.possible == null) return input.getPossibleInputs();
            var value = slot.possible;
            slot.possible = null;
            return value;
        }

        public long multiplier(IInput input) {
            if (!resume) return observations.multiplier(input);
            var slot = observations.slots.get(input);
            if (slot == null || slot.multiplier == null) return input.getMultiplier();
            long value = slot.multiplier;
            slot.multiplier = null;
            return value;
        }

        public boolean valid(IInput input, AEKey key) {
            if (!resume) return observations.valid(input, key);
            var slot = observations.slots.get(input);
            return consume(slot == null ? null : slot.valid, key, () -> input.isValid(key, observations.level));
        }

        public AEKey remainder(IInput input, AEKey key) {
            if (!resume) return observations.remainder(input, key);
            var slot = observations.slots.get(input);
            return consume(slot == null ? null : slot.remainders, key, () -> input.getRemainingKey(key));
        }

        private static <T> T consume(Map<AEKey, T> values, AEKey key, Supplier<T> otherwise) {
            return values != null && values.containsKey(key) ? values.remove(key) : otherwise.get();
        }
    }
}
