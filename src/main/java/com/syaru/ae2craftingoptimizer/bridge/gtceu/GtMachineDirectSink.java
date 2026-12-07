package com.syaru.ae2craftingoptimizer.bridge.gtceu;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.capabilities.Capabilities;
import appeng.me.storage.ExternalStorageFacade;
import com.google.common.primitives.Ints;
import com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity;
import com.gregtechceu.gtceu.api.capability.recipe.IO;
import com.gregtechceu.gtceu.api.machine.SimpleTieredMachine;
import com.gregtechceu.gtceu.api.machine.trait.ICapabilityTrait;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank;
import com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler;
import com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.ForgeCapabilityAbsence;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.LiveInputReservation;
import com.syaru.ae2craftingoptimizer.runtime.routing.DirectPushRouter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandler;

/** Only ordinary native GT traits on an uncovered input face may own this route. */
public final class GtMachineDirectSink implements DirectPushRouter.Sink {
    public static final String BLOCK_ENTITY = "com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity";

    private record FaceTrait(MachineTrait trait, boolean enabled, IO capabilityIO) {}
    private final MetaMachineBlockEntity tile;
    private final SimpleTieredMachine machine;
    private final Direction side;
    private final Direction front;
    private final List<MachineTrait> topology;
    private final List<FaceTrait> faceTraits;
    private final List<NotifiableItemStackHandler> itemInputs;
    private final NotifiableFluidTank fluidInput;
    private final ExternalStorageFacade item;
    private final ExternalStorageFacade fluid;
    private LiveInputReservation<AEKey> receiverReservation;

    private GtMachineDirectSink(MetaMachineBlockEntity tile, SimpleTieredMachine machine, Direction side,
            List<MachineTrait> topology, List<FaceTrait> faceTraits, List<NotifiableItemStackHandler> itemInputs,
            NotifiableFluidTank fluidInput, ExternalStorageFacade item, ExternalStorageFacade fluid) {
        this.tile = tile;
        this.machine = machine;
        this.side = side;
        this.front = machine.getFrontFacing();
        this.topology = topology;
        this.faceTraits = faceTraits;
        this.itemInputs = itemInputs;
        this.fluidInput = fluidInput;
        this.item = item;
        this.fluid = fluid;
    }

    public static GtMachineDirectSink bind(BlockEntity entity, Direction side, KeyCounter[] inputs) {
        var tile = (MetaMachineBlockEntity) entity;
        if (!(tile.getMetaMachine() instanceof SimpleTieredMachine machine)
                || machine.getClass() != SimpleTieredMachine.class || !Owners.VERIFIED || !ordinarySide(machine, side)) {
            InfinityRefreshTrace.decline("directPush.gtUnownedFace", tile.getMetaMachine());
            return null;
        }
        if (!hasNativeExternalRoute(tile)) {
            DirectPushRouter.count("directPush.gtAttachmentUnproven");
            return null;
        }

        var topology = List.copyOf(machine.getTraits());
        var faceTraits = new ArrayList<FaceTrait>();
        var items = new ArrayList<NotifiableItemStackHandler>();
        NotifiableFluidTank tank = null;
        boolean unsupportedFluid = false;
        for (var trait : topology) {
            if (!(trait instanceof IItemHandler || trait instanceof IFluidHandler)) continue;
            if (trait.getClass() != NotifiableItemStackHandler.class && trait.getClass() != NotifiableFluidTank.class) {
                return null;
            }
            boolean enabled = trait.hasCapability(side);
            faceTraits.add(new FaceTrait(trait, enabled, ((ICapabilityTrait) trait).getCapabilityIO()));
            if (!enabled) continue;
            if (trait instanceof NotifiableItemStackHandler item) items.add(item);
            if (trait instanceof NotifiableFluidTank fluid && fluid.canCapInput()) {
                if (tank != null || fluid.getStorages().length != 1) unsupportedFluid = true;
                else tank = fluid;
            }
        }
        if (unsupportedFluid) tank = null;
        var itemHandler = items.isEmpty() ? null : machine.getItemHandlerCap(side, true);
        var fluidHandler = tank == null ? null : machine.getFluidHandlerCap(side, true);
        var sink = new GtMachineDirectSink(tile, machine, side, topology, faceTraits, items, tank,
                itemHandler == null ? null : ExternalStorageFacade.of(itemHandler),
                fluidHandler == null ? null : ExternalStorageFacade.of(fluidHandler));
        return sink.matches(inputs) && sink.isLive() ? sink : null;
    }

    private static boolean ordinarySide(SimpleTieredMachine machine, Direction side) {
        return machine.getCoverContainer().getCoverAtSide(side) == null
                && (machine.getOutputFacingItems() != side || machine.isAllowInputFromOutputSideItems())
                && (machine.getOutputFacingFluids() != side || machine.isAllowInputFromOutputSideFluids());
    }

    private static boolean hasNativeExternalRoute(MetaMachineBlockEntity tile) {
        return ForgeCapabilityAbsence.excludesOnDirectRoute(tile, Capabilities.CRAFTING_MACHINE)
                && ForgeCapabilityAbsence.excludesOnDirectRoute(tile, Capabilities.STORAGE);
    }

