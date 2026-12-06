package com.syaru.ae2craftingoptimizer.mixin;

import com.google.common.collect.ImmutableList;
import com.syaru.ae2craftingoptimizer.access.PassiveSkillTreeDurabilityBonusAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ItemStack.class, priority = 1100, remap = false)
public abstract class PassiveSkillTreeDurabilityReductionMixin {
    // Mixin merges the pinned skilltree helper (priority 1000) before the injection pass.
    @Inject(method = "getDurabilityBonus(Ljava/util/List;Lnet/minecraft/world/entity/ai/attributes/AttributeModifier$Operation;)F",
            at = @At("HEAD"), cancellable = true, require = 0, allow = 1)
    private static void aco$reduceDurabilityBonuses(List<?> bonuses, AttributeModifier.Operation operation,
            CallbackInfoReturnable<Float> cir) {
        if (!ACOConfig.nativeExecutionQueriesEnabled() || bonuses == null
                || (bonuses.getClass() != ArrayList.class && !(bonuses instanceof ImmutableList<?>))) {
            return;
        }
        float base = operation == AttributeModifier.Operation.ADDITION ? 0.0F : 1.0F;
        // ItemHelper produces a new ArrayList, or an empty immutable list when the stack has no tag.
        if (bonuses.isEmpty()) {
            cir.setReturnValue(base);
            return;
        }
        if (bonuses.getClass() != ArrayList.class) return;
        int size = bonuses.size();
        for (int i = 0; i < size; i++) {
            if (!(bonuses.get(i) instanceof PassiveSkillTreeDurabilityBonusAccess)) return;
        }
        boolean found = false;
        float total = 0.0F;
        for (int i = 0; i < size; i++) {
            var bonus = (PassiveSkillTreeDurabilityBonusAccess) bonuses.get(i);
            if (bonus.aco$durabilityOperation() == operation) {
                float amount = bonus.aco$durabilityAmount();
                total = found ? total + amount : amount;
                found = true;
            }
        }
        // The existing stream reduces from its first matched element, then adds the base.
        cir.setReturnValue(base + total);
    }
}
