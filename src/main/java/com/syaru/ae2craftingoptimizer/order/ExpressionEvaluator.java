/*
 * Expression grammar and shunting-yard precedence adapted from
 * Applied Energistics 2 MathExpressionParser, Copyright (c) TeamAppliedEnergistics.
 * Distributed under the GNU Lesser General Public License, version 3 or later.
 */
package com.syaru.ae2craftingoptimizer.order;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.ParsePosition;
import java.util.ArrayDeque;

/**
 * One evaluation of a craft amount expression with exact fractions: numbers in the field's own decimal
 * format with an optional exponent ({@code 1e21}, {@code 1E+21}, {@code 2.5e-3}), {@code + - * / ^},
 * parentheses and unary signs. {@code ^} binds tightest, then unary minus, then {@code * /}, then
 * {@code + -}; equal precedence associates to the left, as in ACO 1.x and 2.x.
 */
final class ExpressionEvaluator {
    private static final char UNARY_MINUS = 'u';
    private static final char OPEN = '(';
    private static final String BINARY = "+-*/^";
    /** The longest exponent suffix read, in digits; larger powers are out of range anyway. */
    private static final int EXPONENT_DIGITS = 5;

    private final String text;
    private final DecimalFormat format;
    private final ArrayDeque<Fraction> numbers = new ArrayDeque<>();
    private final ArrayDeque<Character> operators = new ArrayDeque<>();
    private int index;
    private boolean operand = true;

    ExpressionEvaluator(String text, DecimalFormat format) {
        this.text = text;
        this.format = format;
    }

    /**
     * The exact value, or null when the text is not an expression. A value out of the fraction's range
     * throws {@link IllegalArgumentException} or {@link ArithmeticException}.
     */
    Fraction evaluate() {
        while (index < text.length()) {
            if (!step(text.charAt(index))) {
                return null;
            }
        }
        if (operand) {
            return null;
        }
        while (!operators.isEmpty()) {
            apply(operators.pop());
        }
        return numbers.size() == 1 ? numbers.pop() : null;
    }

    private boolean step(char current) {
        if (Character.isWhitespace(current)) {
            index++;
            return true;
        }
        return operand ? operandStep(current) : operatorStep(current);
    }

    private boolean operandStep(char current) {
        if (current == OPEN || current == '-') {
            operators.push(current == OPEN ? OPEN : UNARY_MINUS);
            index++;
            return true;
        }
        if (current == '+') {
            index++;
            return true;
        }
        return number();
    }

    private boolean operatorStep(char current) {
        index++;
        if (current == ')') {
            return close();
        }
        if (BINARY.indexOf(current) < 0) {
            return false;
        }
        while (!operators.isEmpty() && operators.peek() != OPEN
                && precedence(operators.peek()) <= precedence(current)) {
            apply(operators.pop());
        }
        operators.push(current);
        operand = true;
        return true;
    }

    private boolean close() {
        while (!operators.isEmpty() && operators.peek() != OPEN) {
            apply(operators.pop());
        }
        if (operators.isEmpty()) {
            return false;
        }
        operators.pop();
        return true;
    }

    private boolean number() {
        ParsePosition position = new ParsePosition(index);
        Object parsed = format.parse(text, position);
        if (!(parsed instanceof BigDecimal decimal) || position.getIndex() <= index) {
            return false;
        }
        index = position.getIndex();
        numbers.push(Fraction.decimal(decimal).scaleByPowerOfTen(exponent()));
        operand = false;
        return true;
    }

    /**
     * The exponent of an {@code e}/{@code E} suffix the decimal format left ({@code e21}, {@code E+21},
     * {@code e-3}), consumed; 0 when there is none, which leaves the {@code e} to fail as an operator.
     */
    private int exponent() {
        if (index >= text.length() || Character.toLowerCase(text.charAt(index)) != 'e') {
            return 0;
        }
        int digits = afterSign(index + 1);
        int end = afterDigits(digits);
        if (end == digits) {
            return 0;
        }
        if (end - digits > EXPONENT_DIGITS) {
            throw new IllegalArgumentException("exponent out of range");
        }
        int exponent = Integer.parseInt(text.substring(index + 1, end));
        index = end;
        return exponent;
    }

    private int afterSign(int at) {
        boolean signed = at < text.length() && (text.charAt(at) == '+' || text.charAt(at) == '-');
        return signed ? at + 1 : at;
    }

    private int afterDigits(int at) {
        int end = at;
        while (end < text.length() && text.charAt(end) >= '0' && text.charAt(end) <= '9') {
            end++;
        }
        return end;
    }

    private static int precedence(char operator) {
        return switch (operator) {
            case '^' -> -1;
            case UNARY_MINUS -> 0;
            case '*', '/' -> 1;
            case '+', '-' -> 2;
            default -> throw new IllegalArgumentException("unmatched bracket");
        };
    }

    private void apply(char operator) {
        Fraction right = pop();
        if (operator == UNARY_MINUS) {
            numbers.push(right.negate());
            return;
        }
        numbers.push(binary(operator, pop(), right));
    }

    private Fraction pop() {
        if (numbers.isEmpty()) {
            throw new IllegalArgumentException("missing operand");
        }
        return numbers.pop();
    }

    private static Fraction binary(char operator, Fraction left, Fraction right) {
        return switch (operator) {
            case '+' -> left.add(right);
            case '-' -> left.add(right.negate());
            case '*' -> left.multiply(right);
            case '/' -> left.divide(right);
            case '^' -> left.pow(right);
            default -> throw new IllegalArgumentException("unmatched bracket");
        };
    }
}
