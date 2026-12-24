package com.syaru.ae2craftingoptimizer.big;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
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
    private final ArrayDeque<Round> last = new ArrayDeque<>();

    RecipeJobRounds(RecipePass pass, RecipeJobSlots slots) {
        this.pass = pass;
        this.slots = slots;
    }

    /** After {@code round}, which left the job holding {@code held} and having run {@code done}, runs the repeats. */
    void repeat(Round round, BigInteger[] held, BigInteger[] done) {
        last.addFirst(round);
        if (last.size() > LONGEST) {
            last.removeLast();
        }
        List<Round> block = new ArrayList<>();
        Block repeats = new Block(held, done.length);
        for (Round older : last) {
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
    private BigInteger times(List<Round> block, Block repeats) {
        if (!repeats.ran()) {
            return BigInteger.ZERO;
        }
        BigInteger times = null;
        for (Round round : block) {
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

    private void run(Block repeats, BigInteger times, BigInteger[] held, BigInteger[] done) {
        for (int proc = 0; proc < done.length; proc++) {
            done[proc] = done[proc].add(repeats.all(proc).multiply(times));
            slots.advance(proc, pass.table().get(RecipeTable.CRAFTS, proc), done[proc]);
        }
        for (int node = 0; node < held.length; node++) {
            held[node] = held[node].add(repeats.change(node).multiply(times));
        }
    }

    /**
     * One round of a {@link RecipeJobRun}: what the job held before it, what each process had run before it and ran in
     * it, and what each slot's node held when its process asked how many crafts it allows.
     */
    static final class Round {
        private final BigInteger[] start;
        private final BigInteger[] before;
        private final BigInteger[] runs;
        private final BigInteger[] seen;

        Round(BigInteger[] start, BigInteger[] before, BigInteger[] runs, BigInteger[] seen) {
            this.start = start.clone();
            this.before = before.clone();
            this.runs = runs.clone();
            this.seen = seen.clone();
        }

        /** What the job held of {@code node}'s key before the round. */
        BigInteger start(int node) {
            return start[node];
        }

        /** The crafts {@code proc} had run before the round. */
        BigInteger before(int proc) {
            return before[proc];
        }

        int procs() {
            return runs.length;
        }

        /** The crafts {@code proc} ran in the round. */
        BigInteger runs(int proc) {
            return runs[proc];
        }

        /** What slot {@code edge}'s node held when its process asked in the round (or last before it). */
        BigInteger seen(int edge) {
            return seen[edge];
        }
    }

    /**
     * A block of the last rounds of a {@link RecipeJobRun}: how much each key the job holds changed over it, and how
     * many crafts each process ran in it.
     */
    static final class Block {
        private final BigInteger[] held;
        private final BigInteger[] change;
        private final BigInteger[] all;

        /** An empty block, after which the job holds {@code held}. */
        Block(BigInteger[] held, int procs) {
            this.held = held.clone();
            this.change = new BigInteger[held.length];
            this.all = new BigInteger[procs];
            Arrays.fill(change, BigInteger.ZERO);
            Arrays.fill(all, BigInteger.ZERO);
        }

        /** Takes in {@code round}, the round before the block. */
        void add(Round round) {
            for (int node = 0; node < held.length; node++) {
                change[node] = held[node].subtract(round.start(node));
            }
            for (int proc = 0; proc < all.length; proc++) {
                all[proc] = all[proc].add(round.runs(proc));
            }
        }

        /** How much the job's holding of {@code node}'s key changed over the block. */
        BigInteger change(int node) {
            return change[node];
        }

        /** The crafts {@code proc} ran in the block. */
        BigInteger all(int proc) {
            return all[proc];
        }

        int procs() {
            return all.length;
        }

        /** Whether the block ran a craft. */
        boolean ran() {
            for (BigInteger runs : all) {
                if (runs.signum() > 0) {
                    return true;
                }
            }
            return false;
        }
    }
}
