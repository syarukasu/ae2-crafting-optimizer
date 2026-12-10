package com.syaru.ae2craftingoptimizer.client;

import appeng.client.gui.widgets.ConfirmableTextField;
import appeng.client.gui.widgets.NumberEntryWidget;
import appeng.core.localization.GuiText;
import com.syaru.ae2craftingoptimizer.order.AmountExpression;
import com.syaru.ae2craftingoptimizer.order.AmountText;
import com.syaru.ae2craftingoptimizer.order.OrderAmounts;
import java.math.BigInteger;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * AE2's number entry widget as ACO's exact craft amount field: the whole text is an expression
 * ({@link AmountExpression}) of any order up to {@code 10^1024}; validation, the step buttons and the
 * mouse wheel work on the exact amount, never on AE2's long.
 */
public final class BigAmountWidgets {
    private BigAmountWidgets() {
    }

    public static void enable(NumberEntryWidget widget) {
        if (widget instanceof BigAmountField field) {
            field.aco$setBigState(new BigAmountState());
            access(widget).aco$textField().setMaxLength(AmountExpression.MAX_CHARACTERS);
            validate(widget);
        }
    }

    /** The widget's fields, through ACO's accessor mixin. */
    static NumberEntryAccess access(NumberEntryWidget widget) {
        if (widget instanceof NumberEntryAccess access) {
            return access;
        }
        throw new IllegalStateException("ACO's NumberEntryWidget accessor is not applied");
    }

    /** The field's order in internal units, or null when the text is not one or the field is AE2's own. */
    public static BigInteger amount(NumberEntryWidget widget) {
        BigAmountState state = widget instanceof BigAmountField field ? field.aco$bigState() : null;
        if (state == null) {
            return null;
        }
        NumberEntryAccess access = access(widget);
        return state.amount(access.aco$textField().getValue(), access.aco$format(), access.aco$type().amountPerUnit());
    }

    /** In place of AE2's validation: the text color, and the exact amount or AE2's invalid-number text. */
    public static void validate(NumberEntryWidget widget) {
        NumberEntryAccess access = access(widget);
        BigInteger amount = amount(widget);
        ConfirmableTextField field = access.aco$textField();
        field.setTextColor(amount != null ? access.aco$normalColor() : access.aco$errorColor());
        Component line = amount != null
                ? Component.literal("= " + AmountText.readable(AmountText.units(amount, access.aco$type().amountPerUnit())))
                : GuiText.InvalidNumber.text();
        field.setTooltipMessage(List.of(line));
    }

    /** In place of AE2's step buttons: steps whole display units, at least one, keeping a leading {@code =}. */
    public static void addQty(NumberEntryWidget widget, long delta) {
        BigInteger unit = BigInteger.valueOf(access(widget).aco$type().amountPerUnit());
        BigInteger current = amount(widget);
        BigInteger base = current == null ? BigInteger.ZERO : current;
        BigInteger next = base.add(unit.multiply(BigInteger.valueOf(delta)));
        if (base.equals(unit) && delta > 0 && delta % 10 == 0) {
            next = next.subtract(unit);
        }
        next = next.max(unit);
        if (OrderAmounts.isOrder(next)) {
            setAmount(widget, next);
        }
    }

    /** Writes {@code amount} (internal units) into the field in display units, keeping a leading {@code =}. */
    public static void setAmount(NumberEntryWidget widget, BigInteger amount) {
        NumberEntryAccess access = access(widget);
        ConfirmableTextField field = access.aco$textField();
        String prefix = field.getValue().startsWith("=") ? "=" : "";
        field.setValue(prefix + access.aco$format().format(AmountText.units(amount, access.aco$type().amountPerUnit())));
        field.moveCursorToEnd(false);
        field.setHighlightPos(0);
    }
}
