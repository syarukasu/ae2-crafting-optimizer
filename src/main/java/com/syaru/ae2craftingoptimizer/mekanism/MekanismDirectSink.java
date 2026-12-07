package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.ExternalStorageFacade;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.DirectionInsertCache;
import com.syaru.ae2craftingoptimizer.runtime.routing.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.FullFaceBackoff;
import com.syaru.ae2craftingoptimizer.optimization.LiveInputReservation;
import com.syaru.ae2craftingoptimizer.optimization.ServerTickClock;
import com.google.common.primitives.Ints;
import java.lang.ref.WeakReference;
import mekanism.api.inventory.IInventorySlot;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.capabilities.proxy.ProxyItemHandler;
import mekanism.common.capabilities.proxy.ProxyFluidHandler;
import mekanism.common.inventory.slot.BasicInventorySlot;
import mekanism.common.inventory.slot.FactoryInputInventorySlot;
import mekanism.common.inventory.slot.InputInventorySlot;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;

/** Ordinary AE2 insertion against receiver-owned live lanes. */
public final class MekanismDirectSink implements DirectPushRouter.Sink {
    private static final int HAS_FLUID = 4;
    public static final int INPUT_SHAPE_COUNT = HAS_FLUID + 3;
    private static final boolean BACKOFF_ENABLED =
            Boolean.parseBoolean(System.getProperty("aco.measure.mekanismFaceBackoff", "true"));
    public record Face(long revision, Direction side, Capability<?> chemicalCapability,
            LazyOptional<?> item, LazyOptional<?> chemical, LazyOptional<?> fluid, boolean hasFluid) {}

    public interface Owner {
        Face aco$openDirectFace(Direction side, Capability<?> capability, boolean fluid);
        boolean aco$directFaceLive(Face face);
    }

    private final Owner owner;
    private final BlockEntity receiver;
    private final ServerLevel level;
    private final Runnable wakeProvider;
    private final Runnable contentsChanged = this::contentsChanged;
    private final boolean faceBackoffEnabled;
    private final Face face;
    private final int shape;
    private final int chemicalForm;
    private final MEStorage item;
    private final MEStorage chemical;
    private final MekanismNativeSlotAccess.DirectSlots itemSlots;
    private final MEStorage fluid;
    private final MekanismFluidAdmission.Proxy fluidSlots;
    private LiveInputReservation<AEItemKey> itemReservation;
    private DirectionInsertCache<AEItemKey, FullItemSlot> rejectedItems;
    private FullFaceBackoff<AEItemKey> fullBackoff;
    private List<IInventorySlot> blockedSlots;
    private ItemStack blockedOffer;
    private IInventorySlot rejectedSlot;
    private boolean watchingInvalidation;
    private boolean suppressingSelf;
    private boolean changedDuringInsert;

    enum InputBlock { NONE, FULL, OCCUPIED_BY_OTHER_ITEM }

    private record FullItemSlot(IInventorySlot slot, ItemStack offered) {
        boolean stillFull(List<IInventorySlot> slots) {
            if (slots == null || slots.size() != 1 || slots.get(0) != slot) return false;
            int limit = slot.getLimit(offered);
            return limit > 0 && slot.getCount() >= limit;
        }
    }

    private MekanismDirectSink(Owner owner, BlockEntity receiver, ServerLevel level, Runnable wakeProvider,
            boolean faceBackoffEnabled,
            Face face, int shape, ProxyItemHandler item, MEStorage chemical,
            MekanismNativeSlotAccess.DirectSlots itemSlots, ProxyFluidHandler fluid) {
        this.owner = owner;
        this.receiver = receiver;
        this.level = level;
        this.wakeProvider = wakeProvider;
        this.faceBackoffEnabled = faceBackoffEnabled;
        this.face = face;
        this.shape = shape;
        this.chemicalForm = (shape & ~HAS_FLUID) - 1;
        this.item = ExternalStorageFacade.of(item);
        this.chemical = chemical;
        this.itemSlots = itemSlots;
        this.fluid = fluid == null ? null : ExternalStorageFacade.of(fluid);
        this.fluidSlots = fluid == null ? null : (MekanismFluidAdmission.Proxy) fluid;
    }

