package com.syaru.ae2craftingoptimizer.mixin.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.runtime.bulk.Repeats;
import it.unimi.dsi.fastutil.objects.Object2LongOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where GTCEu's ME pattern buffer adds what it is pushed: as many times over as the push is for ({@link Repeats}). */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine$InternalSlot", remap = false)
public abstract class GtBufferSlotMixin {
    @Shadow
    @Final
    private Object2LongOpenCustomHashMap<ItemStack> itemInventory;
    @Shadow
    @Final
    private Object2LongOpenHashMap<FluidStack> fluidInventory;

    @Inject(method = "pushPattern", at = @At("HEAD"), cancellable = true, require = 1)
    void aco$begin(IPatternDetails details, KeyCounter[] inputs, CallbackInfo ci) {
        if (!Repeats.begin(inputs, this::aco$stored)) {
            ci.cancel();
        }
    }

    @ModifyVariable(method = "add", at = @At("HEAD"), argsOnly = true, require = 1)
    long aco$times(long amount) {
        return amount * Repeats.times();
    }

    @Inject(method = "pushPattern", at = @At("RETURN"), require = 1)
    void aco$end(IPatternDetails details, KeyCounter[] inputs, CallbackInfo ci) {
        Repeats.end();
    }

    /** What the slot holds of {@code key}, by the stacks its own {@code add} counts by. */
    @Unique
    private long aco$stored(AEKey key) {
        if (key instanceof AEItemKey item) {
            return itemInventory.getLong(item.toStack());
        }
        return key instanceof AEFluidKey fluid ? fluidInventory.getLong(fluid.toStack(1)) : 0L;
    }
}
