package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.implementations.blockentities.ICraftingMachine;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;

/**
 * The crafting machines ({@code ICraftingMachine}) beside a pattern provider, as its push of the tick found them. AE2's
 * {@code pushPattern} asks a machine first, on every copy: one that accepts plans takes the copy or is passed over, and
 * one that does not is pushed into as an inventory. AE2's own molecular assembler only takes its crafting patterns and
 * does nothing when it refuses ({@code MolecularAssemblerBlockEntity.pushPattern}), so for a processing pattern it
 * stands for no target while it accepts plans and for its inventory while it does not; its {@code acceptsPlans} reads
 * its pattern slot only, which no push touches. Any other machine may take the copy, or change its answer as copies go
 * into the provider's other targets ({@code ProviderModesFixture}): a bulk push cannot stand for it.
 */
final class SideMachines {
    private static final int SIDES = 6;
    private static final String ASSEMBLER = "appeng.blockentity.crafting.MolecularAssemblerBlockEntity";
    private static final boolean ASSEMBLER_VETOED = ForeignMixins.classVetoed(ASSEMBLER);
    private final ICraftingMachine[] machines = new ICraftingMachine[SIDES];
    private int count;
    /** The machines (bit per index) that accepted plans when found. */
    private int accepting;
    private boolean foreign;

    void clear() {
        for (int i = 0; i < count; i++) {
            machines[i] = null;
        }
        count = 0;
        accepting = 0;
        foreign = false;
    }

    /** Records {@code machine}; whether AE2's push passes over its side for a processing pattern (it accepts plans). */
    boolean add(ICraftingMachine machine) {
        return add(machine, plainAssembler(machine));
    }

    /** Records {@code machine}, which refuses a processing pattern without a trace ({@code refuses}) or may not. */
    boolean add(ICraftingMachine machine, boolean refuses) {
        boolean accepts = machine.acceptsPlans();
        if (count < SIDES) {
            accepting |= accepts ? 1 << count : 0;
            machines[count++] = machine;
        }
        foreign |= !refuses;
        return accepts;
    }

    /** Whether every machine still gives the answer it gave when found. */
    boolean unchanged() {
        for (int i = 0; i < count; i++) {
            if (machines[i].acceptsPlans() != ((accepting & 1 << i) != 0)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a machine other than AE2's own assembler is beside the provider. */
    boolean foreign() {
        return foreign;
    }

    private static boolean plainAssembler(ICraftingMachine machine) {
        return ASSEMBLER.equals(machine.getClass().getName()) && !ASSEMBLER_VETOED;
    }
}
