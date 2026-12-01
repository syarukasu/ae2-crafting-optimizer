package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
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
    public interface Owner { OrderedProcessingSlots aco$nativeInputSlots(IPatternDetails.IInput[] live); }
    public interface Lookup {
        Object aco$currentFixedItemRecords(AEItemKey key);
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
        if (!OrderedExecutionFeatures.crafting() || !(pattern instanceof Owner owner)
                || !ProcessingExecutionProgram.supportsPattern(pattern)
                || !(source instanceof ListCraftingInventory nativeInventory) || source.getClass() != ListCraftingInventory.class
                || !(level instanceof ServerLevel server)
                || !server.getServer().isSameThread() || CraftingInputObservations.current(pattern, source, expected) != null
                || source instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts()) {
            return null;
        }
        KeyCounter stock = nativeInventory.list;
        if (stock == null || stock.getClass() != KeyCounter.class
                || !((Object) stock instanceof CraftingExecutionTemplates.ExactProcessingInputs lookup)
                || !observedNativeTemplate || !TemplateOwnership.VERIFIED) {
            return null;
        }
        var input = inputs[slot];
        if (input == null || !NATIVE_INPUT.equals(input.getClass().getName())
                || input.getClass() != Declaration.TYPE || Declaration.TEMPLATE == null) return null;
        var options = (GenericStack[]) Declaration.TEMPLATE.get(input);
        if (options == null || options.length != 1 || options[0] == null
                || !(options[0].what() instanceof AEItemKey) || options[0].amount() <= 0) return null;
        return owner.aco$nativeInputSlots(inputs).selectFixed(slot, input, options[0], lookup, level);
    }

    Object selectFixed(int slot, IPatternDetails.IInput input, GenericStack declaration,
                       CraftingExecutionTemplates.ExactProcessingInputs lookup, Level level) {
        Row row = rows[slot];
        if (lookup instanceof Lookup physical && declaration.what() instanceof AEItemKey key
                && CraftingMaterialFlowOwnership.orderedItemKeyConfirmed()) {
            Object records = physical.aco$currentFixedItemRecords(key);
            if (records == EXHAUSTED) return EXHAUSTED;
            if (OrderedItemExtraction.stockClass(records) && CraftingMaterialFlowOwnership.orderedItemRecordsConfirmed()) {
                Object[] keys = FixedItemHashPositions.keys(records);
                boolean same = row != null && row.input == input && row.declaration == declaration;
                int pos = FixedItemHashPositions.find(records, keys, same ? row.position : -1,
                        same ? (AEItemKey) row.template.key() : null, key);
                if (pos == FixedItemHashPositions.ABSENT) return EXHAUSTED;
                if (pos >= 0) {
                    AEItemKey actual = (AEItemKey) keys[pos];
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
