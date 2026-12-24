package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.FactoryInputs;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A Mekanism factory's input validity, answered from {@link FactoryInputs} when this generation of Mekanism's recipe
 * caches already answered the same plain stack (item and count) for the same factory class and type; otherwise
 * Mekanism answers and the answer is kept.
 */
@Pseudo
@Mixin(targets = {"mekanism.common.tile.factory.TileEntityItemStackToItemStackFactory",
    "mekanism.common.tile.factory.TileEntityItemStackGasToItemStackFactory",
    "mekanism.common.tile.factory.TileEntityCombiningFactory",
    "mekanism.common.tile.factory.TileEntityMetallurgicInfuserFactory",
    "mekanism.common.tile.factory.TileEntitySawingFactory"}, remap = false)
public abstract class MekInputCacheMixin {
    @Inject(method = "isValidInputItem", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$known(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        byte known = FactoryInputs.known(this, stack);
        if (known != FactoryInputs.UNKNOWN) {
            result.setReturnValue(known == FactoryInputs.VALID);
        }
    }

    @Inject(method = "isValidInputItem", at = @At("RETURN"), require = 0)
    void aco$learn(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        FactoryInputs.learn(this, stack, result.getReturnValueZ());
    }
}
