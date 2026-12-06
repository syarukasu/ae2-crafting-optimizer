package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.misc.InterfaceBlockEntity;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.helpers.InterfaceLogic;
import appeng.parts.misc.InterfacePart;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = {InterfaceBlockEntity.class, CableBusBlockEntity.class, InterfaceLogic.class, InterfacePart.class}, remap = false)
public abstract class DirectPushInterfaceLookupMixin {}
