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
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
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
        if (inputs.length != 1) return ORIGINAL;
        var itemRow = singleRow(sparse);
        if (itemRow == null || !(itemRow.what() instanceof AEItemKey item)
                || !matches(inputs[0], itemRow)) return ORIGINAL;
        if (!receiver.aco$directInput(item, itemRow.amount())) return ORIGINAL;
        if (itemRow.amount() == 1 && receiver.aco$stillFullThisTick(item)) {
            if (TRACE) Trace.FULL_SKIPS.incrementAndGet();
            return REJECTED;
        }

        var sink = new FirstRealInsert(target, remainder);
        try {
            pattern.pushInputsToExternalInventory(inputs, sink);
            return SENT;
        } catch (FirstRejected refused) {
            if (refused != FirstRejected.INSTANCE) throw refused;
            if (itemRow.amount() == 1) receiver.aco$recordFullRejection(item);
            return REJECTED;
        }
    }

    static GenericStack singleRow(GenericStack[] sparse) {
        GenericStack only = null;
        for (var row : sparse) {
            if (row == null) continue;
            if (only != null) return null;
            only = row;
        }
        return only;
    }

    private static boolean matches(KeyCounter counter, GenericStack row) {
        if (row.amount() <= 0 || counter == null || counter.getClass() != KeyCounter.class) return false;
        var iterator = counter.iterator();
        if (!iterator.hasNext()) return false;
        var entry = iterator.next();
        if (entry.getLongValue() != row.amount() || iterator.hasNext()) return false;
        return sameInputKey(entry.getKey(), row.what());
    }

    static boolean sameInputKey(AEKey actual, AEKey declared) {
        if (actual == declared) return true;
        if (actual == null || declared == null
                || actual.getClass() != AEItemKey.class || declared.getClass() != AEItemKey.class
                || !MekanismIngressProfile.verified(AEItemKey.class) || !ItemKeyEquality.VERIFIED) return false;
        // Native AEItemKey equality compares the item and both interned tags by identity.
        // The direct path keeps the native emitter, including its choice of representative.
        return actual.equals(declared);
    }

    private static final class ItemKeyEquality {
        private static final boolean VERIFIED =
                OptionalAddonMixinContracts.matchesClass("ae2",
                        "appeng/api/stacks/AEItemKey.class",
                        "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1");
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
            if (ProviderTransferTrace.REQUESTED) {
                ProviderTransferTrace.insert(provider, target, key, amount, inserted, "direct_insert");
            }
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
