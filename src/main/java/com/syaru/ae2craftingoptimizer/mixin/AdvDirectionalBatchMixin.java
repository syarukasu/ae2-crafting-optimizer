package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.util.IConfigManager;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.compat.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.AdvTargets;
import com.syaru.ae2craftingoptimizer.runtime.FluidLookup;
import com.syaru.ae2craftingoptimizer.runtime.TankLookup;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import net.pedroksl.advanced_ae.common.patterns.AdvPatternDetails;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * AdvancedAE provider: the steps of its own {@code pushPattern} / {@code pushInputsDirectionally} for a batch
 * of a directional processing pattern ({@code AdvDirectionalBatch}). Its own push is unchanged.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic", remap = false)
public abstract class AdvDirectionalBatchMixin implements AdvDirectionalPort {
    @Shadow
    @Final
    private AdvPatternProviderLogicHost host;
    @Shadow
    @Final
    private IManagedGridNode mainNode;
    @Shadow
    private Direction sendDirection;
    @Shadow
    private HashMap<AEKey, Direction> directionMap;
    @Shadow
    private int roundRobinIndex;
    @Unique
    private final AdvTargets aco$targets = new AdvTargets();

    @Shadow
    public abstract boolean isBusy();

    @Shadow
    public abstract List<IPatternDetails> getAvailablePatterns();

    @Shadow
    public abstract LockCraftingMode getCraftingLockedReason();

    @Shadow
    public abstract boolean isBlocking();

    @Shadow
    public abstract IConfigManager getConfigManager();

    @Shadow
    private Set<Direction> getActiveSides() {
        throw new AssertionError();
    }

    @Shadow
    private PatternProviderTarget findAdapter(Direction side, Direction face) {
        throw new AssertionError();
    }

    @Shadow
    private void addToSendList(AEKey what, long amount) {
        throw new AssertionError();
    }

    @Shadow
    private boolean sendStacksOut() {
        throw new AssertionError();
    }

    @Shadow
    private void onPushPatternSuccess(IPatternDetails details) {
        throw new AssertionError();
    }

    @Override
    public boolean aco$open(IPatternDetails details) {
        return !isBusy() && mainNode.isActive() && getAvailablePatterns().contains(details);
    }

    @Override
    public boolean aco$plain() {
        return getCraftingLockedReason() == LockCraftingMode.NONE && !isBlocking()
                && getConfigManager().getSetting(Settings.LOCK_CRAFTING_MODE) == LockCraftingMode.NONE;
    }

    @Override
    public Set<Direction> aco$activeSides() {
        return getActiveSides();
    }

    @Override
    public boolean aco$machineAt(Direction side) {
        BlockEntity self = host == null ? null : host.getBlockEntity();
        return self == null || aco$machineBeside(self, side);
    }

    /** A crafting machine that accepts plans on side {@code side} of {@code self}; true (fall back) with no level. */
    @Unique
    private static boolean aco$machineBeside(BlockEntity self, Direction side) {
        Level level = self.getLevel();
        if (level == null) {
            return true;
        }
        BlockPos pos = self.getBlockPos().relative(side);
        ICraftingMachine machine = ICraftingMachine.of(level, pos, side.getOpposite(), level.getBlockEntity(pos));
        return machine != null && machine.acceptsPlans();
    }

    @Override
    public PatternProviderTarget aco$adapter(Direction side, Direction face) {
        return findAdapter(side, face);
    }

    @Override
    public int aco$rotation() {
        return roundRobinIndex;
    }

    @Override
    public void aco$queue(AEKey what, long amount) {
        addToSendList(what, amount);
    }

    @Override
    public void aco$finished(IPatternDetails pattern, Direction side, int rotation) {
        onPushPatternSuccess(pattern);
        sendDirection = side;
        directionMap = pattern instanceof AdvPatternDetails adv && adv.directionalInputsSet() ? adv.getDirectionMap() : null;
        sendStacksOut();
        roundRobinIndex = rotation;
    }

    @Override
    public AdvTargets aco$targets() {
        return aco$targets;
    }

    @Override
    public TankLookup aco$tanks() {
        BlockEntity self = host == null ? null : host.getBlockEntity();
        return self == null ? null : new FluidLookup().at(self.getLevel(), self.getBlockPos());
    }
}
