package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/** Executes only the external face already selected by the native provider. */
public final class MekanismDirectIngress {
    public static final int ORIGINAL = -1;
    public static final int REJECTED = 0;
    public static final int SENT = 1;
    private static final boolean TRACE = Boolean.getBoolean("aco.measure.mekanismDirectIngressTrace");

    public interface Provider {
        void aco$directRemainder(AEKey key, long amount);
    }

    public interface Receiver {
        boolean aco$directInput(AEItemKey item, long amount);
        default boolean aco$stillFullThisTick(AEItemKey item) { return false; }
        default void aco$recordFullRejection(AEItemKey item) {}
    }

    private MekanismDirectIngress() {}

    public static int dispatch(Object provider, PatternProviderTarget target, IPatternDetails pattern,
            KeyCounter[] inputs) {
        int result = tryDispatch(provider, target, pattern, inputs);
        if (TRACE) Trace.record(result);
        return result;
    }

    private static int tryDispatch(Object provider, PatternProviderTarget target, IPatternDetails pattern,
            KeyCounter[] inputs) {
        if (!MekanismIngressProfile.hasProof() || !(provider instanceof Provider remainder)
                || !(target instanceof MekanismPatternReceipt.Target captured)
                || pattern.getClass() != AEProcessingPattern.class
                || !MekanismIngressProfile.verified(provider.getClass())
                || !MekanismIngressProfile.verified(pattern.getClass())
                || !(captured.aco$privateExternalStorage() instanceof MekanismPatternReceipt.Lanes lanes)) {
            return ORIGINAL;
        }
        var storageLanes = lanes.aco$receiptLanes();
        if (storageLanes == null
                || !(storageLanes.get(AEKeyType.items()) instanceof MekanismPatternReceipt.ItemHandler itemFacade)
                || !MekanismIngressProfile.verified(itemFacade.getClass())
                || !(itemFacade.aco$receiptHandler() instanceof Receiver receiver)
                || !MekanismIngressProfile.verified(target.getClass())
                || !MekanismIngressProfile.verified(lanes.getClass())) return ORIGINAL;

        var sparse = ((AEProcessingPattern) pattern).getSparseInputs();
        if (inputs.length < 1 || inputs.length > 2 || sparse.length < inputs.length) return ORIGINAL;
        var itemRow = sparse[0];
        if (itemRow == null || !(itemRow.what() instanceof AEItemKey item)
                || !matches(inputs[0], itemRow)) return ORIGINAL;
        GenericStack chemical = null;
        if (inputs.length == 2) {
            chemical = sparse[1];
            if (!MekanismIngressProfile.enabled("mixed")
                    || chemical == null || !verifiedInfusion(chemical.what())
                    || !matches(inputs[1], chemical)) return ORIGINAL;
            var chemicalFacade = storageLanes.get(chemical.what().getType());
            if (chemicalFacade == null || !MekanismIngressProfile.verified(chemicalFacade.getClass())
                    || !chemicalFacade.getClass().getName().equals("me.ramidzkh.mekae2.ae2.stack.ChemicalHandlerFacade")) {
                return ORIGINAL;
            }
        }
        for (int i = inputs.length; i < sparse.length; i++) {
            if (sparse[i] != null) return ORIGINAL;
        }
        if (!receiver.aco$directInput(item, itemRow.amount())) return ORIGINAL;
        if (chemical == null && itemRow.amount() == 1 && receiver.aco$stillFullThisTick(item)) {
            if (TRACE) Trace.FULL_SKIPS.incrementAndGet();
            return REJECTED;
        }

        // For the audited mixed profile only, keep the native chemical simulation before any write.
        // It must be pure even when the subsequent real item insert fails.
        if (chemical != null && target.insert(chemical.what(), chemical.amount(), Actionable.SIMULATE) == 0) {
            return REJECTED;
        }
        var sink = new FirstRealInsert(target, remainder);
        try {
            pattern.pushInputsToExternalInventory(inputs, sink);
            return SENT;
        } catch (FirstRejected refused) {
            if (refused != FirstRejected.INSTANCE) throw refused;
            if (chemical == null && itemRow.amount() == 1) receiver.aco$recordFullRejection(item);
            return REJECTED;
        }
    }

    private static boolean matches(KeyCounter counter, GenericStack row) {
        if (row.amount() <= 0 || counter == null) return false;
        var iterator = counter.iterator();
        if (!iterator.hasNext()) return false;
        var entry = iterator.next();
        // The sparse emitter uses the declared key. The native probe sees the actual key.
        return entry.getKey() == row.what() && entry.getLongValue() == row.amount() && !iterator.hasNext();
    }

    private static boolean verifiedInfusion(AEKey key) {
        if (!key.getClass().getName().equals("me.ramidzkh.mekae2.ae2.MekanismKey")
                || !MekanismIngressProfile.verified(key.getClass())) return false;
        var type = key.getPrimaryKey();
        return type != null && type.getClass().getName().equals("mekanism.api.chemical.infuse.InfuseType")
                && MekanismIngressProfile.verified(type.getClass());
    }

    private static final class FirstRealInsert implements IPatternDetails.PatternInputSink {
        private final PatternProviderTarget target;
        private final Provider provider;
        private boolean first = true;

        FirstRealInsert(PatternProviderTarget target, Provider provider) {
            this.target = target;
            this.provider = provider;
        }

        @Override public void pushInput(AEKey key, long amount) {
            long inserted = target.insert(key, amount, Actionable.MODULATE);
            if (first && inserted == 0) throw FirstRejected.INSTANCE;
            first = false;
            if (inserted < amount) provider.aco$directRemainder(key, amount - inserted);
        }
    }

    private static final class FirstRejected extends RuntimeException {
        static final FirstRejected INSTANCE = new FirstRejected();
        private FirstRejected() { super(null, null, false, false); }
    }

    private static final class Trace {
        private static final AtomicLongArray COUNTS = new AtomicLongArray(3);
        private static final AtomicLong FULL_SKIPS = new AtomicLong();

        static void record(int result) {
            long count = COUNTS.incrementAndGet(result + 1);
            if (count == 1 || (count & 65535) == 0) {
                System.getLogger("ACO.MekanismIngress").log(System.Logger.Level.INFO,
                        "original=" + COUNTS.get(0) + " rejected=" + COUNTS.get(1) + " sent=" + COUNTS.get(2)
                                + " fullSkips=" + FULL_SKIPS.get());
            }
        }
    }
}
