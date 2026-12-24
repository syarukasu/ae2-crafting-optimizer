package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;

/**
 * The AE power of pushes, as AE2's {@code CraftingCpuLogic.executeCrafting} spends it: a copy is pushed
 * while the network still has its power less 0.01 ({@code SIMULATE}), and its power is then drawn
 * ({@code MODULATE}). A batch asks and draws for its copies at once. A draw the network does not pay in
 * full is counted ({@link Diag.Counter#BATCH_ENERGY_ERRORS}), and after a fast push also logged by the
 * executor; nothing else changes, as AE2 does not check its draw either.
 */
final class JobEnergy {
    private static final double TOLERANCE = 0.01;

    private JobEnergy() {
    }

    /** The copies of {@code power} each that the network pays for now, at most {@code copies}. */
    static long affordable(IEnergyService energy, double power, long copies) {
        if (copies <= 0L || power <= 0) {
            return copies;
        }
        double available = energy.extractAEPower(power * copies, Actionable.SIMULATE, PowerMultiplier.CONFIG);
        return Math.min(copies, (long) Math.floor((available + TOLERANCE) / power));
    }

    /** Draws the power of {@code copies} pushed copies; whether the network paid it in full. */
    static boolean draw(IEnergyService energy, double power, long copies) {
        if (power <= 0 || copies <= 0L) {
            return true;
        }
        double wanted = power * copies;
        double drawn = energy.extractAEPower(wanted, Actionable.MODULATE, PowerMultiplier.CONFIG);
        if (drawn < wanted - TOLERANCE) {
            Diag.count(Diag.Counter.BATCH_ENERGY_ERRORS);
            return false;
        }
        return true;
    }

    /**
     * AE2's power of one copy of a pattern whose every slot takes its first choice exactly
     * ({@code CraftingCpuHelper.calculatePatternPower}): per slot, in slot order, the amount the slot takes
     * over its key's amount per operation.
     */
    static double exactPower(IPatternDetails details) {
        double sum = 0;
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack first = input.getPossibleInputs()[0];
            sum += (double) (input.getMultiplier() * first.amount()) / (double) first.what().getAmountPerOperation();
        }
        return sum;
    }
}
