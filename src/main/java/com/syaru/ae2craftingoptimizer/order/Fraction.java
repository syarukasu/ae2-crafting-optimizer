package com.syaru.ae2craftingoptimizer.order;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * An exact fraction for the craft amount field, kept in lowest terms with a positive denominator. Every
 * value stays within {@link #BIT_BUDGET} bits, so an expression cannot allocate an unbounded number: the
 * budget is wide enough for {@code 10^1024} and the intermediates of any order up to it.
 */
public record Fraction(BigInteger numerator, BigInteger denominator) {
    /** The widest numerator or denominator an expression may build. */
    public static final int BIT_BUDGET = 8192;
    /** The largest power of ten an exponent suffix may ask for. */
    public static final int MAX_EXPONENT = 4096;
    public static final Fraction ONE = of(BigInteger.ONE);

    public Fraction {
        if (denominator.signum() == 0) {
            throw new ArithmeticException("division by zero");
        }
        if (denominator.signum() < 0) {
            numerator = numerator.negate();
            denominator = denominator.negate();
        }
        BigInteger gcd = numerator.gcd(denominator);
        if (gcd.signum() > 0) {
            numerator = numerator.divide(gcd);
            denominator = denominator.divide(gcd);
        }
        bounded(numerator);
        bounded(denominator);
    }

    public static Fraction of(BigInteger value) {
        return new Fraction(value, BigInteger.ONE);
    }

    /** The exact value of a parsed decimal, its scale included. */
    public static Fraction decimal(BigDecimal value) {
        int scale = value.scale();
        if (Math.abs((long) scale) > MAX_EXPONENT) {
            throw new IllegalArgumentException("decimal scale out of range");
        }
        return scale < 0
                ? of(value.unscaledValue().multiply(BigInteger.TEN.pow(-scale)))
                : new Fraction(value.unscaledValue(), BigInteger.TEN.pow(scale));
    }

    public int signum() {
        return numerator.signum();
    }

    public boolean isInteger() {
        return denominator.equals(BigInteger.ONE);
    }

    /** The smallest integer not below this value. */
    public BigInteger ceiling() {
        BigInteger[] division = numerator.divideAndRemainder(denominator);
        return division[1].signum() > 0 ? division[0].add(BigInteger.ONE) : division[0];
    }

    public Fraction negate() {
        return new Fraction(numerator.negate(), denominator);
    }

    public Fraction add(Fraction other) {
        return new Fraction(numerator.multiply(other.denominator).add(other.numerator.multiply(denominator)),
                denominator.multiply(other.denominator));
    }

    public Fraction multiply(Fraction other) {
        return new Fraction(numerator.multiply(other.numerator), denominator.multiply(other.denominator));
    }

    public Fraction divide(Fraction other) {
        return multiply(new Fraction(other.denominator, other.numerator));
    }

    /** This value times {@code 10^exponent}, for the {@code e} suffix of a number. */
    public Fraction scaleByPowerOfTen(int exponent) {
        if (Math.abs(exponent) > MAX_EXPONENT) {
            throw new IllegalArgumentException("exponent out of range");
        }
        BigInteger power = BigInteger.TEN.pow(Math.abs(exponent));
        return exponent >= 0 ? multiply(of(power)) : divide(of(power));
    }

    /** This value raised to a non-negative integer power that keeps it within the bit budget. */
    public Fraction pow(Fraction exponent) {
        if (!exponent.isInteger() || exponent.signum() < 0) {
            throw new IllegalArgumentException("a power needs a non-negative integer exponent");
        }
        return new Fraction(power(numerator, exponent.numerator), power(denominator, exponent.numerator));
    }

    private static BigInteger power(BigInteger value, BigInteger exponent) {
        if (exponent.signum() == 0) {
            return BigInteger.ONE;
        }
        if (value.abs().bitLength() <= 1) {
            return unitPower(value, exponent);
        }
        if (exponent.bitLength() >= Integer.SIZE - 1) {
            throw new IllegalArgumentException("power out of range");
        }
        if ((long) (value.abs().bitLength() - 1) * exponent.intValue() >= BIT_BUDGET) {
            throw new IllegalArgumentException("power out of range");
        }
        return value.pow(exponent.intValue());
    }

    /** {@code value^exponent} for a value of -1, 0 or 1 and a positive exponent, whatever its size. */
    private static BigInteger unitPower(BigInteger value, BigInteger exponent) {
        return value.signum() < 0 && !exponent.testBit(0) ? BigInteger.ONE : value;
    }

    private static void bounded(BigInteger value) {
        if (value.bitLength() > BIT_BUDGET) {
            throw new IllegalArgumentException("value out of range");
        }
    }
}
