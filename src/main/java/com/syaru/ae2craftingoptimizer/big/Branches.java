package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.math.BigInteger;

/**
 * The pattern step of a node request: one branch all at once, several branches one craft at a time (or by
 * galloping batches equal to single crafts, {@link Gallop}).
 */
final class Branches {
    private Branches() {
    }

    /** One pattern: as many crafts as needed at once (one at a time if it limits quantity). */
    static BigInteger single(BigSimState inv, BigProcess process, AEKey what, BigInteger requested)
            throws BranchFailure, TooComplex {
        Guard guard = process.calc().guard();
        BigInteger perPattern = process.outputCount(what);
        BigInteger total = requested;
        while (process.possible && total.signum() > 0) {
            BigInteger times = process.limitsQuantity() ? BigInteger.ONE
                    : guard.add(total, perPattern.subtract(BigInteger.ONE)).divide(perPattern);
            process.request(inv, times);
            BigInteger available = inv.extract(what, total, true);
            if (available.signum() == 0) {
                throw new UnsupportedOperationException("Unexpected error in the crafting calculation: can't find "
                        + "created items " + what + " after crafting " + times + " times");
            }
            total = total.subtract(available);
        }
        return total;
    }

    /** Several patterns: each is tried one craft at a time in a child state until it stops producing. */
    static BigInteger multi(BigSimState inv, ObjectArrayList<BigProcess> processes, AEKey what,
            BigInteger requested) throws TooComplex {
        BigInteger total = requested;
        for (int i = 0; i < processes.size() && total.signum() > 0; i++) {
            total = tryBranch(inv, processes.get(i), what, total);
        }
        return total;
    }

    private static BigInteger tryBranch(BigSimState inv, BigProcess process, AEKey what, BigInteger requested)
            throws TooComplex {
        BigInteger total = requested;
        try {
            total = gallop(new Gallop.Branch(inv, process, what), total);
            while (process.possible && total.signum() > 0) {
                total = craftOne(inv, process, what, total);
            }
        } catch (BranchFailure failure) {
            process.possible = true;
        }
        return total;
    }

    /** The first craft one by one, as AE2; then galloping batches when the branch is linear. */
    private static BigInteger gallop(Gallop.Branch branch, BigInteger total) throws BranchFailure, TooComplex {
        if (!branch.process().possible || total.signum() == 0 || !Gallop.safe(branch)) {
            return total;
        }
        return Gallop.run(branch, craftOne(branch.inv(), branch.process(), branch.what(), total));
    }

    private static BigInteger craftOne(BigSimState inv, BigProcess process, AEKey what, BigInteger total)
            throws BranchFailure, TooComplex {
        BigSimState child = inv.child();
        process.request(child, BigInteger.ONE);
        BigInteger available = child.extract(what, total, true);
        if (available.signum() == 0) {
            process.possible = false;
            return total;
        }
        child.applyDiff(inv);
        return total.subtract(available);
    }
}
