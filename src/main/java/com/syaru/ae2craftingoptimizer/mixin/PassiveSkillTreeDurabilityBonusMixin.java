package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.access.PassiveSkillTreeDurabilityBonusAccess;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "daripher.skilltree.skill.bonus.item.ItemDurabilityBonus", remap = false)
public abstract class PassiveSkillTreeDurabilityBonusMixin implements PassiveSkillTreeDurabilityBonusAccess {
    @Shadow public abstract AttributeModifier.Operation getOperation();
    @Shadow public abstract float getAmount();

    @Override
    public AttributeModifier.Operation aco$durabilityOperation() {
        return getOperation();
    }

    @Override
    public float aco$durabilityAmount() {
        return getAmount();
    }
}
