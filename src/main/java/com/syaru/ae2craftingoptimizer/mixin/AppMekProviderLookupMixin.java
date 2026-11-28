package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.util.BlockApiCache;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Retain Applied Mekanistics' native form and capability order during provider lookups. */
@Pseudo
@Mixin(targets = "me.ramidzkh.mekae2.ae2.stack.MekanismExternalStorageStrategy", remap = false)
public abstract class AppMekProviderLookupMixin implements ProviderBlockObservation.ChemicalStrategy {
    @Redirect(method = "createWrapper", at = @At(value = "INVOKE",
            target = "Lappeng/util/BlockApiCache;find(Lnet/minecraft/core/Direction;)Ljava/lang/Object;"),
            require = 1, allow = 1)
    private Object aco$findLiveChemicalForm(BlockApiCache<?> cache, Direction side) {
        return ProviderBlockObservation.findChemical((ExternalStorageStrategy) (Object) this, cache, side);
    }
}
