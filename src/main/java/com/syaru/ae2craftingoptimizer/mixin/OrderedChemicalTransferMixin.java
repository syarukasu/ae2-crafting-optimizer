package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.OrderedChemicalTransfer;
import mekanism.api.Action;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.ISidedChemicalHandler;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.proxy.ProxyChemicalHandler", remap = false)
public abstract class OrderedChemicalTransferMixin {
    @Redirect(method = "insertChemical(Lmekanism/api/chemical/ChemicalStack;Lmekanism/api/Action;)"
            + "Lmekanism/api/chemical/ChemicalStack;", at = @At(value = "INVOKE", target =
            "Lmekanism/api/chemical/ISidedChemicalHandler;insertChemical("
                + "Lmekanism/api/chemical/ChemicalStack;Lnet/minecraft/core/Direction;Lmekanism/api/Action;)"
                + "Lmekanism/api/chemical/ChemicalStack;"), require = 1, allow = 1)
    private <C extends Chemical<C>, S extends ChemicalStack<C>> S aco$insertNativeTankOrder(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side, Action action) {
        return OrderedExecutionFeatures.crafting()
                ? OrderedChemicalTransfer.insert(handler, offered, side, action)
                : handler.insertChemical(offered, side, action);
    }
}
