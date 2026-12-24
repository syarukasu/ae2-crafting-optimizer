package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.ChemicalTargets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Only marks Applied Mekanistics' key: applied when the classes the chemical tank read rests on pass their structural
 * checks and {@code compat.mekanism.tanks} is on, and the capacity model reads chemical tanks only then
 * ({@code ChemicalTargets}). Nothing of the key changes.
 */
@Pseudo
@Mixin(targets = "me.ramidzkh.mekae2.ae2.MekanismKey", remap = false)
public abstract class MekTanksMixin implements ChemicalTargets.Keys {
}
