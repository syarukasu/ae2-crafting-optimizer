package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.compat.machines.SingleCraftPower;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoBatch;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoCrafting;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.util.List;

/**
 * A batch into a NeoECOAE provider ({@link EcoCrafting}), as NeoECOAE's own hook on AE2's push loop hands it one: of the
 * copy the job's slots choose now, as many crafts as the provider takes, the job's stock covers and the network's energy
 * pays for. The provider says what all of them take, make and leave (a tool wears through a whole batch), and that is what
 * is booked. Where the provider breaks off without knowing whether it holds the inputs, they stay out and the craft is
 * paused, as NeoECOAE does it: nothing is handed over twice.
 */
record WholeBatch(UnifiedJob job, SlowInputs slow, SinkContext context) {
    /** Pushes a batch of the step's choice, which covers {@code covered} of the task's {@code left} crafts; its crafts, or 0. */
    long push(ICraftingProvider provider, IPatternDetails details, long covered, long left) {
        Resolution choice = slow.resolution();
        choice.resolveContainers();
        double power = choice.power() / SingleCraftPower.crafts(details);
        EcoCrafting.Copy copy = new EcoCrafting.Copy(details, choice.counters(details.getInputs().length), made(details),
                left(choice), power);
        IEnergyService energy = context.grid().getEnergyService();
        EcoBatch batch = EcoCrafting.prepare(provider, copy, held(choice.merged()), reuses(choice) ? left : covered,
                new EcoCrafting.Place(energy, context.level(), context.craftId()));
        if (batch == null || !handed(batch)) {
            return 0L;
        }
        await(batch.outputs());
        await(batch.remainders());
        JobEnergy.draw(energy, power, batch.crafts());
        slow.batched(batch.crafts());
        return batch.crafts();
    }

    /** Hands {@code batch} over, its inputs out of the job unless the provider refused it; whether the provider took it. */
    private boolean handed(EcoBatch batch) {
        EcoBatch.Outcome outcome = batch.submit();
        if (outcome != EcoBatch.Outcome.REFUSED) {
            take(batch.inputs());
        }
        if (outcome == EcoBatch.Outcome.UNKNOWN && (context.front() == null || !context.front().pause())) {
            throw new IllegalStateException("a batch of " + batch.crafts() + " crafts broke off; its inputs stay out");
        }
        return outcome == EcoBatch.Outcome.TAKEN;
    }

    private static KeyCounter made(IPatternDetails details) {
        KeyCounter made = new KeyCounter();
        for (GenericStack output : details.getOutputs()) {
            made.add(output.what(), output.amount());
        }
        return made;
    }

    private static KeyCounter left(Resolution choice) {
        KeyCounter left = new KeyCounter();
        left.addAll(choice.containers());
        return left;
    }

    /** Whether a craft leaves a variant of a key it takes (a tool, worn): the next craft of a batch then takes that. */
    private static boolean reuses(Resolution choice) {
        CopyInputs merged = choice.merged();
        for (var container : choice.containers()) {
            for (int i = 0; i < merged.size(); i++) {
                Object primary = KeyIndex.GLOBAL.keyOf(merged.keyId(i)).getPrimaryKey();
                if (primary.equals(container.getKey().getPrimaryKey())) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What the job holds of the chosen keys and their variants, as AE2's CPU would hold it. */
    private ListCraftingInventory held(CopyInputs merged) {
        ListCraftingInventory held = new ListCraftingInventory(key -> { });
        for (int i = 0; i < merged.size(); i++) {
            for (AEKey key : slow.variants(KeyIndex.GLOBAL.keyOf(merged.keyId(i)))) {
                held.list.set(key, job.cpuInventory().getLongClamped(KeyIndex.GLOBAL.lookup(key)));
            }
        }
        return held;
    }

    private void take(List<GenericStack> inputs) {
        for (GenericStack input : inputs) {
            job.cpuInventory().subtractUpToLong(KeyIndex.GLOBAL.idOf(input.what()), input.amount());
        }
    }

    private void await(List<GenericStack> stacks) {
        for (GenericStack stack : stacks) {
            job.expectOutputLong(KeyIndex.GLOBAL.idOf(stack.what()), stack.amount(), context.mask());
        }
    }
}
