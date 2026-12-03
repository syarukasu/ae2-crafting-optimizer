package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/** Bounded by the actual input array. No CPU, inventory, world, or live quantity is retained. */
public final class OrderedProcessingSlots {
    public static final Object EXHAUSTED = new Object();
    private static volatile boolean observedNativeTemplate;
    private static final String NATIVE_INPUT = "appeng.crafting.pattern.AEProcessingPattern$Input";
    private static final String CRAFTING_INPUT = "appeng.crafting.pattern.AECraftingPattern$Input";
    private static final String ADVANCED_PROCESSING = "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern";
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
    public interface Owner { OrderedProcessingSlots aco$nativeInputSlots(IPatternDetails.IInput[] live); }
    public interface Lookup {
        Object aco$currentFixedItemRecords(AEKey key);
        void aco$setItemPosition(int position);
        int aco$itemPosition();
    }

    private final IPatternDetails.IInput[] inputs;
    private final Row[] rows;

    public OrderedProcessingSlots(IPatternDetails.IInput[] inputs) {
        this.inputs = inputs;
        this.rows = new Row[inputs.length];
    }

    public boolean covers(IPatternDetails.IInput[] live) { return inputs == live; }

    /** Called only on the old loop, after AE2 has produced an actual template. Never loads its class in advance. */
    public static void observeNativeTemplate(InputTemplate template) {
        if (template != null && !observedNativeTemplate) observedNativeTemplate = true;
    }

    private static final class TemplateOwnership {
        static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical("appeng.crafting.execution.InputTemplate", Set.of(), Set.of());
    }

    /** null delegates before validation; EXHAUSTED takes the original no-further-candidate branch. */
    public static Object select(IPatternDetails pattern, ICraftingInventory source, Level level, KeyCounter expected,
                                IPatternDetails.IInput[] inputs, int slot) {
        if (!OrderedExecutionFeatures.crafting()
                || !(source instanceof ListCraftingInventory nativeInventory) || source.getClass() != ListCraftingInventory.class
                || !(level instanceof ServerLevel server)
                || !server.getServer().isSameThread() || CraftingInputObservations.current(pattern, source, expected) != null
                || source instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts()) {
            return null;
        }
        KeyCounter stock = nativeInventory.list;
        if (stock == null || stock.getClass() != KeyCounter.class || !observedNativeTemplate || !TemplateOwnership.VERIFIED) {
            return null;
        }
        var input = inputs[slot];
        if (pattern != null && pattern.getClass() == AECraftingPattern.class) {
            if (input == null || !CRAFTING_INPUT.equals(input.getClass().getName())
                    || input.getClass().getNestHost() != AECraftingPattern.class
                    || !CraftingOwners.VERIFIED || !CraftingMaterialFlowOwnership.orderedItemSlotConfirmed()
                    || !CraftingMaterialFlowOwnership.directCandidateReadConfirmed()
                    || !CraftingMaterialFlowOwnership.orderedItemKeyConfirmed()
                    || !((Object) stock instanceof Lookup live)) return null;
            return selectSingleCrafting(input, input.getPossibleInputs(), live, level);
        }
        if (!(pattern instanceof Owner owner) || !supportsOrderedProcessing(pattern)
                || !((Object) stock instanceof CraftingExecutionTemplates.ExactProcessingInputs lookup)) return null;
        if (input == null || !NATIVE_INPUT.equals(input.getClass().getName())
                || input.getClass() != Declaration.TYPE || Declaration.TEMPLATE == null) return null;
        var options = (GenericStack[]) Declaration.TEMPLATE.get(input);
        if (options == null || options.length != 1 || options[0] == null
                || !OrderedItemExtraction.supportsFixedKey(options[0].what()) || options[0].amount() <= 0) return null;
        return owner.aco$nativeInputSlots(inputs).selectFixed(slot, input, options[0], lookup, level);
    }

    private static boolean supportsOrderedProcessing(IPatternDetails pattern) {
        var type = pattern.getClass();
        return type == AEProcessingPattern.class || CraftingMaterialFlowOwnership.hasPinnedAdvancedPattern()
                && type.getSuperclass() == AEProcessingPattern.class && ADVANCED_PROCESSING.equals(type.getName())
                && AdvancedOwner.VERIFIED;
    }

    private static final class AdvancedOwner {
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(
                ADVANCED_PROCESSING, Set.of(), Set.of());
    }

