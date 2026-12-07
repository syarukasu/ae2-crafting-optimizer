package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.capabilities.Capabilities;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ProviderReceiverContinuation;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Carries a destination observation from batch admission to the ordinary provider call. */
public final class CraftingMachineAdmission {
    private static final ThreadLocal<CraftingMachineAdmission> ACTIVE = new ThreadLocal<>();
    private final ICraftingProvider provider;
    private final BooleanSupplier initialBusy;
    private Observation observation;
    private Observation nativeObservation;
    private boolean failed;

    CraftingMachineAdmission(ICraftingProvider provider, BooleanSupplier initialBusy) {
        this.provider = provider;
        this.initialBusy = initialBusy;
    }

    public static boolean providerBusy(ICraftingProvider provider) {
        var admission = forProvider(provider);
        return admission == null ? provider.isBusy() : admission.initialBusy.getAsBoolean();
    }

    <T> T observe(Supplier<T> action) {
        var previous = ACTIVE.get();
        ACTIVE.set(this);
        try {
            return action.get();
        } finally {
            nativeObservation = null;
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    public static boolean probe(ICraftingProvider provider, Level level, BlockPos pos, Direction side,
            BlockEntity target) {
        var admission = forProvider(provider);
        if (admission == null) {
            var machine = ICraftingMachine.of(level, pos, side, target);
            return machine != null && machine.acceptsPlans();
        }
        var existing = admission.find(level, pos, side, target);
        if (existing != null) return existing.acceptsPlans();
        try {
            var machine = ICraftingMachine.of(level, pos, side, target);
            boolean acceptsPlans = machine != null && machine.acceptsPlans();
            admission.observation = new Observation(level, pos, side, target, machine, acceptsPlans);
            return acceptsPlans;
        } catch (RuntimeException | LinkageError failure) {
            admission.failed = true;
            throw failure;
        }
    }

    public static ICraftingMachine nativeMachine(ICraftingProvider provider, Level level, BlockPos pos,
            Direction side, BlockEntity target) {
        if (OrderedExecutionFeatures.craftingRequested()) ProviderBlockObservation.clearClosedReceiver();
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.observeEndpoint(provider, level, pos, side, target);
        var admission = forProvider(provider);
        if (admission != null) {
            admission.nativeObservation = admission.find(level, pos, side, target);
            if (admission.nativeObservation != null) {
                admission.observation = null;
                return admission.nativeObservation.machine();
            }
        }
        if (provider != null && provider.getClass() == PatternProviderLogic.class
                && target instanceof ProviderBlockObservation.ChemicalReceiver receiver
                && OrderedBalmDispatch.currentScope().isMachineLookup() && FactoryOwner.VERIFIED
                && receiver.aco$hasNoProviderCapability(Capabilities.CRAFTING_MACHINE)) {
            ProviderBlockObservation.offerClosedReceiver(provider, level, pos, side, receiver);
            return null;
        }
        if (provider != null && provider.getClass() == PatternProviderLogic.class
                && OrderedBalmDispatch.currentScope().isMachineLookup()
                && target != null
                && target.getClass() == appeng.blockentity.crafting.MolecularAssemblerBlockEntity.class
                && FactoryOwner.VERIFIED && AssemblerOwner.VERIFIED) {
            return (ICraftingMachine) target;
        }
        var machine = ICraftingMachine.of(level, pos, side, target);
        if (target == null && machine == null && OrderedExecutionFeatures.craftingRequested()
                && ProviderReceiverContinuation.connectsInitialEmptyBlock() && FactoryOwner.VERIFIED) {
            ProviderBlockObservation.confirmEmptyMachine(provider, level, pos, side);
        }
        return machine;
    }

    private static final class FactoryOwner {
        private static final String TYPE = "appeng.api.implementations.blockentities.ICraftingMachine";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2", TYPE.replace('.', '/') + ".class",
                "145343d8cb604eb8c3faad0aca4feec28ea8a6059970aea357f7554aa6f7cab5")
                && ScopedTransformOwners.matchesPhysical(TYPE, Set.of(), Set.of());
    }

    public static boolean usesNativeMachineLookup() { return FactoryOwner.VERIFIED; }

    private static final class AssemblerOwner {
        private static final String TYPE = appeng.blockentity.crafting.MolecularAssemblerBlockEntity.class.getName();
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2", TYPE.replace('.', '/') + ".class",
                "1c8433e1573c7e3d51f72526ef47b70eee252b1629df4fe9084f36877c5d64ec")
                && ScopedTransformOwners.matchesPhysical(TYPE, Set.of(), Set.of());
    }

    public static boolean nativeAcceptsPlans(ICraftingProvider provider, ICraftingMachine machine) {
        var admission = forProvider(provider);
        if (admission != null && admission.nativeObservation != null
                && admission.nativeObservation.machine() == machine) {
            boolean acceptsPlans = admission.nativeObservation.acceptsPlans();
            admission.nativeObservation = null;
            return acceptsPlans;
        }
        return machine.acceptsPlans();
    }

    public static boolean ownsAttempt(ICraftingProvider provider) {
        return forProvider(provider) != null;
    }

    private static CraftingMachineAdmission forProvider(ICraftingProvider provider) {
        var current = ACTIVE.get();
        return current != null && current.provider == provider ? current : null;
    }

    boolean failed() {
        return failed;
    }

    private Observation find(Level level, BlockPos pos, Direction side, BlockEntity target) {
        var observed = observation;
        return observed != null && observed.level() == level && observed.pos().equals(pos)
                && observed.side() == side && observed.target() == target ? observed : null;
    }

    private record Observation(Level level, BlockPos pos, Direction side, BlockEntity target,
            ICraftingMachine machine, boolean acceptsPlans) {}
}
