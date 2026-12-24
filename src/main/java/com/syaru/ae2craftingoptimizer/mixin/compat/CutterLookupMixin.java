package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.machines.CutterInputs;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The two helpers are merged into TileCircuitCutter by AE2 Overclocked before injection. */
@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.tileentities.TileCircuitCutter", remap = false, priority = 900)
public abstract class CutterLookupMixin {
    @Dynamic("moakiee.mixin.MixinCircuitCutterOverclock")
    @ModifyVariable(method = "ae2oc_getField", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    Class<?> aco$fieldOwner(Class<?> value, Class<?> owner, String name) {
        return value == owner && "currentRecipe".equals(name) ? CutterInputs.Owner.declaring(value) : value;
    }

    @Dynamic("moakiee.mixin.MixinCircuitCutterOverclock")
    @ModifyVariable(method = "ae2oc_getMethod", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    Class<?> aco$methodOwner(Class<?> value, Class<?> owner, String name, Class<?>[] args) {
        return value == owner ? CutterInputs.Owner.method(value, name, args) : value;
    }
}
