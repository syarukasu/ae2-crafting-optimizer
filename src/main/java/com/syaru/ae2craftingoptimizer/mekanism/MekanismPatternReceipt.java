package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.storage.CompositeStorage;
import com.google.common.primitives.Ints;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.integration.AppliedMixinOwners;
import java.util.Map;
import java.util.Set;
import net.minecraftforge.items.IItemHandler;

/** The owner probes the offer and invokes the original commit only after admission. */
public final class MekanismPatternReceipt {
    public enum Outcome { DECLINED_PATH, REJECTED, COMMITTED }

    public interface Target {
        void aco$privateExternalComposite(IActionSource source);
        MEStorage aco$privateExternalStorage();
        IActionSource aco$receiptSource();
        default MEStorage aco$traceStorage() { return null; }
    }

    public interface Lanes {
        Map<AEKeyType, MEStorage> aco$receiptLanes();
    }

    public interface ItemHandler {
        IItemHandler aco$receiptHandler();
    }

    public interface Receiver {
        boolean aco$ownsPatternReceipt();
        default String aco$traceOwnerRefusal() { return "unknown"; }
    }

    public static final boolean TRACE = Boolean.getBoolean("aco.measure.receiptGateTrace");

    private MekanismPatternReceipt() {}

    public static Outcome offer(PatternProviderTarget target, KeyCounter[] inputs, IPatternDetails pattern,
            IPatternDetails.PatternInputSink sink) {
        if (!(target instanceof Target privateTarget)) return decline(Gate.TARGET, pattern, target);
        var storage = privateTarget.aco$privateExternalStorage();
        if (storage == null) return decline(Gate.NOT_PROVIDER_OWNED, pattern,
                TRACE ? privateTarget.aco$traceStorage() : null);
        if ((storage.getClass() != CompositeStorage.class
                && storage.getClass() != AdvancedAeDirectionalTargetStorage.class)
                || !(storage instanceof Lanes lanes)) return decline(Gate.STORAGE, pattern, storage);
        var storageLanes = lanes.aco$receiptLanes();
        if (storageLanes == null) return decline(Gate.MATERIALIZED, pattern, storage);
        var itemStorage = storageLanes.get(AEKeyType.items());
        if (itemStorage == null) return decline(Gate.NO_ITEM_LANE, pattern, storage);
        if (!(itemStorage instanceof ItemHandler itemLane)
                || !itemLane.getClass().getName().equals("appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade")) {
            return decline(Gate.ITEM_FACADE, pattern, itemStorage);
        }
        var handler = itemLane.aco$receiptHandler();
        if (!(handler instanceof Receiver owner)) return decline(Gate.HANDLER, pattern, handler);
        if (!owner.aco$ownsPatternReceipt()) return decline(Gate.OWNER, pattern, owner);
        if (!Owners.VERIFIED) return decline(Gate.AE2_DISPATCH, pattern, storage);
        for (var input : inputs) {
            var entries = KeyCounterEntryIterator.forCrafting(input);
            while (entries.hasNext()) {
                var entry = entries.next();
                AEKey key = entry.getKey();
                long count = entry.getLongValue();
                // Other lanes retain their original storage callback and source in this same offer.
                boolean accepted = key instanceof AEItemKey item && count > 0
                        ? acceptsItem(handler, item, count)
                        : target.insert(key, count, Actionable.SIMULATE) != 0;
                if (!accepted) {
                    if (TRACE) Trace.record(Gate.REJECTED, pattern, key);
                    return Outcome.REJECTED;
                }
            }
        }
        pattern.pushInputsToExternalInventory(inputs, sink);
        if (TRACE) Trace.record(Gate.COMMITTED, pattern, handler);
        return Outcome.COMMITTED;
    }

    private enum Gate { TARGET, NOT_PROVIDER_OWNED, STORAGE, MATERIALIZED, NO_ITEM_LANE,
        ITEM_FACADE, HANDLER, OWNER, AE2_DISPATCH, REJECTED, COMMITTED }

    private static Outcome decline(Gate gate, IPatternDetails pattern, Object subject) {
        if (TRACE) Trace.record(gate, pattern, subject);
        return Outcome.DECLINED_PATH;
    }

    public static void logGateCounts() {
        if (TRACE) Trace.logCounts();
    }

