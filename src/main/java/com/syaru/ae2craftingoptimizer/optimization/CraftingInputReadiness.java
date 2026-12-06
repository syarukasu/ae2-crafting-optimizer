package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Negative readiness for native input slots in one CPU's active job. */
public final class CraftingInputReadiness {
    private final Thread owner = Thread.currentThread();
    private final KeyCounterPrimaryGroupsAccess stock;
    private final IdentityHashMap<IPatternDetails, Requirement> blocked = new IdentityHashMap<>();
    private final IdentityHashMap<Object, Set<Requirement>> byPrimary = new IdentityHashMap<>();
    private final IdentityHashMap<IPatternDetails, MissingAfterFluids> laterMissing = new IdentityHashMap<>();
    private final BooleanSupplier unobserved;
    private final Consumer<AEKey> nativeStockChanged;
    private volatile boolean revoked;
    /** Positive compile results per pattern of this job. Null results are never stored. */
    private final IdentityHashMap<IPatternDetails, GtReceiverProgram> batchPrograms = new IdentityHashMap<>();
    private final IdentityHashMap<IPatternDetails, FixedRows> fixedPrograms = new IdentityHashMap<>();

    public CraftingInputReadiness(KeyCounterPrimaryGroupsAccess stock) {
        this(stock, () -> false, key -> {});
    }

    public CraftingInputReadiness(KeyCounterPrimaryGroupsAccess stock, BooleanSupplier unobserved,
            Consumer<AEKey> nativeStockChanged) {
        this.stock = stock;
        this.unobserved = unobserved;
        this.nativeStockChanged = nativeStockChanged;
    }

    public interface Inventory {
        CraftingInputReadiness aco$readiness();
        void aco$setReadiness(CraftingInputReadiness readiness);
    }

    public boolean canCombineBatchDebits(IPatternDetails pattern, ListCraftingInventory inventory, long copies) {
        if (revoked || Thread.currentThread() != owner || stock != (Object) inventory.list
                || !unobserved.getAsBoolean()) return false;
        // A cached fixed program whose declarations are still identical holds a key that is
        // neither AEItemKey nor AEFluidKey; GtReceiverProgram.compile rejects that row, so skip it.
        var known = liveFixedRows(pattern);
        if (known != null) return canCombineFixedRows(pattern, inventory, copies, known);
        // This hook runs before the receiver is known. Single-row GT receipt support
        // must not change the extraction overload for other Thunderbolt receivers.
        var previous = batchPrograms.get(pattern);
        var program = GtReceiverProgram.compile(pattern, previous);
        if (program == null) {
            if (previous != null) batchPrograms.remove(pattern);
            return canCombineFixedRows(pattern, inventory, copies, null);
        }
        if (program != previous) batchPrograms.put(pattern, program);
        for (int i = 0; i < program.size(); i++) {
            long present = inventory.list.get(program.key(i));
            // Both native overloads can use a different hash iteration order at the removal
            // boundary. This path leaves all source keys resident, including on partial acceptance.
            if (present <= 0 || (present - 1) / program.units(i) < copies) return false;
        }
        return true;
    }

    /** Cached GT-excluded fixed rows, only while every live declaration is identical. */
    private FixedRows liveFixedRows(IPatternDetails pattern) {
        var cached = fixedPrograms.get(pattern);
        if (cached == null) return null;
        if (pattern.getClass() != AEProcessingPattern.class || !GtReceiverProgram.ownsNativeDeclaration()
                || !cached.program().stillDeclared(pattern.getInputs())) {
            fixedPrograms.remove(pattern);
            return null;
        }
        return cached;
    }

    /**
     * Chemical-mixed fixed processing rows rejected by the GT receiver program. Reuses the
     * existing fixed declaration program; every key is rechecked for a direct debit.
     */
    private boolean canCombineFixedRows(IPatternDetails pattern, ListCraftingInventory inventory, long copies,
            FixedRows known) {
        var inputs = pattern.getInputs();
        if (known == null) {
            if (pattern.getClass() != AEProcessingPattern.class || !GtReceiverProgram.ownsNativeDeclaration()
                    || inputs.length < 2) return false;
            known = compileFixedRows(inputs);
            if (known == null) return false;
            // Only layouts that GT compile provably rejects skip it next time.
            if (known.gtExcluded()) fixedPrograms.put(pattern, known);
        }
        var program = known.program();
        for (int i = 0; i < inputs.length; i++) {
            var slot = program.liveSlot(i, inputs[i]);
            if (slot == null) {
                fixedPrograms.remove(pattern);
                return false;
            }
            var key = slot.template().what();
            if (key.getPrimaryKey() != known.primaryKeys()[i]) {
                fixedPrograms.remove(pattern);
                return false;
            }
            if (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class
                    && !VerifiedChemicalKey.matchesDirectDebit(key)) return false;
            // Same resident-row rule as the GT program: one unit stays behind for every key.
            long units = slot.template().amount() * slot.copies();
            long present = inventory.list.get(key);
            if (present <= 0 || (present - 1) / units < copies) return false;
        }
        return true;
    }

    private record FixedRows(ProcessingExecutionProgram program, Object[] primaryKeys, boolean gtExcluded) {}

