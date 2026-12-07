package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = {"net.minecraftforge.common.capabilities.CapabilityProvider",
        "net.minecraftforge.common.capabilities.CapabilityDispatcher",
        "appeng.init.InitCapabilities$1",
        "net.fabricmc.fabric.impl.transfer.compat.TransferApiForgeCompat$1",
        "com.gregtechceu.gtceu.api.capability.compat.EUToFEProvider",
        "com.glodblock.github.appflux.AppFlux$1",
        "me.ramidzkh.mekae2.AppliedMekanistics$1",
        "org.cyclops.integratedmekanism.capability.recipehandler.MekanismCapabilityLoader$3$1",
        "com.moakiee.thunderbolt.core.eject.EjectEndpointIndex"}, remap = false)
public abstract class DirectPushForgeLookupMixin {}
