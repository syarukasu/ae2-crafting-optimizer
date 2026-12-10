package com.syaru.ae2craftingoptimizer.mixin;

import appeng.client.gui.NumberEntryType;
import appeng.client.gui.widgets.ConfirmableTextField;
import appeng.client.gui.widgets.NumberEntryWidget;
import com.syaru.ae2craftingoptimizer.client.NumberEntryAccess;
import java.text.DecimalFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read access to AE2's number entry widget, for ACO's exact craft amount field. */
@Mixin(value = NumberEntryWidget.class, remap = false)
public interface NumberEntryWidgetAccessor extends NumberEntryAccess {
    @Override
    @Accessor("textField")
    ConfirmableTextField aco$textField();

    @Override
    @Accessor("decimalFormat")
    DecimalFormat aco$format();

    @Override
    @Accessor("normalTextColor")
    int aco$normalColor();

    @Override
    @Accessor("errorTextColor")
    int aco$errorColor();

    @Override
    @Accessor("type")
    NumberEntryType aco$type();
}