    public static MekanismDirectSink bind(BlockEntity entity, Direction side, int shape, Runnable wakeProvider,
            boolean faceBackoffEnabled) {
        if (shape < 0) {
            InfinityRefreshTrace.decline("directPush.unsupportedMaterials", entity);
            return null;
        }
        if (!(entity instanceof Owner owner) || !(entity.getLevel() instanceof ServerLevel level)) {
            InfinityRefreshTrace.decline("directPush.noMekanismOwner", entity);
            return null;
        }
        int form = (shape & ~HAS_FLUID) - 1;
        boolean fluid = (shape & HAS_FLUID) != 0;
        var capability = switch (form) {
            case 0 -> Capabilities.GAS_HANDLER;
            case 1 -> Capabilities.INFUSION_HANDLER;
            default -> null;
        };
        var face = owner.aco$openDirectFace(side, capability, fluid);
        if (face == null) return null;
        Object item = face.item().orElse(null);
        var chemical = capability == null ? null
                : MekanismChemicalAdmission.directLane(form, face.chemical().orElse(null));
        var fluidPort = face.fluid().orElse(null);
        if (!(item instanceof ProxyItemHandler handler) || item.getClass() != ProxyItemHandler.class
                || !(item instanceof MekanismNativeSlotAccess.DirectSlots slots)
                || capability != null && chemical == null
                || fluid && (!(fluidPort instanceof MekanismFluidAdmission.Proxy)
                    || fluidPort.getClass() != ProxyFluidHandler.class)) {
            DirectPushRouter.count("directPush.unownedLane");
            return null;
        }
        return new MekanismDirectSink(owner, entity, level, wakeProvider, faceBackoffEnabled && BACKOFF_ENABLED,
                face, shape, handler, chemical, slots, (ProxyFluidHandler) fluidPort);
    }

    public static int inputShape(KeyCounter[] inputs) {
        int form = -1;
        boolean item = false;
        boolean fluid = false;
        for (var slot : inputs) {
            if (slot == null || slot.getClass() != KeyCounter.class) return -1;
            for (var row : slot) {
                if (row.getLongValue() <= 0) return -1;
                if (row.getKey() instanceof AEItemKey) {
                    item = true;
                } else if (row.getKey() instanceof AEFluidKey) {
                    fluid = true;
                } else {
                    int next = MekanismChemicalAdmission.keyForm(row.getKey());
                    if (next < 0 || next > 1 || (form >= 0 && next != form)) return -1;
                    form = next;
                }
            }
        }
        return item ? (form + 1) | (fluid ? HAS_FLUID : 0) : -1;
    }

    @Override public boolean isLive() { return owner.aco$directFaceLive(face); }
    public int shape() { return shape; }
    @Override public boolean matches(KeyCounter[] inputs) { return inputShape(inputs) == shape; }
    @Override public boolean supports(AEKey key) {
        return key instanceof AEItemKey || key instanceof AEFluidKey && fluid != null
                || chemical != null && MekanismChemicalAdmission.keyForm(key) == chemicalForm;
    }

