package com.syaru.ae2craftingoptimizer.access;

import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/** Read-only access to the inspected Passive Skill Tree durability bonus. */
public interface PassiveSkillTreeDurabilityBonusAccess {
    AttributeModifier.Operation aco$durabilityOperation();
    float aco$durabilityAmount();
}