    private static final class Trace {
        private static final System.Logger LOG = System.getLogger("ACO.ReceiptGate");
        private static final Gate[] GATES = Gate.values();
        private static final long[] counts = new long[GATES.length];
        private static final int SAMPLE_LIMIT = 4;
        private record Example(Class<?> pattern, Class<?> subject, String detail) {}
        private static final Example[][] samples = new Example[GATES.length][SAMPLE_LIMIT];
        private static long total;

        private static synchronized void record(Gate gate, IPatternDetails pattern, Object subject) {
            int index = gate.ordinal();
            counts[index]++;
            total++;
            Example[] examples = samples[index];
            if (examples[SAMPLE_LIMIT - 1] == null) {
                Class<?> type = subject == null ? null : subject.getClass();
                Class<?> patternType = pattern.getClass();
                String detail = gate == Gate.OWNER ? ((Receiver) subject).aco$traceOwnerRefusal() : "";
                for (int i = 0; i < SAMPLE_LIMIT; i++) {
                    Example sample = examples[i];
                    if (sample == null) {
                        examples[i] = new Example(patternType, type, detail);
                        LOG.log(System.Logger.Level.INFO, "ACO receipt gate " + gate + " " + patternType.getName()
                                + " / " + (type == null ? "(absent)" : type.getName()) + " " + detail);
                        break;
                    }
                    if (sample.pattern == patternType && sample.subject == type && sample.detail.equals(detail)) break;
                }
            }
            if (total == 64 || total == 1024 || total == 16384 || (total & 262143) == 0) logCounts();
        }

        private static synchronized void logCounts() {
            StringBuilder line = new StringBuilder("ACO receipt gates offers=").append(total);
            for (Gate gate : GATES) line.append(' ').append(gate).append('=').append(counts[gate.ordinal()]);
            LOG.log(System.Logger.Level.INFO, line.toString());
        }
    }

    private static boolean acceptsItem(IItemHandler handler, AEItemKey item, long count) {
        int offered = Ints.saturatedCast(count);
        var initial = item.toStack(offered);
        var remainder = initial;
        int slots = handler.getSlots();
        for (int slot = 0; slot < slots && !remainder.isEmpty(); slot++) {
            remainder = handler.insertItem(slot, remainder, true);
        }
        return remainder != initial && offered - remainder.getCount() != 0;
    }

    private static final class Owners {
        private static final boolean VERIFIED =
                own("appeng.helpers.patternprovider.PatternProviderTargetCache$1", "ReceiptTargetMixin")
                && own("appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade", "ReceiptItemFacadeMixin")
                && AppliedMixinOwners.matches("appeng.me.storage.CompositeStorage", Set.of(ACO + "ReceiptCompositeMixin"),
                        Set.of(ACO + "ReceiptCompositeMixin", ACO + "CompositeStoragePublicationMixin"))
                && unmodified("appeng.me.storage.ExternalStorageFacade");
    }

    public static boolean verifiedSlotDispatch() { return SlotOwners.VERIFIED; }

    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";

    private static final class SlotOwners {
        private static final boolean VERIFIED =
                own("mekanism.common.capabilities.proxy.ProxyItemHandler", "MekanismNativeSlotProxyMixin")
                && own("mekanism.common.capabilities.resolver.manager.CapabilityHandlerManager", "MekanismNativeSlotManagerMixin")
                && AppliedMixinOwners.matches("mekanism.common.capabilities.holder.ConfigHolder",
                        Set.of(ACO + "MekanismNativeSlotFaceMixin"),
                        Set.of(ACO + "MekanismNativeSlotFaceMixin", ACO + "MekanismFaceSlotsMixin"))
                && unmodified("mekanism.common.capabilities.resolver.manager.ItemHandlerManager")
                && unmodified("mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder")
                && unmodified("mekanism.api.inventory.IMekanismInventory")
                && unmodified("mekanism.common.capabilities.proxy.ProxyHandler")
                && unmodified("mekanism.common.tile.component.config.slot.BaseSlotInfo")
                && unmodified("mekanism.common.tile.component.config.slot.InventorySlotInfo");
    }

    private static boolean own(String target, String name) {
        Set<String> owners = Set.of(ACO + name);
        return AppliedMixinOwners.matches(target, owners, owners);
    }

    private static boolean unmodified(String target) {
        return AppliedMixinOwners.matches(target, Set.of(), Set.of());
    }
}
