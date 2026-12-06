package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.storage.CompositeStorage;
import com.google.common.primitives.Ints;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.integration.AppliedMixinOwners;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.IItemHandler;

/** Per-key simulation used from AE2's live provider admission loop. */
public final class MekanismPatternReceipt {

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
        Object NATIVE_SLOT = new Object();
        default boolean aco$hasNativeSlotReader() { return false; }
        /** Delegation is possible only before the slot's permission callback. */
        default Object aco$inspectNativeSlot(int slot, ItemStack stack) { return NATIVE_SLOT; }
    }

    public static final boolean TRACE = Boolean.getBoolean("aco.measure.receiptGateTrace");
    public static final long USE_NATIVE_LANE = Long.MIN_VALUE;

    private MekanismPatternReceipt() {}

    public static long probe(PatternProviderTarget target, AEKey key, long count, Actionable mode) {
        if (mode != Actionable.SIMULATE || !(key instanceof AEItemKey item) || count <= 0) {
            if (TRACE) Trace.record(Gate.NATIVE_KEY, key, target);
            return target.insert(key, count, mode);
        }
        if (!(target instanceof Target privateTarget)) return original(Gate.TARGET, target, item, count, target);
        var storage = privateTarget.aco$privateExternalStorage();
        if (storage == null) return original(Gate.NOT_PROVIDER_OWNED, target, item, count,
                TRACE ? privateTarget.aco$traceStorage() : null);
        if ((storage.getClass() != CompositeStorage.class
                && storage.getClass() != AdvancedAeDirectionalTargetStorage.class)
                || !(storage instanceof Lanes lanes)) return original(Gate.STORAGE, target, item, count, storage);
        if (!Owners.VERIFIED) return original(Gate.AE2_DISPATCH, target, item, count, storage);
        // A previous key's machine callback may have replaced the routing map or materialized the lazy target.
        var storageLanes = lanes.aco$receiptLanes();
        if (storageLanes == null) return original(Gate.MATERIALIZED, target, item, count, storage);
        var itemStorage = storageLanes.get(AEKeyType.items());
        if (itemStorage == null) return original(Gate.NO_ITEM_LANE, target, item, count, storage);
        if (!(itemStorage instanceof ItemHandler itemLane)
                || !itemLane.getClass().getName().equals("appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade")) {
            return original(Gate.ITEM_FACADE, target, item, count, itemStorage);
        }
        var handler = itemLane.aco$receiptHandler();
        if (!(handler instanceof Receiver owner)) return original(Gate.HANDLER, target, item, count, handler);
        if (!owner.aco$ownsPatternReceipt()) return original(Gate.OWNER, target, item, count, owner);
        int accepted = acceptedItems(handler, null, item, count);
        if (TRACE) Trace.record(accepted == 0 ? Gate.REJECTED : Gate.ACCEPTED, key, handler);
        return accepted;
    }

    private enum Gate { NATIVE_KEY, TARGET, NOT_PROVIDER_OWNED, STORAGE, MATERIALIZED, NO_ITEM_LANE,
        ITEM_FACADE, HANDLER, OWNER, AE2_DISPATCH, REJECTED, ACCEPTED }

    private static long original(Gate gate, PatternProviderTarget target, AEItemKey key, long count, Object subject) {
        if (TRACE) Trace.record(gate, key, subject);
        return target.insert(key, count, Actionable.SIMULATE);
    }

    public static void logGateCounts() {
        if (TRACE) Trace.logCounts();
    }

    private static final class Trace {
        private static final System.Logger LOG = System.getLogger("ACO.ReceiptGate");
        private static final Gate[] GATES = Gate.values();
        private static final long[] counts = new long[GATES.length];
        private static final int SAMPLE_LIMIT = 4;
        private record Example(Class<?> key, Class<?> subject, String detail) {}
        private static final Example[][] samples = new Example[GATES.length][SAMPLE_LIMIT];
        private static long total;

        private static synchronized void record(Gate gate, AEKey key, Object subject) {
            int index = gate.ordinal();
            counts[index]++;
            total++;
            Example[] examples = samples[index];
            if (examples[SAMPLE_LIMIT - 1] == null) {
                Class<?> type = subject == null ? null : subject.getClass();
                Class<?> keyType = key == null ? null : key.getClass();
                String detail = gate == Gate.OWNER ? ((Receiver) subject).aco$traceOwnerRefusal() : "";
                for (int i = 0; i < SAMPLE_LIMIT; i++) {
                    Example sample = examples[i];
                    if (sample == null) {
                        examples[i] = new Example(keyType, type, detail);
                        LOG.log(System.Logger.Level.INFO, "ACO receipt probe " + gate + " " + (keyType == null ? "(absent)" : keyType.getName())
                                + " / " + (type == null ? "(absent)" : type.getName()) + " " + detail);
                        break;
                    }
                    if (sample.key == keyType && sample.subject == type && sample.detail.equals(detail)) break;
                }
            }
            if (total == 64 || total == 1024 || total == 16384 || (total & 262143) == 0) logCounts();
        }

        private static synchronized void logCounts() {
            StringBuilder line = new StringBuilder("ACO receipt probes=").append(total);
            for (Gate gate : GATES) line.append(' ').append(gate).append('=').append(counts[gate.ordinal()]);
            LOG.log(System.Logger.Level.INFO, line.toString());
        }
    }

    /** Delegates before materializing a stack if the installed facade cannot be bypassed. */
    public static long inspectLiveLane(MEStorage storage, AEKey key, long count) {
        if (key instanceof AEItemKey) return inspectLiveItemLane(storage, key, count);
        return storage.getClass().getName().equals(MekanismChemicalAdmission.FACADE)
                ? MekanismChemicalAdmission.preview(storage, key, count) : USE_NATIVE_LANE;
    }

    public static long inspectLiveItemLane(MEStorage storage, AEKey key, long count) {
        if (!(key instanceof AEItemKey item) || count <= 0 || !(storage instanceof ItemHandler facade)
                || !storage.getClass().getName().equals(LiveItemFacade.TYPE) || !LiveItemFacade.VERIFIED
                || !(facade.aco$receiptHandler() instanceof Receiver receiver)
                || !(receiver instanceof IItemHandler handler)
                || !handler.getClass().getName().equals(LiveItemFacade.PROXY) || !LiveItemFacade.NATIVE_PROXY
                || !receiver.aco$hasNativeSlotReader()) return USE_NATIVE_LANE;
        return acceptedItems(handler, receiver, item, count);
    }

    private static int acceptedItems(IItemHandler handler, Receiver receiver, AEItemKey item, long count) {
        int offered = Ints.saturatedCast(count);
        var initial = item.toStack(offered);
        var remainder = initial;
        int slots = handler.getSlots();
        for (int slot = 0; slot < slots && !remainder.isEmpty(); slot++) {
            var read = receiver == null ? Receiver.NATIVE_SLOT : receiver.aco$inspectNativeSlot(slot, remainder);
            remainder = read == Receiver.NATIVE_SLOT ? handler.insertItem(slot, remainder, true) : (ItemStack) read;
        }
        return remainder == initial ? 0 : offered - remainder.getCount();
    }

    private static final class Owners {
        private static final boolean VERIFIED =
                own("appeng.helpers.patternprovider.PatternProviderTargetCache$1", "ReceiptTargetMixin")
                && own("appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade", "ReceiptItemFacadeMixin")
                && AppliedMixinOwners.matches("appeng.me.storage.CompositeStorage", Set.of(ACO + "ReceiptCompositeMixin"),
                        Set.of(ACO + "ReceiptCompositeMixin", ACO + "CompositeStoragePublicationMixin"))
                && unmodified("appeng.me.storage.ExternalStorageFacade")
                && unmodified("appeng.api.stacks.AEItemKey") && unmodified("appeng.api.stacks.AEKeyType");
    }

    public static boolean verifiedSlotDispatch() { return SlotOwners.VERIFIED; }

    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";

    private static final class LiveItemFacade {
        private static final String BASE = "appeng.me.storage.ExternalStorageFacade";
        private static final String TYPE = BASE + "$ItemHandlerFacade";
        private static final String PROXY = "mekanism.common.capabilities.proxy.ProxyItemHandler";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.receiptClassesMatch()
                && ScopedTransformOwners.matchesPhysical(BASE, Set.of(), Set.of())
                && ScopedTransformOwners.matchesSingleWovenMixin(TYPE, ACO + "ReceiptItemFacadeMixin");
        private static final boolean NATIVE_PROXY = OptionalAddonMixinContracts.mekanismSlotClassesMatch()
                && ScopedTransformOwners.matchesSingleWovenMixin(PROXY, ACO + "MekanismNativeSlotProxyMixin");
    }

    private static final class SlotOwners {
        private static final boolean VERIFIED = nativeOwners() || legacyOwners();

        private static boolean nativeOwners() {
            return OptionalAddonMixinContracts.mekanismSlotClassesMatch()
                    && woven("mekanism.common.capabilities.proxy.ProxyItemHandler", "MekanismNativeSlotProxyMixin")
                    && woven("mekanism.common.capabilities.resolver.manager.CapabilityHandlerManager", "MekanismNativeSlotManagerMixin")
                    && woven("mekanism.common.capabilities.holder.ConfigHolder", "MekanismNativeSlotFaceMixin")
                    && nativeClass("mekanism.common.capabilities.resolver.manager.ItemHandlerManager")
                    && nativeClass("mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder")
                    && nativeClass("mekanism.api.inventory.IMekanismInventory")
                    && nativeClass("mekanism.common.capabilities.proxy.ProxyHandler")
                    && nativeClass("mekanism.common.tile.component.config.slot.BaseSlotInfo")
                    && nativeClass("mekanism.common.tile.component.config.slot.InventorySlotInfo");
        }

        private static boolean woven(String target, String mixin) {
            return ScopedTransformOwners.matchesSingleWovenMixin(target, ACO + mixin);
        }

        private static boolean nativeClass(String target) {
            return ScopedTransformOwners.matchesPhysical(target, Set.of(), Set.of());
        }

        private static boolean legacyOwners() {
            return own("mekanism.common.capabilities.proxy.ProxyItemHandler", "MekanismNativeSlotProxyMixin")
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
    }

    private static boolean own(String target, String name) {
        Set<String> owners = Set.of(ACO + name);
        return AppliedMixinOwners.matches(target, owners, owners);
    }

    private static boolean unmodified(String target) {
        return AppliedMixinOwners.matches(target, Set.of(), Set.of());
    }
}
