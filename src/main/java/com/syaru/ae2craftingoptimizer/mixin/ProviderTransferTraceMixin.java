package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class ProviderTransferTraceMixin {
    private static final String INSERT = "Lappeng/helpers/patternprovider/PatternProviderTarget;"
            + "insert(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J";

    @Redirect(method = "lambda$pushPattern$2(Lappeng/helpers/patternprovider/PatternProviderTarget;Lappeng/api/stacks/AEKey;J)V",
            at = @At(value = "INVOKE", target = INSERT), require = 0, allow = 1)
    private long aco$recordProviderInsertion(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        long accepted = target.insert(key, amount, mode);
        ProviderTransferTrace.insert(this, target, key, amount, accepted, "insert");
        return accepted;
    }

    @Redirect(method = "sendStacksOut()Z", at = @At(value = "INVOKE", target = INSERT), require = 0, allow = 1)
    private long aco$recordProviderResend(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        long accepted = target.insert(key, amount, mode);
        ProviderTransferTrace.insert(this, target, key, amount, accepted, "resend");
        return accepted;
    }
}
