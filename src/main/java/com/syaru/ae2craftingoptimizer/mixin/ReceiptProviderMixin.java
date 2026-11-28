package com.syaru.ae2craftingoptimizer.mixin;

import appeng.helpers.patternprovider.PatternProviderLogic;
import org.spongepowered.asm.mixin.Mixin;

/** The plugin rewrites the single simulation call in the fully merged provider. */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class ReceiptProviderMixin {}
