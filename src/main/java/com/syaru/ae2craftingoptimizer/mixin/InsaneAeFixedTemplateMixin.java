package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ExecutionRouteOwners;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", remap = false)
public abstract class InsaneAeFixedTemplateMixin {
    @Inject(method = "getValidTemplates", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void aco$fixedProcessingTemplate(ListCraftingInventory inventory,
            IPatternDetails.IInput input, Level level, boolean includeDeclared,
            CallbackInfoReturnable<Iterable<InputTemplate>> cir) {
        if (OrderedExecutionFeatures.crafting() && ExecutionRouteOwners.quantumTemplates()) {
            var prepared = CraftingExecutionTemplates.fixedQuantumTemplates(inventory, input, level, includeDeclared);
            if (prepared != null) cir.setReturnValue(prepared);
        }
    }

    @Redirect(method = "extractInputs", at = @At(value = "INVOKE", target =
            "Lappeng/crafting/execution/CraftingCpuHelper;extractTemplates(Lappeng/crafting/inv/ICraftingInventory;Lappeng/crafting/execution/InputTemplate;J)J"),
            require = 1, allow = 1)
    private static long aco$debitLocalTemplates(ICraftingInventory source, InputTemplate template, long copies,
            @Coerce Object job, IPatternDetails pattern, ListCraftingInventory inventory,
            Level level, long times, boolean network, KeyCounter waiting) {
        if (OrderedExecutionFeatures.crafting() && ExecutionRouteOwners.quantumTemplates()
                && source instanceof NativeCraftingExtractionAccess nativeSource
                && source.getClass() == ListCraftingInventory.class
                && level instanceof ServerLevel server && server.getServer().isSameThread()
                && CraftingMaterialFlowOwnership.orderedItemMutationConfirmed()) {
            long count = nativeSource.aco$extractOrderedItemTemplates(template.key(), template.amount(), copies);
            if (count != NativeCraftingExtractionAccess.NOT_HANDLED) return count;
        }
        return CraftingCpuHelper.extractTemplates(source, template, copies);
    }

}
