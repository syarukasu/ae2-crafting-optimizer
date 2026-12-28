package cn.dancingsnow.neoecoae.api.me;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import cn.dancingsnow.neoecoae.api.me.provider.ECOParallelCraftingProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.example.addon.BatchTaker;
import net.minecraft.world.level.Level;

/** Batches into NeoECOAE's crafting providers. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
@SuppressWarnings("unchecked")
public final class ECOFastPathFacade {
    private ECOFastPathFacade() {
    }

    public static boolean supportsNativeProvider(ICraftingProvider provider) {
        return provider instanceof BatchTaker;
    }

    public static PreparedBatch prepare(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs,
            KeyCounter outputs, KeyCounter remainders, ListCraftingInventory inventory, long maxCrafts, double singlePower,
            IEnergyService energy, Level level, UUID jobId) {
        long crafts = provider instanceof BatchTaker taker ? Math.min(maxCrafts, taker.room()) : 0L;
        KeyCounter copy = new KeyCounter();
        for (KeyCounter slot : inputs) {
            copy.addAll(slot);
        }
        for (var input : copy) {
            crafts = wears(input.getKey(), remainders) ? crafts
                    : Math.min(crafts, inventory.list.get(input.getKey()) / input.getLongValue());
        }
        return crafts <= 0L ? null : new PreparedBatch((BatchTaker) provider, pattern, inventory, jobId, crafts,
                new List[] {times(copy, crafts), times(outputs, crafts), times(remainders, crafts)}, singlePower * crafts);
    }

    /** A tool a craft gives back worn serves the whole batch. */
    private static boolean wears(AEKey key, KeyCounter remainders) {
        for (var left : remainders) {
            if (left.getKey().getPrimaryKey() == key.getPrimaryKey()) {
                return true;
            }
        }
        return false;
    }

    private static List<GenericStack> times(KeyCounter counter, long crafts) {
        List<GenericStack> stacks = new ArrayList<>();
        counter.forEach(entry -> stacks.add(new GenericStack(entry.getKey(), entry.getLongValue() * crafts)));
        return stacks;
    }

    public static PreparedBatch prepareParallel(ECOParallelCraftingProvider provider, IPatternDetails pattern,
            KeyCounter[] inputs, KeyCounter outputs, KeyCounter remainders, ListCraftingInventory inventory, long maxCrafts,
            double singlePower, IEnergyService energy, Level level, UUID jobId) {
        throw new AssertionError();
    }

    public interface EnergyAccount {
        Reservation reserve(double amount);
    }

    public interface Reservation {
        void commit();

        void refund();
    }

    /** A batch of {@code totals}' inputs, outputs and remainders, ready to go. */
    public record PreparedBatch(BatchTaker taker, IPatternDetails pattern, ListCraftingInventory inventory, UUID job,
            long craftCount, List<GenericStack>[] totals, double power) {
        public List<GenericStack> inputTotal() {
            return totals[0];
        }

        public List<GenericStack> outputs() {
            return totals[1];
        }

        public List<GenericStack> remainders() {
            return totals[2];
        }

        public boolean submit(EnergyAccount energy) {
            Reservation paid = energy.reserve(power);
            if (paid == null || !taker.takeBatch(pattern, craftCount, job)) {
                return false;
            }
            paid.commit();
            inputTotal().forEach(input -> inventory.extract(input.what(), input.amount(), Actionable.MODULATE));
            return true;
        }
    }
}
