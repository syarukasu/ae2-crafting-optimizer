package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import java.util.Set;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", remap = false)
public abstract class InsaneAeFixedTemplateMixin {
    @Redirect(method = "getValidTemplates", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/execution/CraftingCpuHelper;getValidItemTemplates("
                    + "Lappeng/crafting/inv/ICraftingInventory;Lappeng/api/crafting/IPatternDetails$IInput;"
                    + "Lnet/minecraft/world/level/Level;)Ljava/lang/Iterable;"), require = 2, allow = 2)
    private static Iterable<InputTemplate> aco$fixedProcessingTemplate(ICraftingInventory inventory,
            IPatternDetails.IInput input, Level level) {
        if (OrderedExecutionFeatures.crafting() && QuantumOwner.VERIFIED) {
            var prepared = CraftingExecutionTemplates.fixedQuantumTemplates(inventory, input, level);
            if (prepared != null) return prepared;
        }
        return CraftingCpuHelper.getValidItemTemplates(inventory, input, level);
    }

    private static final class QuantumOwner {
        private static final String TEMPLATE = "ae2_crafting_optimizer.mixins.json:InsaneAeFixedTemplateMixin";
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(
                "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", Set.of(TEMPLATE),
                Set.of(TEMPLATE, "ae2_crafting_optimizer.mixins.json:InsaneAeBulkProviderScanMixin"));
    }
}
