package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalAdmission;
import com.syaru.ae2craftingoptimizer.mekanism.OrderedChemicalTransfer;
import mekanism.api.Action;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.ISidedChemicalHandler;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.proxy.ProxyHandler;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.proxy.ProxyChemicalHandler", remap = false)
public abstract class OrderedChemicalTransferMixin<C extends Chemical<C>, S extends ChemicalStack<C>>
        extends ProxyHandler implements MekanismChemicalAdmission.Proxy {
    @Shadow @Final private ISidedChemicalHandler<C, S> sidedHandler;

    protected OrderedChemicalTransferMixin(Direction side, IHolder holder) {
        super(side, holder);
    }

    @Override public boolean aco$ownsChemicalPreview() {
        return MekanismChemicalAdmission.owns(sidedHandler);
    }

    @Override
    @SuppressWarnings("unchecked")
    public long aco$previewChemical(ChemicalStack<?> stack) {
        return readOnly || readOnlyInsert.getAsBoolean() ? stack.getAmount()
                : MekanismChemicalAdmission.remaining(sidedHandler, (S) stack, side);
    }

    @Override
    @SuppressWarnings("unchecked")
    public long aco$liveChemicalRoom(ChemicalStack<?> stack) {
        return readOnly || readOnlyInsert.getAsBoolean() ? 0
                : MekanismChemicalAdmission.readLive(sidedHandler, (S) stack, side);
    }

    @Redirect(method = "insertChemical(Lmekanism/api/chemical/ChemicalStack;Lmekanism/api/Action;)"
            + "Lmekanism/api/chemical/ChemicalStack;", at = @At(value = "INVOKE", target =
            "Lmekanism/api/chemical/ISidedChemicalHandler;insertChemical("
                + "Lmekanism/api/chemical/ChemicalStack;Lnet/minecraft/core/Direction;Lmekanism/api/Action;)"
                + "Lmekanism/api/chemical/ChemicalStack;"), require = 1, allow = 1)
    private S aco$insertNativeTankOrder(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side, Action action) {
        return OrderedExecutionFeatures.crafting()
                ? OrderedChemicalTransfer.insert(handler, offered, side, action)
                : handler.insertChemical(offered, side, action);
    }
}