    @Override public boolean isLive() {
        if (tile.isRemoved() || machine.getFrontFacing() != front || !ordinarySide(machine, side)
                || !topology.equals(machine.getTraits()) || !hasNativeExternalRoute(tile)) return false;
        for (var entry : faceTraits) {
            if (entry.trait.hasCapability(side) != entry.enabled
                    || ((ICapabilityTrait) entry.trait).getCapabilityIO() != entry.capabilityIO) return false;
        }
        return true;
    }

    @Override public boolean matches(KeyCounter[] inputs) {
        for (var input : inputs) {
            if (input == null || input.getClass() != KeyCounter.class) return false;
            for (var row : input) if (row.getLongValue() <= 0 || !supports(row.getKey())) return false;
        }
        return true;
    }

    @Override public boolean supports(AEKey key) {
        return key instanceof AEItemKey && item != null || key instanceof AEFluidKey && fluid != null;
    }

    @Override public int preview(IPatternDetails pattern, KeyCounter[] inputs, IActionSource source) {
        int slots = item == null ? 0 : item.getSlots();
        int reservationSlots = slots + (fluid == null ? 0 : 1);
        if (receiverReservation == null) receiverReservation = new LiveInputReservation<>(reservationSlots);
        else receiverReservation.ensureSlots(reservationSlots);
        var reservation = receiverReservation;
        boolean[] accepted = {true};
        try {
            pattern.pushInputsToExternalInventory(inputs, (key, count) -> {
                if (!accepted[0]) return;
                if (key instanceof AEItemKey itemKey) {
                    var offered = itemKey.toStack(Ints.saturatedCast(count));
                    if (offered.isEmpty()) {
                        accepted[0] = false;
                        return;
                    }
                    int requested = offered.getCount();
                    int remaining = offered.getCount();
                    int index = 0;
                    for (var trait : itemInputs) {
                        for (int s = 0; s < trait.getSlots() && remaining > 0; s++, index++) {
                            int room = GtLiveAdmission.itemRoom(trait, s, offered);
                            if (room < 0 || index >= slots) {
                                accepted[0] = false;
                                return;
                            }
                            long taken = reservation.take(index, itemKey, remaining, room);
                            if (taken > 0) {
                                remaining -= (int) taken;
                                offered = offered.copyWithCount(remaining);
                            }
                        }
                    }
                    accepted[0] = remaining < requested;
                } else {
                    var offered = ((AEFluidKey) key).toStack(Ints.saturatedCast(count));
                    int room = GtLiveAdmission.fluidRoom(fluidInput, offered);
                    accepted[0] = reservation.take(slots, key, count, room) > 0;
                }
            });
        } finally {
            reservation.clear();
        }
        if (accepted[0]) {
            DirectPushRouter.count("directPush.gtLiveAdmission");
            return DirectPushRouter.ACCEPTED;
        }
        DirectPushRouter.count("directPush.gtReservationDeclined");
        return DirectPushRouter.FALLBACK;
    }

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        return (key instanceof AEItemKey ? item : fluid).insert(key, amount, mode, source);
    }

    private static final class Owners {
        private static final boolean VERIFIED =
                (DirectPushMachineLookupWitness.verifiedGt()
                    || nativeGt("blockentity.MetaMachineBlockEntity", "c064409d7d2c12da965155b652e5388ca15bc45bcd1a90e4c77697b88e1be9cc"))
                && nativeGt("blockentity.MetaMachineBlockEntity$AE2CallWrapper", "d50cd2d81be86893ee1b14d02f9dc04543ee4dbcb0af4e81802a4263c9b16e0c")
                && nativeGt("machine.SimpleTieredMachine", "256d0b68172c07c2e76c60e948d921d1478c994e6a6f04527bbe1010eec531bf")
                && nativeGt("machine.WorkableTieredMachine", "ce34ece71e8c51467b78de41cb66293c20eaaa3d2fd1379c05eb25c906671bfb")
                && (DirectPushMachineLookupWitness.verifiedGtPorts()
                    || nativeGt("machine.MetaMachine", "d2849fb247b95c8b1b28151671c4ec9bff3e905156f31918e438d38ef6873ab6"))
                && (DirectPushMachineLookupWitness.verifiedGtItemHandler()
                    || nativeGt("machine.trait.NotifiableItemStackHandler", "76a00f847d5b9bf59216aa24bedec791cdd104e4a0c1776fb3cae9f1b4554446"))
                && nativeGt("machine.trait.NotifiableFluidTank", "2eed5767fcb8e01cd6b2df7dcfe90bda9af19b3b4087d818cb7c5c982dfa7cc4");

        private static boolean nativeGt(String member, String hash) {
            String name = "com.gregtechceu.gtceu.api." + member;
            try {
                Class.forName(name, false, GtMachineDirectSink.class.getClassLoader());
                if (OptionalAddonMixinContracts.matchesClass("gtceu", name.replace('.', '/') + ".class", hash)
                        && (ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of())
                            || member.equals("machine.MetaMachine") && ScopedTransformOwners.matchesSingleWovenMixin(
                                    name, "ae2_crafting_optimizer.mixins.json:GtCapabilityTraitsMixin"))) return true;
            } catch (ClassNotFoundException | LinkageError unavailable) {
                // Only an installed and proven ordinary handler can enter this path.
            }
            DirectPushRouter.count("directPush.gtOwnerDeclined:" + name);
            return false;
        }
    }
}
