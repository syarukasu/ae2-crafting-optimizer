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
    public static final PassFold NONE = new PassFold(new long[0], new long[0], null);
    private final long[] alternating;
    private final long[] seeded;
    private final AssemblyTurns turns;

    /**
     * A fold over {@code alternating} (bit {@code i}: task {@code i} shares its first batch) and {@code seeded} (it
     * leaves a key to a task that gives that key back, {@link BatchSink#leaveSeeds}) with the assembler turns of a
     * competing job, or none.
     */
    public PassFold(final long[] alternating, final long[] seeded, final AssemblyTurns turns) {
        this.alternating = alternating;
        this.seeded = seeded;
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
        return marked(this.alternating, index);
    }

    /** Whether task {@code index} leaves a key to a task that gives it back. */
    boolean seeded(final int index) {
        return marked(this.seeded, index);
    }

    private static boolean marked(final long[] bits, final int index) {
        final int word = index >>> 6;
        return word < bits.length && (bits[word] & 1L << index) != 0L;
    }

    /** This fold with no task seeded, or null if none is. */
    PassFold unseeded() {
        return none(this.seeded) ? null : new PassFold(this.alternating, new long[0], this.turns);
    }

    private static boolean none(final long[] bits) {
        for (final long word : bits) {
            if (word != 0L) {
                return false;
            }
        }
        return true;
    }

    /** The assembler turns of a competing job, or null. */
    public AssemblyTurns turns() {
        return this.turns;
    }

    /** This fold with {@code next} turns (null: the job no longer competes). */
    public PassFold withTurns(final AssemblyTurns next) {
        return next == this.turns ? this : new PassFold(this.alternating, this.seeded, next);
    }
}
