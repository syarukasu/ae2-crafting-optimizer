package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.util.IConfigManager;
import com.syaru.ae2craftingoptimizer.access.PatternProviderTargetAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAePatternProviderAccess;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

/** V2取引へ渡せるPattern Providerと配送先を、状態変更前に検証する。 */
public final class PatternProviderBatchEligibility {
    private PatternProviderBatchEligibility() {
    }

    @Nullable
    public static BatchTarget inspectV2(
            ICraftingProvider provider,
            IPatternDetails pattern,
            Level level) {
        return inspectV2(provider, pattern, level, null);
    }

    @Nullable
    static BatchTarget inspectV2(ICraftingProvider provider, IPatternDetails pattern, Level level,
            CraftingInputObservations observations) {
        if (!ACOConfig.enableTransactionalBatchingV2()) {
            return null;
        }
        if (provider == null
                || pattern == null
                || level == null
                || !(provider instanceof PatternProviderTargetAccess access)
                || !isSafeProcessingPattern(pattern, observations)) {
            return null;
        }

        if (!access.aco$isProviderBlocking()) {
            return null;
        }
        IConfigManager configManager = access.aco$getProviderConfigManager();
        if (configManager == null
                || configManager.getSetting(Settings.LOCK_CRAFTING_MODE) != LockCraftingMode.NONE
                || directionalAdvancedPattern(pattern)) {
            return null;
        }

        BlockEntity providerBlockEntity = access.aco$getProviderBlockEntity();
        Collection<Direction> rawTargets = access.aco$getProviderTargets();
        // V2 owns one unambiguous destination in the same chunk.
        if (providerBlockEntity == null || providerBlockEntity.getLevel() != level
                || rawTargets == null || rawTargets.size() != 1) {
            return null;
        }

        BlockPos providerPos = providerBlockEntity.getBlockPos();
        Direction providerSide = rawTargets.iterator().next();
        BlockPos targetPos = providerPos.relative(providerSide);
        if ((providerPos.getX() >> 4) != (targetPos.getX() >> 4)
                || (providerPos.getZ() >> 4) != (targetPos.getZ() >> 4)) {
            return null;
        }

        BlockEntity target = level.getBlockEntity(targetPos);
        Direction targetSide = providerSide.getOpposite();
        if (target == null || CraftingMachineAdmission.probe(provider, level, targetPos, targetSide, target)) {
            return null;
        }
        return new BatchTarget(providerSide, targetSide, target, true);
    }

    private static boolean isSafeProcessingPattern(IPatternDetails pattern, CraftingInputObservations observations) {
        if (!pattern.supportsPushInputsToExternalInventory()) {
            return false;
        }
        // 各入力が単一候補かつ返却物なしであることを証明する。
        var inputs = observations == null ? pattern.getInputs() : observations.inputs();
        for (IPatternDetails.IInput input : inputs) {
            long multiplier = observations == null ? input.getMultiplier() : observations.multiplier(input);
            if (multiplier <= 0 || !hasOneConsumableInput(input, observations)) {
                return false;
            }
        }
        // 宣言出力が正の数量だけで構成されることを証明する。
        var outputs = observations == null ? pattern.getOutputs() : observations.outputs();
        for (var output : outputs) {
            if (output.amount() <= 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasOneConsumableInput(IPatternDetails.IInput input, CraftingInputObservations observations) {
        var possibleInputs = observations == null ? input.getPossibleInputs() : observations.possibleInputs(input);
        if (possibleInputs.length != 1) {
            return false;
        }
        // 単一候補でも触媒・容器返却を含む入力はV2へ渡さない。
        for (var possibleInput : possibleInputs) {
            if (possibleInput.amount() <= 0 || (observations == null ? input.getRemainingKey(possibleInput.what())
                    : observations.remainder(input, possibleInput.what())) != null) {
                return false;
            }
        }
        return true;
    }

    private static boolean directionalAdvancedPattern(IPatternDetails pattern) {
        return ModList.get().isLoaded("advanced_ae")
                && AdvancedAePatternProviderAccess.hasDirectionalInputs(pattern);
    }

    public record BatchTarget(
            Direction providerSide,
            Direction targetSide,
            BlockEntity target,
            boolean deterministicTarget) {
    }
}
