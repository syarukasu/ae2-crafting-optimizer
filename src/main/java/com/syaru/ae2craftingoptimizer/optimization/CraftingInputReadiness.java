package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Negative readiness for the first input. Earlier native extraction effects are never suppressed. */
public final class CraftingInputReadiness {
    private final Thread owner = Thread.currentThread();
    private final KeyCounterPrimaryGroupsAccess stock;
    private final IdentityHashMap<IPatternDetails.IInput, Requirement> byInput = new IdentityHashMap<>();
    private final IdentityHashMap<Object, Set<Requirement>> byPrimary = new IdentityHashMap<>();
    private volatile boolean revoked;

    public CraftingInputReadiness(KeyCounterPrimaryGroupsAccess stock) {
        this.stock = stock;
    }

    public interface Inventory {
        CraftingInputReadiness aco$readiness();
        void aco$setReadiness(CraftingInputReadiness readiness);
    }

    public void changed(AEKey key) {
        if (Thread.currentThread() != owner || key == null) {
            revoked = true;
            return;
        }
        if (revoked) return;
        if (!nativeKey(key)) {
            // A foreign key can contribute to a native primary group.
            revoked = true;
            return;
        }
        var affected = byPrimary.get(key.getPrimaryKey());
        if (affected != null) {
            for (var requirement : affected) requirement.checkStock = true;
        }
    }

    public boolean firstInputAbsent(IPatternDetails pattern) {
        if (revoked || Thread.currentThread() != owner || pattern == null) return false;
        Class<?> type = pattern.getClass();
        Class<?> inputType = type == AEProcessingPattern.class ? NativeInput.PROCESSING
                : type == AECraftingPattern.class ? NativeInput.CRAFTING : null;
        if (inputType == null) return false;
        var inputs = pattern.getInputs();
        if (inputs.length == 0) return false;
        var first = inputs[0];
        if (first == null || first.getClass() != inputType || first.getMultiplier() <= 0) return false;
        var options = first.getPossibleInputs();
        if (options == null) return false;
        var requirement = byInput.get(first);
        if (requirement == null || !requirement.matches(options)) {
            if (requirement != null) unregister(first, requirement);
            requirement = register(first, options);
            if (requirement == null) return false;
        }
        if (!requirement.checkStock && !requirement.absent) return false;
        requirement.checkStock = false;
        // The public KeyCounter can be changed without the CPU listener. Recheck every
        // negative result before acting; an unreported removal only loses the shortcut.
        for (Object primary : requirement.primaryKeys) {
            if (stock.aco$hasPrimaryGroup(primary)) {
                requirement.absent = false;
                return false;
            }
        }
        requirement.absent = true;
        return !revoked;
    }

    private Requirement register(IPatternDetails.IInput input, GenericStack[] options) {
        var keys = new Object[options.length];
        for (int i = 0; i < options.length; i++) {
            var option = options[i];
            if (option == null || !nativeKey(option.what())) return null;
            keys[i] = option.what().getPrimaryKey();
        }
        var requirement = new Requirement(options.clone(), keys);
        byInput.put(input, requirement);
        for (Object key : keys) {
            byPrimary.computeIfAbsent(key, ignored -> Collections.newSetFromMap(new IdentityHashMap<>()))
                    .add(requirement);
        }
        return requirement;
    }

    private void unregister(IPatternDetails.IInput input, Requirement requirement) {
        byInput.remove(input);
        for (Object key : requirement.primaryKeys) {
            var affected = byPrimary.get(key);
            if (affected == null) continue;
            affected.remove(requirement);
            if (affected.isEmpty()) byPrimary.remove(key);
        }
    }

    private static boolean nativeKey(AEKey key) {
        return key != null && (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class);
    }

    private static final class Requirement {
        private final GenericStack[] options;
        private final Object[] primaryKeys;
        private boolean checkStock = true;
        private boolean absent;

        private Requirement(GenericStack[] options, Object[] primaryKeys) {
            this.options = options;
            this.primaryKeys = primaryKeys;
        }

        private boolean matches(GenericStack[] current) {
            if (current.length != options.length) return false;
            for (int i = 0; i < options.length; i++) {
                if (current[i] != options[i]) return false;
            }
            return true;
        }
    }

    private static final class NativeInput {
        private static final Class<?> PROCESSING = nested(AEProcessingPattern.class);
        private static final Class<?> CRAFTING = nested(AECraftingPattern.class);

        private static Class<?> nested(Class<?> pattern) {
            try {
                var input = Class.forName(pattern.getName() + "$Input", false, pattern.getClassLoader());
                return input.getNestHost() == pattern ? input : null;
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
