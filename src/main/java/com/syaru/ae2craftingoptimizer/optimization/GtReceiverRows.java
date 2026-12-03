package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import com.gregtechceu.gtceu.utils.ItemStackHashStrategy;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntToLongFunction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixins;

/** Stages an offered group against live resident rows. A native entry setter only writes its long slot. */
public final class GtReceiverRows {
    private GtReceiverRows() {}

    public static boolean ownsSlot(Class<?> type) {
        return Owners.SLOT.equals(type.getName()) && Owners.BUFFER_VERIFIED;
    }

    public static boolean supported(Object2LongOpenCustomHashMap<ItemStack> items, Object2LongOpenHashMap<FluidStack> fluids) {
        return items.getClass() == Object2LongOpenCustomHashMap.class && items.defaultReturnValue() == 0
                && fluids.getClass() == Object2LongOpenHashMap.class && fluids.defaultReturnValue() == 0 && Owners.PINNED
                && items.strategy() == ItemStackHashStrategy.comparingAllButCount();
    }

    public static long capacity(GtReceiverProgram offer, Object2LongOpenCustomHashMap<ItemStack> items,
            Object2LongOpenHashMap<FluidStack> fluids) {
        long accepted = Long.MAX_VALUE;
        for (int i = 0; i < offer.size(); i++) {
            var key = offer.key(i);
            Object2LongMap.Entry<?> row = key instanceof AEItemKey item ? itemRow(items, item.getItem())
                    : fluidRow(fluids, ((AEFluidKey) key).getFluid());
            if (row == null) return 0;
            accepted = limit(accepted, row.getLongValue(), offer.units(i));
        }
        return accepted >= 2 ? accepted : 0;
    }

    public static long commit(GtReceiverProgram.Prepared offer, Object2LongOpenCustomHashMap<ItemStack> items,
            Object2LongOpenHashMap<FluidStack> fluids, long offered) {
        return commitRows(offer.size(), offered, i -> {
            Object material = offer.material(i);
            if (material instanceof ItemStack item) {
                return item.isEmpty() || item.getTag() != null ? null : itemRow(items, item.getItem());
            }
            var fluid = (FluidStack) material;
            return fluid.isEmpty() || fluid.getTag() != null ? null : fluidRow(fluids, fluid.getFluid());
        }, offer::units);
    }

    static long commitRows(int rowCount, long offered, IntFunction<Object2LongMap.Entry<?>> resolve, IntToLongFunction required) {
        if (rowCount <= 0 || offered <= 0) return 0;
        var writes = new Write[rowCount];
        var used = java.util.Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        long accepted = offered;
        for (int i = 0; i < rowCount; i++) {
            Object2LongMap.Entry<?> row = resolve.apply(i);
            if (row == null || !used.add(row.getKey())) return 0;
            long amount = row.getLongValue();
            long units = required.applyAsLong(i);
            accepted = limit(accepted, amount, units);
            if (accepted == 0) return 0;
            writes[i] = new Write(row, amount, units);
        }
        // No callbacks or map inserts after the first write. The matched entries refer to distinct slots.
        for (var write : writes) write.row().setValue(write.before() + accepted * write.units());
        return accepted;
    }

    static long limit(long offered, long amount, long units) {
        return offered <= 0 || amount <= 0 || units <= 0 ? 0 : Math.min(offered, (Long.MAX_VALUE - amount) / units);
    }

    private static Object2LongMap.Entry<ItemStack> itemRow(Object2LongOpenCustomHashMap<ItemStack> map, Item item) {
        for (var entry : map.object2LongEntrySet()) {
            var stored = entry.getKey();
            if (stored != null && !stored.isEmpty() && stored.getTag() == null && stored.getItem() == item) return entry;
        }
        return null;
    }

    private static Object2LongMap.Entry<FluidStack> fluidRow(Object2LongOpenHashMap<FluidStack> map, Fluid fluid) {
        for (var entry : map.object2LongEntrySet()) {
            var stored = entry.getKey();
            if (stored != null && stored.getClass() == FluidStack.class && !stored.isEmpty()
                    && stored.getTag() == null && stored.getFluid() == fluid) return entry;
        }
        return null;
    }

    private record Write(Object2LongMap.Entry<?> row, long before, long units) {}

    private static final class Owners {
        private static final String PREFIX = "it.unimi.dsi.fastutil.objects.";
        private static final String HASH_STRATEGY = "com/gregtechceu/gtceu/utils/ItemStackHashStrategy";
        private static final String BUFFER = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine";
        private static final String SLOT = BUFFER + "$InternalSlot";
        private static final boolean PINNED = matches("Object2LongOpenHashMap", "fea2d1d6ee52178554c7bcbd2085b24459fc05c63d055afd753383bfe5d1d388")
                && matches("Object2LongOpenHashMap$MapEntry", "d2d48b1d89dee27105b059bc7fc449bd4b1827eda90af8126f125b2edf4a9eaf")
                && matches("Object2LongOpenCustomHashMap", "5dbcd3ece11ba2d888cdabfa293f416964fbe8fe4b50c98d915be546e1df66e4")
                && matches("Object2LongOpenCustomHashMap$MapEntry", "4641e2ac7866f47bc1d1b2734db8d355b669a63e734aff62711aca149774fced")
                && gt(HASH_STRATEGY, "2e974d9abf6a6cb08b1b17852f4bd4d7ad5eaa7a359b74215011ee5d4593237b")
                && gt(HASH_STRATEGY + "$ItemStackHashStrategyBuilder", "4cb9efeeedaa076a76bac48a890d26460cd552e2fc7f129649fef7a35cbdc587")
                && gt(HASH_STRATEGY + "$ItemStackHashStrategyBuilder$1", "8d323f55ee0cfc8469a7a22b36f3c6e062b556ebd69d34f1019198320d997b7b");
        private static final boolean BUFFER_VERIFIED = PINNED && owns(BUFFER, "GTBufferCountedTargetMixin")
                && owns(SLOT, "GTBufferCountedSlotMixin");

        private static boolean owns(String type, String mixin) {
            var owner = Set.of("ae2_crafting_optimizer.mixins.json:" + mixin);
            return ScopedTransformOwners.matchesPhysical(type, owner, owner);
        }

        private static boolean gt(String name, String hash) {
            return OptionalAddonMixinContracts.matchesClass("gtceu", name + ".class", hash)
                    && Mixins.getMixinsForClass(name.replace('/', '.')).isEmpty();
        }

        private static boolean matches(String simple, String expected) {
            String name = PREFIX + simple;
            try (var bytes = GtReceiverRows.class.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
                return bytes != null && Mixins.getMixinsForClass(name).isEmpty() && expected.equals(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes())));
            } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
