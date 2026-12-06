package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputObservations;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Execution-only allocation reduction; standalone planner enumeration is unchanged. */
@Mixin(value = CraftingCpuHelper.class, remap = false)
public class CraftingCpuHelperExecutionMixin {
    @Redirect(method = "extractPatternInputs", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/execution/CraftingCpuHelper;getValidItemTemplates(Lappeng/crafting/inv/ICraftingInventory;Lappeng/api/crafting/IPatternDetails$IInput;Lnet/minecraft/world/level/Level;)Ljava/lang/Iterable;"),
            require = 1)
    private static Iterable<InputTemplate> aco$executionTemplates(ICraftingInventory inventory,
            IPatternDetails.IInput input, Level level, IPatternDetails details, ICraftingInventory source,
            Level world, KeyCounter expected, KeyCounter containers) {
        var extraction = CraftingInputObservations.current(details, source, expected);
        return extraction != null || ACOConfig.enableNativeExecutionQueries()
                ? CraftingExecutionTemplates.forExecutionLoop(inventory, input, level, extraction)
                : CraftingCpuHelper.getValidItemTemplates(inventory, input, level);
    }

    @Redirect(method = "extractPatternInputs", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails;getInputs()[Lappeng/api/crafting/IPatternDetails$IInput;"),
            require = 1)
    private static IPatternDetails.IInput[] aco$executionInputs(IPatternDetails pattern,
            IPatternDetails details, ICraftingInventory inventory, Level level,
            KeyCounter expected, KeyCounter containers) {
        var extraction = CraftingInputObservations.current(details, inventory, expected);
        return extraction == null ? pattern.getInputs() : extraction.inputs();
    }

    @Redirect(method = "extractPatternInputs", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails;getOutputs()[Lappeng/api/stacks/GenericStack;"),
            require = 1)
    private static GenericStack[] aco$executionOutputs(IPatternDetails pattern,
            IPatternDetails details, ICraftingInventory inventory, Level level,
            KeyCounter expected, KeyCounter containers) {
        var extraction = CraftingInputObservations.current(details, inventory, expected);
        return extraction == null ? pattern.getOutputs() : extraction.outputs();
    }

    @Redirect(method = "extractPatternInputs", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails$IInput;getMultiplier()J"), require = 1)
    private static long aco$executionMultiplier(IPatternDetails.IInput input,
            IPatternDetails details, ICraftingInventory inventory, Level level,
            KeyCounter expected, KeyCounter containers) {
        var extraction = CraftingInputObservations.current(details, inventory, expected);
        return extraction == null ? input.getMultiplier() : extraction.multiplier(input);
    }

    @Redirect(method = "extractPatternInputs", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails$IInput;getRemainingKey("
                    + "Lappeng/api/stacks/AEKey;)Lappeng/api/stacks/AEKey;"), require = 1)
    private static AEKey aco$executionRemainder(IPatternDetails.IInput input, AEKey key,
            IPatternDetails details, ICraftingInventory inventory, Level level,
            KeyCounter expected, KeyCounter containers) {
        var extraction = CraftingInputObservations.current(details, inventory, expected);
        return extraction == null ? input.getRemainingKey(key) : extraction.remainder(input, key);
    }
}

