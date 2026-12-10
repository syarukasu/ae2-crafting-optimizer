package com.syaru.ae2craftingoptimizer.mixin;

import appeng.client.gui.widgets.NumberEntryWidget;
import com.syaru.ae2craftingoptimizer.client.BigAmountField;
import com.syaru.ae2craftingoptimizer.client.BigAmountState;
import com.syaru.ae2craftingoptimizer.client.BigAmountWidgets;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Exact amounts for the one number field the craft amount screen enables ({@link BigAmountWidgets}):
 * its validation and step buttons work on the exact order. Every other AE2 number field is unchanged.
 */
@Mixin(value = NumberEntryWidget.class, remap = false)
public abstract class NumberEntryWidgetBigMixin implements BigAmountField {
    @Unique
    private BigAmountState aco$state;

    @Override
    public BigAmountState aco$bigState() {
        return aco$state;
    }

    @Override
    public void aco$setBigState(BigAmountState state) {
        aco$state = state;
    }

    @Inject(method = "validate", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$validateExact(CallbackInfo ci) {
        if (aco$state != null) {
            BigAmountWidgets.validate((NumberEntryWidget) (Object) this);
            ci.cancel();
        }
    }

    @Inject(method = "addQty", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$stepExact(long delta, CallbackInfo ci) {
        if (aco$state != null) {
            BigAmountWidgets.addQty((NumberEntryWidget) (Object) this, delta);
            ci.cancel();
        }
    }
}
