package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.util.IConfigManager;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.batch.CountedPatternBatchTarget;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.CountedItemCapacity;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import com.syaru.ae2craftingoptimizer.optimization.CraftingMachineAdmission;
import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderLogicCountedTargetMixin implements CountedPatternBatchTarget {
    @Shadow @Final private PatternProviderLogicHost host;
    @Shadow @Final private IManagedGridNode mainNode;
    @Shadow @Final private List<IPatternDetails> patterns;
    @Shadow public abstract IConfigManager getConfigManager();
    @Shadow public abstract LockCraftingMode getCraftingLockedReason();
    @Shadow public abstract boolean isBlocking();
    @Shadow private Set<Direction> getActiveSides() { throw new AssertionError(); }
    @Shadow private PatternProviderTarget findAdapter(Direction side) { throw new AssertionError(); }

    @Override
    public boolean aco$supportsCountedPattern(IPatternDetails pattern) {
        return CountedNativeContracts.nativeProvider(this) && CountedNativeContracts.usesDefaultInputPush(pattern);
    }

    @Override
    public long aco$countedExecutionLimit(IPatternDetails pattern, Map<AEKey, BigInteger> inputs, long offered) {
        if (!CountedNativeContracts.nativeProvider(this)
                || !CountedNativeContracts.defaultExternalPush(pattern)) return -1;
        var provider = (ICraftingProvider) (Object) this;
        if (offered <= 0 || CraftingMachineAdmission.providerBusy(provider) || !mainNode.isActive() || !patterns.contains(pattern)
                || getCraftingLockedReason() != LockCraftingMode.NONE) return 0;
        // #242: never batch across a boundary that native dispatch checks after each recipe.
        if (isBlocking() || getConfigManager().getSetting(Settings.LOCK_CRAFTING_MODE) != LockCraftingMode.NONE)
            return Math.min(1, offered);
        var be = host.getBlockEntity();
        var level = be.getLevel();
        var sides = getActiveSides();
        if (sides.size() > 1) return Math.min(1, offered);
        long safe = offered;
        boolean found = false;
        for (var direction : sides) {
            var pos = be.getBlockPos().relative(direction);
            var adjacent = level.getBlockEntity(pos);
            var side = direction.getOpposite();
            if (CraftingMachineAdmission.probe(provider, level, pos, side, adjacent)) return -1;
            var adapter = findAdapter(direction);
            if (adapter == null) continue;
            long room;
            if (inputs.size() == 1) {
                var entry = inputs.entrySet().iterator().next();
                long requested = entry.getValue().multiply(BigInteger.valueOf(offered))
                        .min(BigInteger.valueOf(Long.MAX_VALUE)).longValueExact();
                long accepted = adapter.insert(entry.getKey(), requested, Actionable.SIMULATE);
                if (accepted < 0) return -1;
                room = BigInteger.valueOf(accepted).divide(entry.getValue())
                        .min(BigInteger.valueOf(offered)).longValueExact();
            } else {
                if (adjacent == null) return -1;
                if (adjacent.getCapability(appeng.capabilities.Capabilities.STORAGE, side).isPresent()) return -1;
                var handler = adjacent.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER, side).orElse(null);
                room = CountedItemCapacity.limit(handler, inputs, offered);
                if (room < 0) return -1;
            }
            // Native admission accepts a positive prefix of each input and may queue the rest.
            // No complete copy fitting is not proof that ordinary delivery is blocked.
            if (room == 0) return -1;
            safe = Math.min(safe, room);
            found = true;
        }
        return found ? safe : 0;
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7702_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            require = 0, allow = 1)
    private BlockEntity aco$firstMachineBlock(Level level, BlockPos pos) {
        return ((Object) this).getClass() == PatternProviderLogic.class ? ProviderBlockObservation.initialProviderBlock(level, pos)
                : level.getBlockEntity(pos);
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            require = 0, allow = 1)
    private BlockEntity aco$firstMappedMachineBlock(Level level, BlockPos pos) {
        return aco$firstMachineBlock(level, pos);
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lappeng/api/implementations/blockentities/ICraftingMachine;of("
                    + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;"
                    + "Lnet/minecraft/world/level/block/entity/BlockEntity;)"
                    + "Lappeng/api/implementations/blockentities/ICraftingMachine;"), require = 1)
    private ICraftingMachine aco$useObservedMachine(Level level, BlockPos pos, Direction side, BlockEntity target) {
        var provider = (ICraftingProvider) (Object) this;
        ICraftingMachine machine;
        if (target != null && provider.getClass() == PatternProviderLogic.class && OrderedExecutionFeatures.crafting()) {
            var scope = OrderedBalmDispatch.currentScope();
            var previous = scope.enter(OrderedBalmDispatch.Lookup.MACHINE);
            try {
                machine = CraftingMachineAdmission.nativeMachine(provider, level, pos, side, target);
            } finally {
                scope.restore(previous);
            }
        } else {
            machine = CraftingMachineAdmission.nativeMachine(provider, level, pos, side, target);
        }
        if (this instanceof ProviderBlockObservation.InitialTarget observation) {
            observation.aco$observeAdapterCandidate(target == null);
        }
        return machine;
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lappeng/api/implementations/blockentities/ICraftingMachine;acceptsPlans()Z"), require = 1)
    private boolean aco$useObservedMachineAcceptance(ICraftingMachine machine) {
        return CraftingMachineAdmission.nativeAcceptsPlans((ICraftingProvider) (Object) this, machine);
    }
}
