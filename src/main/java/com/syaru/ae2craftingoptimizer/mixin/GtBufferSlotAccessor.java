package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.GtSlotAccess;
import it.unimi.dsi.fastutil.objects.Object2LongOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** One internal slot of GTCEu's ME pattern buffer, for the buffer's batch port ({@link GtSlotAccess}). */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine$InternalSlot",
        remap = false)
public interface GtBufferSlotAccessor extends GtSlotAccess {
    @Override
    @Accessor("itemInventory")
    Object2LongOpenCustomHashMap<ItemStack> aco$gtItems();

    @Override
    @Accessor("fluidInventory")
    Object2LongOpenHashMap<FluidStack> aco$gtFluids();

    @Override
    @Invoker("onContentsChanged")
    void aco$gtChanged();
}
