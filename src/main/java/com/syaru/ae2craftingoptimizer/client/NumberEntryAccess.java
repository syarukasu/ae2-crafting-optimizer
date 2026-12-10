package com.syaru.ae2craftingoptimizer.client;

import appeng.client.gui.NumberEntryType;
import appeng.client.gui.widgets.ConfirmableTextField;
import java.text.DecimalFormat;

/** Read access to AE2's number entry widget, for ACO's exact craft amounts. */
public interface NumberEntryAccess {
    ConfirmableTextField aco$textField();

    DecimalFormat aco$format();

    int aco$normalColor();

    int aco$errorColor();

    NumberEntryType aco$type();
}