    @Override public int preview(IPatternDetails pattern, KeyCounter[] inputs, IActionSource source) {
        int itemRows = 0;
        AEItemKey onlyItem = null;
        long itemAmount = 0;
        int chemicalRows = 0;
        int fluidRows = 0;
        for (var input : inputs) {
            for (var row : input) {
                if (row.getKey() instanceof AEItemKey key) {
                    itemRows++;
                    onlyItem = key;
                    itemAmount = row.getLongValue();
                }
                else if (row.getKey() instanceof AEFluidKey) fluidRows++;
                else chemicalRows++;
            }
        }
        var slots = itemSlots.aco$liveInputSlots();
        if (slots == null || chemicalRows != (chemical == null ? 0 : 1) || fluidRows != (fluid == null ? 0 : 1)) {
            return decline("directPush.unownedPreview");
        }
        boolean itemOnly = itemRows == 1 && chemicalRows == 0 && fluidRows == 0;
        if (itemOnly && (inBackoff(slots, onlyItem, itemAmount) || rejectsItem(slots, onlyItem, itemAmount))) {
            return DirectPushRouter.REJECTED;
        }
        for (var slot : slots) {
            if (!MekanismNativeSlotAccess.ownsLiveSlot(slot)) {
                InfinityRefreshTrace.decline("directPush.unownedItemSlot", slot);
                return DirectPushRouter.FALLBACK;
            }
        }
        if (itemOnly) {
            if (hasItemRoom(slots, onlyItem, itemAmount)) return DirectPushRouter.ACCEPTED;
            if (faceBackoffEnabled) recordBlockedFace(slots, onlyItem, itemAmount);
            return DirectPushRouter.REJECTED;
        }
        if (itemRows == 1) {
            for (var input : inputs) {
                for (var row : input) {
                    if (row.getKey() instanceof AEItemKey key) {
                        long amount = row.getLongValue();
                        if (!hasItemRoom(slots, key, amount)) return DirectPushRouter.REJECTED;
                    } else {
                        long accepted = readTank(row.getKey(), row.getLongValue());
                        if (accepted < 0) return decline("directPush.unownedTank");
                        if (accepted == 0) return DirectPushRouter.REJECTED;
                    }
                }
            }
            return DirectPushRouter.ACCEPTED;
        }

        // Multi-item offers provisionally occupy slots in the pattern's actual delivery order.
        if (itemReservation == null) itemReservation = new LiveInputReservation<>(slots.size());
        else itemReservation.ensureSlots(slots.size());
        var reservation = itemReservation;
        int[] result = {DirectPushRouter.ACCEPTED};
        try {
            pattern.pushInputsToExternalInventory(inputs, (key, amount) -> {
                if (result[0] != DirectPushRouter.ACCEPTED) return;
                if (key instanceof AEItemKey itemKey) {
                    if (!reserveItems(slots, reservation, itemKey, amount)) result[0] = DirectPushRouter.FALLBACK;
                } else if (readTank(key, amount) <= 0) {
                    result[0] = DirectPushRouter.FALLBACK;
                }
            });
        } finally {
            reservation.clear();
        }
        // Native AE2 tests materials independently and may intentionally queue one of them.
        // An infeasible reservation leaves that behavior with the native provider.
        return result[0] == DirectPushRouter.FALLBACK ? decline("directPush.combinedReservation") : result[0];
    }

    private long readTank(AEKey key, long amount) {
        if (key instanceof AEFluidKey fluidKey) {
            int room = fluidSlots.aco$liveFluidRoom(fluidKey.toStack(Ints.saturatedCast(amount)));
            if (room >= 0) DirectPushRouter.count("directPush.fluidLiveRead");
            return room;
        }
        long accepted = MekanismChemicalAdmission.previewLive(chemical, key, amount);
        if (accepted >= 0) DirectPushRouter.count("directPush.chemicalLiveRead");
        return accepted;
    }

    private static boolean reserveItems(List<IInventorySlot> slots, LiveInputReservation<AEItemKey> reservation,
            AEItemKey key, long amount) {
        var offered = key.toStack(Ints.saturatedCast(amount));
        if (offered.isEmpty()) return false;
        int offeredCount = offered.getCount();
        long remaining = offeredCount;
        for (int i = 0; i < slots.size() && remaining > 0; i++) {
            int room = ((MekanismNativeSlotAccess.Admission) slots.get(i)).aco$directInputRoom(offered);
            long accepted = reservation.take(i, key, remaining, room);
            if (accepted > 0) {
                remaining -= accepted;
                if (remaining > 0) offered = offered.copyWithCount((int) remaining);
            }
        }
        DirectPushRouter.count("directPush.itemLiveRead");
        return remaining < offeredCount;
    }

    private static boolean hasItemRoom(List<IInventorySlot> slots, AEItemKey key, long amount) {
        var offered = key.toStack(Ints.saturatedCast(amount));
        DirectPushRouter.count("directPush.itemLiveRead");
        if (offered.isEmpty()) return false;
        for (var slot : slots) {
            if (((MekanismNativeSlotAccess.Admission) slot).aco$directInputRoom(offered) > 0) return true;
        }
        return false;
    }

    private static int decline(String counter) {
        DirectPushRouter.count(counter);
        return DirectPushRouter.FALLBACK;
    }

    private boolean rejectsItem(List<IInventorySlot> slots, AEItemKey key, long amount) {
        if (rejectedItems == null) return false;
        var rejection = rejectedItems.get(key, amount, ServerTickClock.currentTick());
        if (rejection == null) return false;
        if (!isCurrentReceiver() || !rejection.stillFull(slots)) {
            rejectedItems.invalidate();
            return false;
        }
        DirectPushRouter.count("directPush.cachedRejectedItem");
        return true;
    }

