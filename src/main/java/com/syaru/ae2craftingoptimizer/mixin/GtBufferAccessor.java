package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import com.google.common.collect.BiMap;
import com.syaru.ae2craftingoptimizer.compat.GtBufferAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** GTCEu's ME pattern buffer's slot of each pattern, for its batch port ({@link GtBufferAccess}). */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine", remap = false)
public interface GtBufferAccessor extends GtBufferAccess {
    @Override
    @Accessor("detailsSlotMap")
    BiMap<IPatternDetails, ?> aco$gtSlots();
}
