package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = {"appeng.helpers.patternprovider.PatternProviderTargetCache$1",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1"}, remap = false)
public abstract class ReceiptTargetMixin implements MekanismPatternReceipt.Target {
    @Shadow(remap = false) @Final private MEStorage val$storage;
    @Unique private boolean aco$privateComposite;
    @Unique private IActionSource aco$source;

    @Override public void aco$privateExternalComposite(IActionSource source) {
        aco$source = source;
        aco$privateComposite = true;
    }
    @Override public MEStorage aco$privateExternalStorage() { return aco$privateComposite ? val$storage : null; }
    @Override public IActionSource aco$receiptSource() { return aco$source; }
    @Override public MEStorage aco$traceStorage() { return val$storage; }
}