    private static final class CraftingOwners {
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2",
                "appeng/crafting/pattern/AECraftingPattern.class",
                "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93")
                && OptionalAddonMixinContracts.matchesClass("ae2",
                        "appeng/crafting/pattern/AECraftingPattern$Input.class",
                        "a626d9a566170bab021c97cb838db7993b6efbed4da7cd58ce26e059aa9f1dce")
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/GenericStack.class",
                        "e0e320d9b046c67fa7582c60b27ab6b99738ba82f0f5974dd3068e9eb20f9145")
                && ScopedTransformOwners.matchesPhysical(GenericStack.class.getName(), Set.of(), Set.of())
                && ScopedTransformOwners.matchesPhysical(AECraftingPattern.class.getName(), Set.of(),
                        Set.of(ACO + "CraftingPatternExecutionRemainderMixin", ACO + "CraftingPatternTaggedValidationMixin"))
                && ScopedTransformOwners.matchesPhysical(CRAFTING_INPUT, Set.of(),
                        Set.of(ACO + "ThunderboltToolInputMixin"));
    }

    static Object selectSingleCrafting(IPatternDetails.IInput input, GenericStack[] options, Lookup live, Level level) {
        InputTemplate selected = null;
        for (var option : options) {
            if (option == null || option.amount() <= 0) return null;
            var key = option.what();
            if (key == null || key.getClass() != AEItemKey.class) return null;
            Object records = live.aco$currentFixedItemRecords(key);
            if (records == EXHAUSTED) continue;
            if (!OrderedItemExtraction.stockClass(records)
                    || !(records instanceof CraftingExecutionTemplates.PhysicalRows physical)) return null;
            var table = (Object2LongOpenHashMap<?>) records;
            if (table.isEmpty()) continue;
            // Each visible option counts separately, even when two declarations address the same key.
            if (selected != null || table.size() != 1) return null;
            selected = physical.aco$solePhysicalTemplate(option.amount());
            if (selected == null || selected.key() == null || selected.key().getClass() != AEItemKey.class) return null;
        }
        if (selected == null || !input.isValid(selected.key(), level)) return EXHAUSTED;
        return forConsumer(selected);
    }

    Object selectFixed(int slot, IPatternDetails.IInput input, GenericStack declaration,
                       CraftingExecutionTemplates.ExactProcessingInputs lookup, Level level) {
        Row row = rows[slot];
        if (lookup instanceof Lookup physical) {
            AEKey key = declaration.what();
            Object records = physical.aco$currentFixedItemRecords(key);
            if (records == EXHAUSTED) return EXHAUSTED;
            if (OrderedItemExtraction.stockClass(records) && CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) {
                Object[] keys = FixedItemHashPositions.keys(records);
                boolean same = row != null && row.input == input && row.declaration == declaration;
                int pos = FixedItemHashPositions.find(records, keys, same ? row.position : -1,
                        same ? row.template.key() : null, key);
                if (pos == FixedItemHashPositions.ABSENT) return EXHAUSTED;
                if (pos >= 0) {
                    AEKey actual = (AEKey) keys[pos];
                    if (!input.isValid(actual, level)) return EXHAUSTED;
                    physical.aco$setItemPosition(pos);
                    if (!same || row.position != pos || row.template.key() != actual) {
                        row = new Row(input, declaration, new InputTemplate(actual, declaration.amount()), pos);
                        rows[slot] = row;
                    }
                    return forConsumer(row.template);
                }
            }
        }
        // The same lookup is used by the existing execution-only template query. A fuzzy/foreign
        // store declines before running any input callback. Quantity stays with the native commit.
        var live = lookup.aco$findExactProcessingInput(declaration.what());
        if (live == null) return null;
        if (live.key() == null || !input.isValid(live.key(), level)) return EXHAUSTED;
        if (row == null || row.input != input || row.declaration != declaration || row.template.key() != live.key()) {
            row = new Row(input, declaration, new InputTemplate(live.key(), declaration.amount()), -1);
            rows[slot] = row;
        }
        return forConsumer(row.template);
    }

    private static InputTemplate forConsumer(InputTemplate prepared) {
        return CraftingMaterialFlowOwnership.orderedTemplateConsumersConfirmed()
                ? prepared : new InputTemplate(prepared.key(), prepared.amount());
    }

    private record Row(IPatternDetails.IInput input, GenericStack declaration, InputTemplate template, int position) {}

    private static final class Declaration {
        static final Class<?> TYPE = type();
        static final VarHandle TEMPLATE = field();

        private static Class<?> type() {
            try {
                return Class.forName(AEProcessingPattern.class.getName() + "$Input", false,
                        AEProcessingPattern.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError unavailable) { return null; }
        }

        private static VarHandle field() {
            try {
                // The existing ExactProcessingInputs mixin pins the physical AE2 $Input resource.
                // Its native getter is a single GETFIELD. Never bypass a transformed declaration.
                if (TYPE == null || TYPE.getNestHost() != AEProcessingPattern.class
                        || !ScopedTransformOwners.matchesPhysical(TYPE.getName(), Set.of(), Set.of())) return null;
                return MethodHandles.privateLookupIn(TYPE, MethodHandles.lookup())
                        .findVarHandle(TYPE, "template", GenericStack[].class);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
        }
    }
}
