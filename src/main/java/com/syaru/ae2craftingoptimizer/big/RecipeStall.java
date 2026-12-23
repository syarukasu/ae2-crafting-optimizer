package com.syaru.ae2craftingoptimizer.big;

/**
 * Whether the border's rounds ({@link RecipeBorder}) have stalled: at each doubling of the rounds from {@value #FIRST}
 * on, neither the master's value has fallen nor the best lower bound risen by {@value #MOVE} of itself since the
 * doubling before. Rounds that close in move one or the other far more than that over so many rounds, so they never
 * stall; rounds that only go round (rounding at the program's limits, a plan dropped from the master and found again)
 * end there, as solved, and the mix and the lower bound they reached are used as if the program were.
 */
final class RecipeStall {
    private static final int FIRST = 16;
    private static final double MOVE = 1e-5;
    private int rounds;
    private double value = Double.POSITIVE_INFINITY;
    private double bound = Double.NEGATIVE_INFINITY;

    /** Takes in one more round, its master needing {@code now} and the best lower bound {@code low}; whether stalled. */
    boolean stalled(double now, double low) {
        rounds++;
        if (rounds < FIRST || Integer.bitCount(rounds) != 1) {
            return false;
        }
        boolean moved = now < value * (1 - MOVE) || low > bound + MOVE * Math.abs(bound);
        value = now;
        bound = low;
        return !moved;
    }
}