    private void recordRejectedItem(AEItemKey key, long amount) {
        var slots = itemSlots.aco$liveInputSlots();
        if (slots == null || slots.size() != 1) return;
        var slot = slots.get(0);
        if (!MekanismNativeSlotAccess.ownsLiveSlot(slot) || !ownsCapacity(slot)) return;
        var offered = key.toStack(Ints.saturatedCast(amount));
        if (offered.isEmpty()) return;
        var rejection = new FullItemSlot(slot, offered);
        if (!isCurrentReceiver() || !rejection.stillFull(slots)) return;
        if (rejectedItems == null) rejectedItems = new DirectionInsertCache<>();
        if (rejectedSlot != null && rejectedSlot != slot) {
            resetRejections();
        }
        rejectedSlot = slot;
        rejectedItems.remember(key, amount, ServerTickClock.currentTick(), rejection);
        ((MekanismNativeSlotAccess.Admission) slot).aco$watchContents(contentsChanged);
        watchInvalidation();
        DirectPushRouter.count("directPush.recordedRejectedItem");
    }

    private boolean isCurrentReceiver() {
        if (!level.getServer().isSameThread() || receiver.isRemoved() || receiver.getLevel() != level) return false;
        var pos = receiver.getBlockPos();
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntities().get(pos) == receiver && isLive();
    }

    private static boolean ownsCapacity(IInventorySlot slot) {
        var type = slot.getClass();
        return type == BasicInventorySlot.class || type == InputInventorySlot.class
                || type == FactoryInputInventorySlot.class || ExtraFactoryInput.matches(type);
    }

    private static final class ExtraFactoryInput {
        private static final String TYPE = "com.jerry.mekanism_extras.common.inventory.slot.AdvancedFactoryInputInventorySlot";
        private static final String PATH = TYPE.replace('.', '/');
        private static final String ASTRAL_MIXIN =
                "astral_mekanism.mixins.json:mekanism_extras.ExtrasFactorySlotMixin";
        private static final boolean VERIFIED = verify();

        static boolean matches(Class<?> type) {
            return type.getName().equals(TYPE) && VERIFIED;
        }

        private static boolean verify() {
            if (!OptionalAddonMixinContracts.matchesClass("mekanism_extras", PATH + ".class",
                        "53bdaba13adc771ca5a8b5a2d6f156e181ca4a59274981c4238ab1f8dee2a512")
                    || !OptionalAddonMixinContracts.matchesClass("mekanism_extras", PATH + "$1.class",
                        "066e78f2c1cdecc3aa68becb733eeb4c683ad4f78109ffd071ff24fc7bbc48b5")) {
                return InfinityRefreshTrace.decline("directPush.backoffExtraSource", null);
            }
            try {
                // The nested tier-switch helper may not have been defined yet if the
                // factory rejected the item before reaching its native limit read.
                Class.forName(TYPE + "$1", false, MekanismDirectSink.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return InfinityRefreshTrace.decline("directPush.backoffExtraTierUnavailable", null);
            }
            if (!ScopedTransformOwners.matchesPhysical(TYPE + "$1", Set.of(), Set.of())) {
                return InfinityRefreshTrace.decline("directPush.backoffExtraTierOwner", null);
            }
            if (ScopedTransformOwners.matchesPhysical(TYPE, Set.of(), Set.of())) return true;
            boolean astralSource = OptionalAddonMixinContracts.matchesClass("astral_mekanism",
                    "astral_mekanism/mixin/mekanism_extras/ExtrasFactorySlotMixin.class",
                    "98e18ea1e922c217e92f0cdb3ce2a0775549a209bbc31a2fcd729905ccc34d01");
            if (astralSource && ScopedTransformOwners.matchesSingleWovenMixin(TYPE, ASTRAL_MIXIN)) {
                DirectPushRouter.count("directPush.backoffExtraAstralCertified");
                return true;
            }
            if (astralSource && ScopedTransformOwners.matchesAstralExtrasWithBiggerStacks()) {
                DirectPushRouter.count("directPush.backoffExtraAstralCertified");
                DirectPushRouter.count("directPush.backoffExtraBiggerStacksCertified");
                return true;
            }
            if (InfinityRefreshTrace.TICKS > 0) {
                org.apache.logging.log4j.LogManager.getLogger("ACO").info("ACO_EXTRAS_SLOT_AUDIT source={} {}",
                        astralSource, ScopedTransformOwners.describePhysicalAudit(TYPE));
            }
            return InfinityRefreshTrace.decline("directPush.backoffExtraSlotOwner", null);
        }
    }

