package com.syaru.ae2craftingoptimizer.mekanism;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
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
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;

/** Ordinary AE2 insertion against two receiver-owned live lanes, without an external storage search. */
public final class MekanismDirectSink implements DirectPushRouter.Sink {
    private static final int ITEM_ONLY = 2;
    public record Face(MekanismRegistrationRoutes routes, Direction side, Capability<?> chemicalCapability,
            LazyOptional<?> item, LazyOptional<?> chemical) {}

    public interface Owner {
        Face aco$openDirectFace(Direction side, Capability<?> capability);
        boolean aco$directFaceLive(Face face);
    }

    private final Owner owner;
    private final Face face;
    private final int chemicalForm;
    private final MEStorage item;
    private final MEStorage chemical;
    private final MekanismNativeSlotAccess.DirectSlots itemSlots;

    private MekanismDirectSink(Owner owner, Face face, int chemicalForm, ProxyItemHandler item, MEStorage chemical,
            MekanismNativeSlotAccess.DirectSlots itemSlots) {
        this.owner = owner;
        this.face = face;
        this.chemicalForm = chemicalForm;
        this.item = ExternalStorageFacade.of(item);
        this.chemical = chemical;
        this.itemSlots = itemSlots;
    }

    public static MekanismDirectSink bind(BlockEntity entity, Direction side, KeyCounter[] inputs) {
        int form = inputForm(inputs);
        if (form < 0) {
            InfinityRefreshTrace.decline("directPush.unsupportedMaterials", entity);
            return null;
        }
        if (!(entity instanceof Owner owner)) {
            InfinityRefreshTrace.decline("directPush.noMekanismOwner", entity);
            return null;
        }
        var capability = switch (form) {
            case 0 -> Capabilities.GAS_HANDLER;
            case 1 -> Capabilities.INFUSION_HANDLER;
            default -> null;
        };
        var face = owner.aco$openDirectFace(side, capability);
        if (face == null) return null;
        Object item = face.item().orElse(null);
        var chemical = capability == null ? null
                : MekanismChemicalAdmission.directLane(form, face.chemical().orElse(null));
        if (!(item instanceof ProxyItemHandler handler) || item.getClass() != ProxyItemHandler.class
                || !(item instanceof MekanismNativeSlotAccess.DirectSlots slots)
                || capability != null && chemical == null) {
            DirectPushRouter.count("directPush.unownedLane");
            return null;
        }
        return new MekanismDirectSink(owner, face, form, handler, chemical, slots);
    }

    private static int inputForm(KeyCounter[] inputs) {
        int form = -1;
        boolean item = false;
        for (var slot : inputs) {
            if (slot == null || slot.getClass() != KeyCounter.class) return -1;
            for (var row : slot) {
                if (row.getLongValue() <= 0) return -1;
                if (row.getKey() instanceof AEItemKey) {
                    item = true;
                } else {
                    int next = MekanismChemicalAdmission.keyForm(row.getKey());
                    if (next < 0 || next > 1 || (form >= 0 && next != form)) return -1;
                    form = next;
                }
            }
        }
        return item ? (form < 0 ? ITEM_ONLY : form) : -1;
    }

    @Override public boolean isLive() { return owner.aco$directFaceLive(face); }
    @Override public boolean matches(KeyCounter[] inputs) { return inputForm(inputs) == chemicalForm; }
    @Override public boolean supports(AEKey key) {
        return key instanceof AEItemKey || chemical != null && MekanismChemicalAdmission.keyForm(key) == chemicalForm;
    }

    @Override public int preview(IPatternDetails pattern, KeyCounter[] inputs) {
        int itemRows = 0;
        int chemicalRows = 0;
        for (var input : inputs) {
            for (var row : input) {
                if (row.getKey() instanceof AEItemKey) itemRows++;
                else chemicalRows++;
            }
        }
        var slots = itemSlots.aco$liveInputSlots();
        if (slots == null || chemicalRows != (chemical == null ? 0 : 1)) return decline("directPush.unownedPreview");
        for (var slot : slots) {
            if (!MekanismNativeSlotAccess.ownsLiveSlot(slot)) return decline("directPush.unownedItemSlot");
        }
        if (itemRows == 1) {
            for (var input : inputs) {
                for (var row : input) {
                    if (row.getKey() instanceof AEItemKey key) {
                        if (!reserveItems(slots, null, key, row.getLongValue())) return DirectPushRouter.REJECTED;
                    } else {
                        long accepted = readChemical(row.getKey(), row.getLongValue());
                        if (accepted < 0) return decline("directPush.unownedChemicalTank");
                        if (accepted == 0) return DirectPushRouter.REJECTED;
                    }
                }
            }
            return DirectPushRouter.ACCEPTED;
        }

        // Multi-item offers provisionally occupy slots in the pattern's actual delivery order.
        var reservation = new LiveInputReservation<AEItemKey>(slots.size());
        int[] result = {DirectPushRouter.ACCEPTED};
        pattern.pushInputsToExternalInventory(inputs, (key, amount) -> {
            if (result[0] != DirectPushRouter.ACCEPTED) return;
            if (key instanceof AEItemKey itemKey) {
                if (!reserveItems(slots, reservation, itemKey, amount)) result[0] = DirectPushRouter.FALLBACK;
            } else if (readChemical(key, amount) <= 0) {
                result[0] = DirectPushRouter.FALLBACK;
            }
        });
        // Native AE2 tests materials independently and may intentionally queue one of them.
        // An infeasible reservation leaves that behavior with the native provider.
        return result[0] == DirectPushRouter.FALLBACK ? decline("directPush.combinedReservation") : result[0];
    }

    private long readChemical(AEKey key, long amount) {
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
            int room = ((MekanismNativeSlotAccess.Admission) slots.get(i)).aco$liveInputRoom(offered);
            long accepted = reservation == null ? Math.min(remaining, room) : reservation.take(i, key, remaining, room);
            if (accepted > 0) {
                remaining -= accepted;
                if (reservation == null) break;
                offered = offered.copyWithCount((int) remaining);
            }
        }
        DirectPushRouter.count("directPush.itemLiveRead");
        return remaining < offeredCount;
    }

    private static int decline(String counter) {
        DirectPushRouter.count(counter);
        return DirectPushRouter.FALLBACK;
    }

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        return lane(key).insert(key, amount, mode, source);
    }

    private MEStorage lane(AEKey key) { return key instanceof AEItemKey ? item : chemical; }
}
