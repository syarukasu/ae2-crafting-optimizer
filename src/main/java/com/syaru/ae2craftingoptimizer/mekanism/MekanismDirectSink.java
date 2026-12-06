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
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.LiveInputReservation;
import com.google.common.primitives.Ints;
import mekanism.api.inventory.IInventorySlot;
import java.util.List;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.capabilities.proxy.ProxyItemHandler;
import mekanism.common.capabilities.proxy.ProxyFluidHandler;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;

/** Ordinary AE2 insertion against receiver-owned live lanes. */
public final class MekanismDirectSink implements DirectPushRouter.Sink {
    private static final int HAS_FLUID = 4;
    public static final int INPUT_SHAPE_COUNT = HAS_FLUID + 3;
    public record Face(long revision, Direction side, Capability<?> chemicalCapability,
            LazyOptional<?> item, LazyOptional<?> chemical, LazyOptional<?> fluid, boolean hasFluid) {}

    public interface Owner {
        Face aco$openDirectFace(Direction side, Capability<?> capability, boolean fluid);
        boolean aco$directFaceLive(Face face);
    }

    private final Owner owner;
    private final Face face;
    private final int shape;
    private final int chemicalForm;
    private final MEStorage item;
    private final MEStorage chemical;
    private final MekanismNativeSlotAccess.DirectSlots itemSlots;
    private final MEStorage fluid;
    private final MekanismFluidAdmission.Proxy fluidSlots;
    private LiveInputReservation<AEItemKey> itemReservation;

    private MekanismDirectSink(Owner owner, Face face, int shape, ProxyItemHandler item, MEStorage chemical,
            MekanismNativeSlotAccess.DirectSlots itemSlots, ProxyFluidHandler fluid) {
        this.owner = owner;
        this.face = face;
        this.shape = shape;
        this.chemicalForm = (shape & ~HAS_FLUID) - 1;
        this.item = ExternalStorageFacade.of(item);
        this.chemical = chemical;
        this.itemSlots = itemSlots;
        this.fluid = fluid == null ? null : ExternalStorageFacade.of(fluid);
        this.fluidSlots = fluid == null ? null : (MekanismFluidAdmission.Proxy) fluid;
    }

    public static MekanismDirectSink bind(BlockEntity entity, Direction side, int shape) {
        if (shape < 0) {
            InfinityRefreshTrace.decline("directPush.unsupportedMaterials", entity);
            return null;
        }
        if (!(entity instanceof Owner owner)) {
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
        return new MekanismDirectSink(owner, face, shape, handler, chemical, slots, (ProxyFluidHandler) fluidPort);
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
        int chemicalRows = 0;
        int fluidRows = 0;
        for (var input : inputs) {
            for (var row : input) {
                if (row.getKey() instanceof AEItemKey) itemRows++;
                else if (row.getKey() instanceof AEFluidKey) fluidRows++;
                else chemicalRows++;
            }
        }
        var slots = itemSlots.aco$liveInputSlots();
        if (slots == null || chemicalRows != (chemical == null ? 0 : 1) || fluidRows != (fluid == null ? 0 : 1)) {
            return decline("directPush.unownedPreview");
        }
        for (var slot : slots) {
            if (!MekanismNativeSlotAccess.ownsLiveSlot(slot)) {
                InfinityRefreshTrace.decline("directPush.unownedItemSlot", slot);
                return DirectPushRouter.FALLBACK;
            }
        }
        if (itemRows == 1) {
            for (var input : inputs) {
                for (var row : input) {
                    if (row.getKey() instanceof AEItemKey key) {
                        if (!hasItemRoom(slots, key, row.getLongValue())) return DirectPushRouter.REJECTED;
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

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        return lane(key).insert(key, amount, mode, source);
    }

    private MEStorage lane(AEKey key) {
        return key instanceof AEItemKey ? item : key instanceof AEFluidKey ? fluid : chemical;
    }
}
