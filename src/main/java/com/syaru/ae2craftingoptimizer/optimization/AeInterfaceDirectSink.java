package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.parts.IPart;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.blockentity.AEBaseBlockEntity;
import appeng.blockentity.grid.AENetworkBlockEntity;
import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.capabilities.Capabilities;
import appeng.helpers.InterfaceLogic;
import appeng.helpers.InterfaceLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.parts.misc.InterfacePart;
import com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.ForgeCapabilityAbsence;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.CapabilityProvider;

/** Binds an AE2 Interface without building the external target wrapper for each attempt. */
final class AeInterfaceDirectSink implements DirectPushRouter.Sink {
    private final BlockEntity host;
    private final Direction side;
    private final IPart part;
    private final InterfaceLogic logic;
    private final MEStorage inventory;
    private InterfaceTarget nativeTarget;

    private AeInterfaceDirectSink(BlockEntity host, Direction side, IPart part,
            InterfaceLogic logic, MEStorage inventory) {
        this.host = host;
        this.side = side;
        this.part = part;
        this.logic = logic;
        this.inventory = inventory;
    }

    static boolean couldOwn(BlockEntity host) {
        return host.getClass() == InterfaceBlockEntity.class || host.getClass() == CableBusBlockEntity.class;
    }

    static AeInterfaceDirectSink bindStorage(BlockEntity host, Direction side) {
        IPart part = null;
        InterfaceLogic logic;
        if (host.getClass() == InterfaceBlockEntity.class) {
            if (!Owners.BLOCK || !DirectPushMachineLookupWitness.verifiedInterface(host.getClass(), null)) return null;
            logic = ((InterfaceBlockEntity) host).getInterfaceLogic();
        } else if (host.getClass() == CableBusBlockEntity.class) {
            var receiver = ((CableBusBlockEntity) host).getPart(side);
            if (!(receiver instanceof InterfaceLogicHost interfacePart) || !knownPart(receiver.getClass())) {
                InfinityRefreshTrace.decline("directPush.nonInterfaceCableFace", receiver);
                return null;
            }
            if (!Owners.PART || !DirectPushMachineLookupWitness.verifiedInterface(host.getClass(), receiver.getClass())) {
                DirectPushRouter.count("directPush.interfaceMethodsUnproven");
                return null;
            }
            part = receiver;
            logic = interfacePart.getInterfaceLogic();
        } else {
            return null;
        }
        if (logic.getClass() != InterfaceLogic.class) return null;
        var inventory = logic.getInventory();
        return inventory == null ? null : new AeInterfaceDirectSink(host, side, part, logic, inventory);
    }

    private static boolean knownPart(Class<?> type) {
        return type == InterfacePart.class || type.getName().equals("com.glodblock.github.extendedae.common.parts.PartExInterface")
                || type.getName().equals("com.glodblock.github.extendedae.common.parts.PartOversizeInterface");
    }

    private static boolean excludesCraftingMachine(BlockEntity host) {
        if (ForgeCapabilityAbsence.excludesOnDirectRoute(host, Capabilities.CRAFTING_MACHINE)) return true;
        DirectPushRouter.count("directPush.interfaceAttachmentUnproven");
        return false;
    }

    @Override public boolean isLive() {
        return isStorageLive() && excludesCraftingMachine(host);
    }

    boolean isStorageLive() {
        return !host.isRemoved() && (part == null || ((CableBusBlockEntity) host).getPart(side) == part)
                && logic.getInventory() == inventory;
    }

    PatternProviderTarget nativeTarget(IActionSource source) {
        if (nativeTarget == null || nativeTarget.source() != source) nativeTarget = new InterfaceTarget(inventory, source);
        return nativeTarget;
    }

    private record InterfaceTarget(MEStorage inventory, IActionSource source) implements PatternProviderTarget {
        @Override public long insert(AEKey key, long amount, Actionable mode) {
            return inventory.insert(key, amount, mode, source);
        }

        @Override public boolean containsPatternInput(Set<AEKey> patternInputs) {
            for (var current : inventory.getAvailableStacks()) {
                if (patternInputs.contains(current.getKey().dropSecondary())) return true;
            }
            return false;
        }
    }

    @Override public boolean matches(KeyCounter[] inputs) { return true; }
    @Override public boolean supports(AEKey key) { return true; }

    @Override public int preview(IPatternDetails pattern, KeyCounter[] inputs, IActionSource source) {
        for (var input : inputs) {
            for (var row : input) {
                if (inventory.insert(row.getKey(), row.getLongValue(), Actionable.SIMULATE, source) == 0) {
                    DirectPushRouter.count("directPush.interfaceRejected");
                    return DirectPushRouter.REJECTED;
                }
            }
        }
        DirectPushRouter.count("directPush.interfaceAccepted");
        return DirectPushRouter.ACCEPTED;
    }

    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        return inventory.insert(key, amount, mode, source);
    }

    private static final class Owners {
        static final boolean BLOCK = inheritsForgeCapability(AENetworkBlockEntity.class);
        static final boolean PART = inheritsForgeCapability(AEBaseBlockEntity.class);

        private static boolean inheritsForgeCapability(Class<?> type) {
            try {
                return type.getMethod("getCapability", Capability.class, Direction.class)
                        .getDeclaringClass() == CapabilityProvider.class;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