    private boolean inBackoff(List<IInventorySlot> slots, AEItemKey key, long amount) {
        long tick = ServerTickClock.currentTick();
        if (fullBackoff == null || !fullBackoff.blocks(key, amount, tick)) return false;
        if (slots != blockedSlots || !isCurrentReceiver()) {
            resetRejections();
            return false;
        }
        if (MekanismProcessingWindow.safeDelay(receiver) < 2) {
            resetRejections();
            DirectPushRouter.count("directPush.backoffRetryDueProcessing");
            return false;
        }
        if (tick <= InfinityRefreshTrace.TICKS && inputBlock(slots, blockedOffer) == InputBlock.NONE) {
            DirectPushRouter.count("directPush.backoffProofLost");
            resetRejections();
            return false;
        }
        DirectPushRouter.count("directPush.fullFaceBackoff");
        return true;
    }

    private void recordBlockedFace(List<IInventorySlot> slots, AEItemKey key, long amount) {
        if (slots == null || slots.isEmpty() || amount <= 0) return;
        int safeDelay = MekanismProcessingWindow.safeDelay(receiver);
        if (safeDelay < 2) {
            if (blockedSlots != null) resetRejections();
            DirectPushRouter.count("directPush.backoffNoProcessingWindow");
            return;
        }
        var offered = key.toStack(Ints.saturatedCast(amount));
        if (offered.isEmpty()) return;
        var block = inputBlock(slots, offered);
        if (block == InputBlock.NONE || !isCurrentReceiver()) return;
        if (fullBackoff == null) fullBackoff = new FullFaceBackoff<>();
        if (blockedSlots != null && blockedSlots != slots) resetRejections();
        blockedSlots = slots;
        blockedOffer = offered;
        long deadline = fullBackoff.recordFull(key, amount, ServerTickClock.currentTick(), safeDelay);
        long revision = fullBackoff.revision();
        for (var slot : slots) {
            var admission = (MekanismNativeSlotAccess.Admission) slot;
            if (!admission.aco$internalOnly()) admission.aco$watchContents(contentsChanged);
        }
        watchInvalidation();
        // Server START precedes AE2's level tick queue. Alert on the deadline itself
        // so an earlier, still-blocked retry cannot replace the scheduled retry.
        ServerTickClock.wakeAt(deadline, () -> {
            if (!fullBackoff.isCurrent(deadline, revision)) return;
            if (isCurrentReceiver()) {
                DirectPushRouter.count("directPush.fullFaceDeadlineWake");
                wakeProvider.run();
            } else invalidateBinding();
        });
        DirectPushRouter.count("directPush.fullFaceBackoffArmed");
        if (block == InputBlock.OCCUPIED_BY_OTHER_ITEM) {
            DirectPushRouter.count("directPush.fullFaceBackoffArmedOtherItem");
        }
    }

    private static InputBlock inputBlock(List<IInventorySlot> slots, ItemStack offered) {
        return inputBlock(slots, offered, MekanismNativeSlotAccess::ownsLiveSlot, MekanismDirectSink::ownsCapacity,
                (slot, stack) -> !slot.isEmpty() && slot.getStack().getItem() != stack.getItem());
    }

    static InputBlock inputBlock(List<IInventorySlot> slots, ItemStack offered, Predicate<IInventorySlot> ownsSlot,
            Predicate<IInventorySlot> ownsCapacity, BiPredicate<IInventorySlot, ItemStack> containsOtherItem) {
        var result = InputBlock.NONE;
        for (var slot : slots) {
            if (!ownsSlot.test(slot)) return InputBlock.NONE;
            // A combined capability can expose output slots alongside its inputs.
            // The native internal-only predicate never permits this external offer.
            if (((MekanismNativeSlotAccess.Admission) slot).aco$internalOnly()) continue;
            if (!ownsCapacity.test(slot)) {
                InfinityRefreshTrace.decline("directPush.backoffUnknownSlot", slot);
                return InputBlock.NONE;
            }
            int limit = slot.getLimit(offered);
            if (limit > 0 && slot.getCount() >= limit) {
                if (result == InputBlock.NONE) result = InputBlock.FULL;
            } else if (limit > 0 && containsOtherItem.test(slot, offered)) {
                // Both certified insertion implementations reject different Item types.
                // NBT, capabilities and recipe predicates cannot prove this boundary.
                result = InputBlock.OCCUPIED_BY_OTHER_ITEM;
            } else {
                DirectPushRouter.count("directPush.backoffHasRoom");
                return InputBlock.NONE;
            }
        }
        return result;
    }

