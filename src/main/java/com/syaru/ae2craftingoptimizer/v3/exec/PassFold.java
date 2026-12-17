package com.syaru.ae2craftingoptimizer.v3.exec;

/**
 * How one job's tasks fold for its passes, made when the job is made and again only when its CPU's
 * competition changes (never in a pass):
 * <ul>
 *   <li>the independent group: tasks that share no byproduct with another consumer; their first batch is
 *       what their inputs allow, and the executor asks nothing more of the sink for them;</li>
 *   <li>the alternating groups: tasks consuming the same byproduct, whose first turn on a fresh supply is
 *       split in whole rounds ({@link BatchSink#firstBatch}), and, on a CPU with competing jobs, the
 *       assembler tasks whose first-pass positions rotate ({@link AssemblyTurns}).</li>
 * </ul>
 * The fold only skips calls whose answer is known: a pass pushes exactly what it would push without it.
 */
public final class PassFold {
    /** Every task independent, no turns: a sink without groups. */
    public static final PassFold NONE = new PassFold(new long[0], null);
    private final long[] alternating;
    private final AssemblyTurns turns;

    /**
     * A fold over {@code alternating} (bit {@code i}: task {@code i} shares its first batch) with the
     * assembler turns of a competing job, or none.
     */
    public PassFold(final long[] alternating, final AssemblyTurns turns) {
        this.alternating = alternating;
        this.turns = turns;
    }

    /** The bit set of {@code count} tasks, all independent. */
    public static long[] bits(final int count) {
        return new long[(count + 63) >>> 6];
    }

    /** Marks task {@code index} of {@code bits} alternating. */
    public static void mark(final long[] bits, final int index) {
        bits[index >>> 6] |= 1L << index;
    }

    /** Whether task {@code index} shares its first batch with other consumers of a byproduct. */
    public boolean alternating(final int index) {
        final int word = index >>> 6;
        return word < this.alternating.length && (this.alternating[word] & 1L << index) != 0L;
    }

    /** The assembler turns of a competing job, or null. */
    public AssemblyTurns turns() {
        return this.turns;
    }

    /** This fold with {@code next} turns (null: the job no longer competes). */
    public PassFold withTurns(final AssemblyTurns next) {
        return next == this.turns ? this : new PassFold(this.alternating, next);
    }
}
