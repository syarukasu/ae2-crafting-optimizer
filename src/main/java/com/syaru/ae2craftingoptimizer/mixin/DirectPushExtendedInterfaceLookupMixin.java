package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = {"com.glodblock.github.extendedae.common.parts.PartExInterface",
        "com.glodblock.github.extendedae.common.parts.PartOversizeInterface"}, remap = false)
public abstract class DirectPushExtendedInterfaceLookupMixin {}