    private void contentsChanged() {
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(this::contentsChanged);
            return;
        }
        if (suppressingSelf) {
            changedDuringInsert = true;
            return;
        }
        if (blockedSlots != null && isCurrentReceiver()
                && blockedSlots == itemSlots.aco$liveInputSlots()
                && inputBlock(blockedSlots, blockedOffer) != InputBlock.NONE) return;
        if (!resetRejections()) return;
        DirectPushRouter.count("directPush.fullFaceEventWake");
        wakeProvider.run();
    }

    private void watchInvalidation() {
        if (watchingInvalidation) return;
        watchingInvalidation = true;
        var sink = new WeakReference<>(this);
        addInvalidationListener(face.item(), sink);
        if (face.chemicalCapability() != null) addInvalidationListener(face.chemical(), sink);
        if (face.hasFluid()) addInvalidationListener(face.fluid(), sink);
    }

    private static void addInvalidationListener(LazyOptional<?> capability, WeakReference<MekanismDirectSink> sink) {
        capability.addListener(ignored -> {
            var bound = sink.get();
            if (bound != null) bound.invalidateBinding();
        });
    }

    private void invalidateBinding() {
        if (!level.getServer().isSameThread()) {
            level.getServer().execute(this::invalidateBinding);
            return;
        }
        if (resetRejections()) wakeProvider.run();
    }

    public boolean resetRejections() {
        if (rejectedItems != null) rejectedItems.invalidate();
        if (fullBackoff != null) fullBackoff.clear();
        boolean wasWaiting = blockedSlots != null;
        if (blockedSlots != null) {
            for (var slot : blockedSlots) {
                ((MekanismNativeSlotAccess.Admission) slot).aco$unwatchContents(contentsChanged);
            }
        }
        if (rejectedSlot instanceof MekanismNativeSlotAccess.Admission admission) {
            admission.aco$unwatchContents(contentsChanged);
        }
        blockedSlots = null;
        blockedOffer = null;
        rejectedSlot = null;
        return wasWaiting;
    }

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        if (OrderedExecutionFeatures.boundProviderSharesExecution()) {
            // The integrated route promises a live physical offer, including zero-acceptance callbacks.
            // The separate full-face backoff experiment still uses its own negative receipts.
            return lane(key).insert(key, amount, mode, source);
        }
        if (mode == Actionable.MODULATE && key instanceof AEItemKey itemKey) {
            if (blockedSlots != null || rejectedItems != null) {
                var liveSlots = itemSlots.aco$liveInputSlots();
                if (inBackoff(liveSlots, itemKey, amount) || rejectsItem(liveSlots, itemKey, amount)) return 0;
            }
            if (suppressingSelf) return item.insert(key, amount, mode, source);
            long accepted;
            suppressingSelf = true;
            try {
                accepted = item.insert(key, amount, mode, source);
            } finally {
                suppressingSelf = false;
                if (changedDuringInsert) {
                    changedDuringInsert = false;
                    // A reentrant slot change invalidates our proof even if the offer
                    // ultimately accepts nothing. We are already processing this face.
                    resetRejections();
                }
            }
            if (accepted == 0 && amount > 0) {
                recordRejectedItem(itemKey, amount);
                if (faceBackoffEnabled) recordBlockedFace(itemSlots.aco$liveInputSlots(), itemKey, amount);
            } else if (accepted > 0) {
                resetRejections();
            }
            return accepted;
        }
        long accepted = lane(key).insert(key, amount, mode, source);
        if (mode == Actionable.MODULATE && accepted > 0) resetRejections();
        return accepted;
    }

    private MEStorage lane(AEKey key) {
        return key instanceof AEItemKey ? item : key instanceof AEFluidKey ? fluid : chemical;
    }
}
