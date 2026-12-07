package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.world.item.Item;

/** Fixed instructions for a GT buffer pattern. A receiver or its amounts are never retained. */
public final class GtReceiverProgram {
    private final IPatternDetails pattern;
    private final IPatternDetails.IInput[] inputs;
    private final GenericStack[] declarations;
    private final long[] units;
    private final int[] deliveryOrder;
    private final GenericStack[] sparseShape;

    private GtReceiverProgram(IPatternDetails pattern, IPatternDetails.IInput[] inputs,
            GenericStack[] declarations, long[] units, int[] deliveryOrder, GenericStack[] sparseShape) {
        this.pattern = pattern;
        this.inputs = inputs;
        this.declarations = declarations;
        this.units = units;
        this.deliveryOrder = deliveryOrder;
        this.sparseShape = sparseShape;
    }

    public static GtReceiverProgram compile(IPatternDetails pattern, GtReceiverProgram previous) {
        return compile(pattern, previous, 2);
    }

    public static GtReceiverProgram compile(IPatternDetails pattern, GtReceiverProgram previous, int minimumInputs) {
        if (!OrderedExecutionFeatures.advancedCpuCountedWaves()
                || pattern == null || pattern.getClass() != AEProcessingPattern.class) return null;
        if (previous != null && previous.size() >= minimumInputs && previous.matches(pattern)) return previous;
        var live = pattern.getInputs();
        if (live.length < minimumInputs) return null;
        var fixed = new GenericStack[live.length];
        var units = new long[live.length];
        var seen = new HashSet<>();
        for (int i = 0; i < live.length; i++) {
            var input = live[i];
            if (input == null || !Declaration.NAME.equals(input.getClass().getName()) || !Declaration.VERIFIED) return null;
            var candidates = input.getPossibleInputs();
            if (candidates.length != 1 || candidates[0] == null || candidates[0].amount() != 1) return null;
            var key = candidates[0].what();
            boolean material = key instanceof AEItemKey item && !item.hasTag() && item.getItem().getClass() == Item.class
                    || key instanceof AEFluidKey fluid && !fluid.hasTag();
            long amount = input.getMultiplier();
            if (!material || amount <= 0 || !seen.add(key)) return null;
            fixed[i] = candidates[0];
            units[i] = amount;
        }
        var sparse = ((AEProcessingPattern) pattern).getSparseInputs();
        var order = deliveryOrder(sparse, fixed, units);
        return order == null ? null : new GtReceiverProgram(pattern, live.clone(), fixed, units, order,
                sparse.length == live.length ? null : sparse.clone());
    }

    private static int[] deliveryOrder(GenericStack[] sparse, GenericStack[] fixed, long[] units) {
        var order = new int[fixed.length];
        if (sparse.length == fixed.length) {
            for (int i = 0; i < order.length; i++) order[i] = i;
            return order;
        }
        var used = new boolean[fixed.length];
        int visited = 0;
        for (var row : sparse) {
            if (row == null) continue;
            int slot = 0;
            while (slot < fixed.length && fixed[slot].what() != row.what()) slot++;
            if (slot == fixed.length || used[slot] || row.amount() != units[slot]) return null;
            used[slot] = true;
            order[visited++] = slot;
        }
        return visited == order.length ? order : null;
    }

    public boolean matches(IPatternDetails livePattern) {
        if (livePattern != pattern) return false;
        var live = livePattern.getInputs();
        if (live.length != inputs.length) return false;
        var sparse = ((AEProcessingPattern) pattern).getSparseInputs();
        if (sparseShape == null ? sparse.length != live.length : sparse.length != sparseShape.length) return false;
        if (sparseShape != null) {
            for (int i = 0; i < sparse.length; i++) if (sparse[i] != sparseShape[i]) return false;
        }
        for (int i = 0; i < live.length; i++) {
            if (live[i] != inputs[i]) return false;
            var candidates = live[i].getPossibleInputs();
            if (candidates.length != 1 || candidates[0] != declarations[i] || units[i] != live[i].getMultiplier()) return false;
        }
        return true;
    }

    public boolean matchesExtracted(KeyCounter[] single) {
        if (single == null || single.length != inputs.length) return false;
        for (int i = 0; i < single.length; i++) {
            if (single[i] == null || single[i].getClass() != KeyCounter.class) return false;
            var entries = single[i].iterator();
            if (!entries.hasNext()) return false;
            var row = entries.next();
            var key = declarations[i].what();
            if (row.getKey() == null || row.getKey().getClass() != key.getClass() || !key.equals(row.getKey())
                    || row.getLongValue() != units[i] || entries.hasNext()) return false;
        }
        return true;
    }

    public int size() { return declarations.length; }
    public AEKey key(int index) { return declarations[deliveryOrder[index]].what(); }
    public long units(int index) { return units[deliveryOrder[index]]; }

    /** Convert once per owner transaction. Forge callbacks finish before the caller rechecks the live slot. */
    public Prepared prepare() {
        var rows = new Object[declarations.length];
        for (int i = 0; i < rows.length; i++) {
            var key = key(i);
            rows[i] = key instanceof AEItemKey item ? item.toStack() : ((AEFluidKey) key).toStack(1);
        }
        return new Prepared(rows, this);
    }

    public static final class Prepared {
        private final Object[] material;
        private final GtReceiverProgram program;

        private Prepared(Object[] material, GtReceiverProgram program) {
            this.material = material;
            this.program = program;
        }

        public int size() { return material.length; }
        public Object material(int index) { return material[index]; }
        public long units(int index) { return program.units(index); }
        AEKey key(int index) { return program.key(index); }
    }

    private static final class Declaration {
        private static final String NAME = "appeng.crafting.pattern.AEProcessingPattern$Input";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2", NAME.replace('.', '/') + ".class",
                "f56ae4827a6aadc7edc4241ce4ea8f1a18b96f61199465f992fdc9d52a461b11")
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                        "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")
                && ScopedTransformOwners.matchesPhysical(NAME, Set.of(), Set.of())
                && verifiedPattern();

        private static boolean verifiedPattern() {
            var allowed = new HashSet<>(Set.of("ae2_crafting_optimizer.mixins.json:NativeProcessingPatternCountedMemoMixin",
                    "ae2_crafting_optimizer.mixins.json:SparseProviderInputCopyMixin"));
            if (OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                    "com/extendedae_plus/mixin/ae2/AEProcessingPatternMixin.class",
                    "56a24b0836436dad809037d549a41b90bfee9f73d384b394d5b8042249dc8d11")) {
                allowed.add("extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin");
            }
            return ScopedTransformOwners.matchesPhysical(AEProcessingPattern.class.getName(), Set.of(), allowed);
        }
    }

    static boolean ownsNativeDeclaration() {
        return Declaration.VERIFIED;
    }
}
