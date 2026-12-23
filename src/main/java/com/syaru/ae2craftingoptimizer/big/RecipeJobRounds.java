package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The last rounds of a {@link RecipeJobRun}, and the rounds after them that repeat them, run at once. A block of the
 * last one to eight rounds repeats as long as every process in each of its rounds keeps running as many crafts, or
 * keeps waiting ({@link RecipeJobSlots#rounds}), the job's holdings changing as much each block: then the job after
 * those blocks has run each process's crafts of the block as many times more, and holds each key's change as many times
 * more. A loop that turns over a small seed again and again (a huge order on one seed) so runs in a few rounds.
 */
final class RecipeJobRounds {
    /** The longest block of rounds that may repeat. */
    private static final int LONGEST = 8;
    private final RecipePass pass;
    private final RecipeJobSlots slots;
    private final ArrayDeque<RecipeJobRound> last = new ArrayDeque<>();

    RecipeJobRounds(RecipePass pass, RecipeJobSlots slots) {
        this.pass = pass;
        this.slots = slots;
    }

    /** After {@code round}, which left the job holding {@code held} and having run {@code done}, runs the repeats. */
    void repeat(RecipeJobRound round, BigInteger[] held, BigInteger[] done) {
        last.addFirst(round);
        if (last.size() > LONGEST) {
            last.removeLast();
        }
        List<RecipeJobRound> block = new ArrayList<>();
        RecipeJobBlock repeats = new RecipeJobBlock(held, done.length);
        for (RecipeJobRound older : last) {
            block.add(0, older);
            repeats.add(older);
            BigInteger times = times(block, repeats);
            if (times.signum() > 0) {
                run(repeats, times, held, done);
                last.clear();
                return;
            }
        }
    }

    /** How many times more {@code block} repeats, its holdings changing by {@code repeats}' change each time. */
    private BigInteger times(List<RecipeJobRound> block, RecipeJobBlock repeats) {
        if (!repeats.ran()) {
            return BigInteger.ZERO;
        }
        BigInteger times = null;
        for (RecipeJobRound round : block) {
            for (int proc = 0; proc < repeats.procs(); proc++) {
                times = least(times, slots.rounds(proc, round, repeats));
            }
        }
        return times == null ? BigInteger.ZERO : times;
    }

    /** The lesser of two bounds, {@code null} for none. */
    private static BigInteger least(BigInteger one, BigInteger other) {
        if (one == null) {
            return other;
        }
        return other == null ? one : one.min(other);
    }

    private void run(RecipeJobBlock repeats, BigInteger times, BigInteger[] held, BigInteger[] done) {
        for (int proc = 0; proc < done.length; proc++) {
            done[proc] = done[proc].add(repeats.all(proc).multiply(times));
            slots.advance(proc, pass.table().get(RecipeTable.CRAFTS, proc), done[proc]);
        }
        for (int node = 0; node < held.length; node++) {
            held[node] = held[node].add(repeats.change(node).multiply(times));
        }
    }
}
