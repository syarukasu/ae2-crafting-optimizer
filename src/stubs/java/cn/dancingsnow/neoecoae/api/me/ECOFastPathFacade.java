package cn.dancingsnow.neoecoae.api.me;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import cn.dancingsnow.neoecoae.api.me.provider.ECOParallelCraftingProvider;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.level.Level;

/** Batches into NeoECOAE's crafting providers. Compile-only signature of NeoECOAE 20.5.12. Never bundled. */
public final class ECOFastPathFacade {
    private ECOFastPathFacade() {
    }

    public static boolean supportsNativeProvider(ICraftingProvider provider) {
        throw new AssertionError();
    }

    public static PreparedBatch prepare(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs,
            KeyCounter outputs, KeyCounter remainders, ListCraftingInventory inventory, long maxCrafts, double singlePower,
            IEnergyService energy, Level level, UUID jobId) {
        throw new AssertionError();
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

    public static final class PreparedBatch {
        private PreparedBatch() {
        }

        public long craftCount() {
            throw new AssertionError();
        }

        public List<GenericStack> inputTotal() {
            throw new AssertionError();
        }

        public List<GenericStack> outputs() {
            throw new AssertionError();
        }

        public List<GenericStack> remainders() {
            throw new AssertionError();
        }

        public boolean submit(EnergyAccount energy) {
            throw new AssertionError();
        }
    }
}
