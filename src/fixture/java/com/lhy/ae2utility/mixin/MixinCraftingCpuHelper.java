package com.lhy.ae2utility.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.lhy.ae2utility.card.NbtTearPatternContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The pattern whose inputs AE2 takes. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
@Mixin(value = CraftingCpuHelper.class, remap = false)
public abstract class MixinCraftingCpuHelper {
    @Inject(method = "extractPatternInputs", at = @At("HEAD"))
    private static void utility$begin(IPatternDetails details, ICraftingInventory inventory, Level level, KeyCounter outputs,
            KeyCounter containers, CallbackInfoReturnable<KeyCounter[]> cir) {
        NbtTearPatternContext.enter(details);
    }

    @Inject(method = "extractPatternInputs", at = @At("RETURN"))
    private static void utility$end(CallbackInfoReturnable<KeyCounter[]> cir) {
        NbtTearPatternContext.enter(null);
    }
}
