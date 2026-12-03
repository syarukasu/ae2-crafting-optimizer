package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Negative readiness for the first input. Earlier native extraction effects are never suppressed. */
public final class CraftingInputReadiness {
    private final Thread owner = Thread.currentThread();
    private final KeyCounterPrimaryGroupsAccess stock;
    private final IdentityHashMap<IPatternDetails, Requirement> blocked = new IdentityHashMap<>();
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
        if (Thread.currentThread() != owner) {
            revoked = true;
            return;
        }
        if (revoked || blocked.isEmpty()) return;
        if (!nativeKey(key)) {
            // An addon key can alias a native group. Observe fresh failures after this change.
            blocked.clear();
            byPrimary.clear();
            return;
        }
        var affected = byPrimary.remove(key.getPrimaryKey());
        if (affected != null) {
            for (var requirement : affected) unregister(requirement);
        }
    }

    public boolean firstInputAbsent(IPatternDetails pattern) {
        if (revoked || Thread.currentThread() != owner) return false;
        var requirement = blocked.get(pattern);
        if (requirement == null) return false;
        var first = firstInput(pattern);
        if (first != requirement.input || !requirement.matches(first.getPossibleInputs())
                || !allGroupsAbsent(requirement.primaryKeys)) {
            unregister(requirement);
            return false;
        }
        return !revoked;
    }

    public void rememberFailedExtraction(IPatternDetails pattern) {
        if (revoked || Thread.currentThread() != owner || pattern == null || blocked.containsKey(pattern)) return;
        var first = firstInput(pattern);
        if (first == null) return;
        var options = first.getPossibleInputs();
        if (options == null) return;
        // Ordinary successful attempts do not compile or inspect a readiness entry.
        for (var option : options) {
            if (option == null || !nativeKey(option.what())
                    || stock.aco$hasPrimaryGroup(option.what().getPrimaryKey())) return;
        }
        var keys = new Object[options.length];
        for (int i = 0; i < options.length; i++) {
            keys[i] = options[i].what().getPrimaryKey();
        }
        var requirement = new Requirement(pattern, first, options.clone(), keys);
        blocked.put(pattern, requirement);
        for (Object key : keys) {
            byPrimary.computeIfAbsent(key, ignored -> Collections.newSetFromMap(new IdentityHashMap<>()))
                    .add(requirement);
        }
    }

    private static IPatternDetails.IInput firstInput(IPatternDetails pattern) {
        Class<?> type = pattern.getClass();
        Class<?> inputType;
        if (type == AECraftingPattern.class) {
            inputType = NativeInput.CRAFTING;
        } else if (type == AEProcessingPattern.class || OrderedExecutionFeatures.crafting()
                && ProcessingExecutionProgram.supportsOrderedPattern(pattern)) {
            inputType = NativeInput.PROCESSING;
        } else {
            return null;
        }
        if (inputType == null) return null;
        var inputs = pattern.getInputs();
        if (inputs == null || inputs.length == 0) return null;
        var first = inputs[0];
        return first != null && first.getClass() == inputType && first.getMultiplier() > 0 ? first : null;
    }

    private boolean allGroupsAbsent(Object[] primaryKeys) {
        // The public KeyCounter can be changed without the CPU listener. Recheck every
        // suppressed extraction; even an empty retained group uses the native path.
        for (Object primary : primaryKeys) {
            if (stock.aco$hasPrimaryGroup(primary)) return false;
        }
        return true;
    }

    private void unregister(Requirement requirement) {
        blocked.remove(requirement.pattern);
        for (Object key : requirement.primaryKeys) {
            var affected = byPrimary.get(key);
            if (affected == null) continue;
            affected.remove(requirement);
            if (affected.isEmpty()) byPrimary.remove(key);
        }
    }

    private static boolean nativeKey(AEKey key) {
        return key != null && (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class
                || VerifiedChemicalKey.matches(key));
    }

    private static final class Requirement {
        private final IPatternDetails pattern;
        private final IPatternDetails.IInput input;
        private final GenericStack[] options;
        private final Object[] primaryKeys;

        private Requirement(IPatternDetails pattern, IPatternDetails.IInput input,
                GenericStack[] options, Object[] primaryKeys) {
            this.pattern = pattern;
            this.input = input;
            this.options = options;
            this.primaryKeys = primaryKeys;
        }

        private boolean matches(GenericStack[] current) {
            if (current == null || current.length != options.length) return false;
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