    private static FixedRows compileFixedRows(IPatternDetails.IInput[] inputs) {
        var program = ProcessingExecutionProgram.compile(inputs);
        if (program == null) return null;
        var unique = Collections.newSetFromMap(new IdentityHashMap<>());
        var primaryKeys = new Object[inputs.length];
        boolean chemical = false;
        boolean gtExcluded = false;
        for (int i = 0; i < inputs.length; i++) {
            var slot = program.liveSlot(i, inputs[i]);
            if (slot == null) return null;
            var key = slot.template().what();
            // Duplicate keys or aliased groups keep the native per-copy path.
            Object primary = key.getPrimaryKey();
            if (!unique.add(primary)) return null;
            primaryKeys[i] = primary;
            chemical |= key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class;
            gtExcluded |= !(key instanceof AEItemKey) && !(key instanceof AEFluidKey);
        }
        return chemical ? new FixedRows(program, primaryKeys, gtExcluded) : null;
    }

    public void changed(AEKey key) {
        if (Thread.currentThread() != owner) {
            revoked = true;
            return;
        }
        if (revoked || blocked.isEmpty() && laterMissing.isEmpty()) return;
        if (!nativeKey(key)) {
            // An addon key can alias a native group. Observe fresh failures after this change.
            blocked.clear();
            byPrimary.clear();
            laterMissing.clear();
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
                    || stock.aco$hasPrimaryGroup(option.what().getPrimaryKey())) {
                rememberFluidPrefix(pattern);
                return;
            }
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

    private void rememberFluidPrefix(IPatternDetails pattern) {
        if (pattern.getClass() != AEProcessingPattern.class || !OrderedExecutionFeatures.crafting()
                || !FixedProgramOwner.VERIFIED || !unobserved.getAsBoolean()
                || !(stock instanceof OrderedItemExtraction.Source)) return;
        var inputs = pattern.getInputs();
        var prefix = new ArrayList<FixedRow>();
        var primaryKeys = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var input : inputs) {
            var row = fixedRow(input);
            if (row == null || !primaryKeys.add(row.key().getPrimaryKey())) return;
            if (belowOneTemplate(row)) {
                // Native extractTemplates debits whole templates only: zero from this row,
                // then rolls back the prefix. An empty prefix has no debit and no notification.
                laterMissing.put(pattern, new MissingAfterFluids(List.copyOf(prefix), row));
                return;
            }
            // Building a fresh item payload can initialize Forge capabilities. The
            // certified fluid key's new payload group has no such callback.
            if (!(row.key() instanceof AEFluidKey fluid) || fluid.hasTag()) return;
            prefix.add(row);
        }
    }

    /** Absent group, or an untagged fixed fluid row holding less than one template unit. */
    private boolean belowOneTemplate(FixedRow row) {
        var key = row.key();
        if (!stock.aco$hasPrimaryGroup(key.getPrimaryKey())) return true;
        if (key.getClass() != AEFluidKey.class || ((AEFluidKey) key).hasTag()) return false;
        long present = ((KeyCounter) (Object) stock).get(key);
        // Exact-key count; tagged variants in the same group never match this declaration.
        return present >= 0 && present < row.declaration().amount();
    }

    public boolean avoidFluidRollback(IPatternDetails pattern) {
        if (revoked || Thread.currentThread() != owner) return false;
        var previous = laterMissing.get(pattern);
        if (previous == null || !OrderedExecutionFeatures.crafting() || !unobserved.getAsBoolean()
                || !(stock instanceof OrderedItemExtraction.Source source)) return false;
        var inputs = pattern.getInputs();
        var prefix = previous.prefix();
        if (inputs.length <= prefix.size() || !previous.missing().matches(inputs[prefix.size()])
                || !belowOneTemplate(previous.missing())) {
            laterMissing.remove(pattern);
            return false;
        }
        var representatives = new AEKey[prefix.size()];
        for (int i = 0; i < prefix.size(); i++) {
            var row = prefix.get(i);
            if (!row.matches(inputs[i])) return false;
            representatives[i] = source.aco$unchangedFluidRoundTrip((AEFluidKey) row.key(), row.amount());
            if (representatives[i] == null) return false;
        }
        // The original debit and refund leave all these rows in place. Preserve
        // the CPU's timestamp and negative-readiness invalidation at this boundary.
        for (var key : representatives) nativeStockChanged.accept(key);
        for (var key : representatives) nativeStockChanged.accept(key);
        return true;
    }

    private static FixedRow fixedRow(IPatternDetails.IInput input) {
        if (!ProcessingExecutionProgram.ownsFixedInput(input)) return null;
        var choices = input.getPossibleInputs();
        if (choices.length != 1 || choices[0] == null || !nativeKey(choices[0].what())) return null;
        var declaration = choices[0];
        long multiplier = input.getMultiplier();
        long unit = declaration.amount();
        return multiplier > 0 && unit > 0 && multiplier <= Long.MAX_VALUE / unit
                ? new FixedRow(input, declaration, unit * multiplier) : null;
    }

    private record FixedRow(IPatternDetails.IInput input, GenericStack declaration, long amount) {
        AEKey key() { return declaration.what(); }
        boolean matches(IPatternDetails.IInput live) {
            if (live != input) return false;
            var choices = live.getPossibleInputs();
            return choices.length == 1 && choices[0] == declaration;
        }
    }

    private record MissingAfterFluids(List<FixedRow> prefix, FixedRow missing) {}

    private static final class FixedProgramOwner {
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2",
                "appeng/crafting/pattern/AEProcessingPattern.class",
                "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")
                && ScopedTransformOwners.matchesPhysical(AEProcessingPattern.class.getName(), Set.of(), Set.of(
                        "ae2_crafting_optimizer.mixins.json:NativeProcessingPatternCountedMemoMixin",
                        "ae2_crafting_optimizer.mixins.json:SparseProviderInputCopyMixin"));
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
