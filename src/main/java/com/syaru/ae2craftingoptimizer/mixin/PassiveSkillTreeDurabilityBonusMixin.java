package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.access.PassiveSkillTreeDurabilityBonusAccess;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "daripher.skilltree.skill.bonus.item.ItemDurabilityBonus", remap = false)
public abstract class PassiveSkillTreeDurabilityBonusMixin implements PassiveSkillTreeDurabilityBonusAccess {
    @Shadow private AttributeModifier.Operation operation;
    @Shadow private float amount;

    @Override
    public AttributeModifier.Operation aco$durabilityOperation() {
        return operation;
    }

    @Override
    public float aco$durabilityAmount() {
        return amount;
    }
}
