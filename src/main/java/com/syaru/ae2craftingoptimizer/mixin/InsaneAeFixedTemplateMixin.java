package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.execution.InputTemplate;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.CraftingExecutionTemplates;
import java.util.Set;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", remap = false)
public abstract class InsaneAeFixedTemplateMixin {
    @Inject(method = "getValidTemplates", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void aco$fixedProcessingTemplate(ListCraftingInventory inventory,
            IPatternDetails.IInput input, Level level, boolean includeDeclared,
            CallbackInfoReturnable<Iterable<InputTemplate>> cir) {
        if (OrderedExecutionFeatures.crafting() && QuantumOwner.VERIFIED) {
            var prepared = CraftingExecutionTemplates.fixedQuantumTemplates(inventory, input, level, includeDeclared);
            if (prepared != null) cir.setReturnValue(prepared);
        }
    }

    private static final class QuantumOwner {
        private static final String TEMPLATE = "ae2_crafting_optimizer.mixins.json:InsaneAeFixedTemplateMixin";
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(
                "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", Set.of(TEMPLATE),
                Set.of(TEMPLATE, "ae2_crafting_optimizer.mixins.json:InsaneAeBulkProviderScanMixin"));
    }
}
