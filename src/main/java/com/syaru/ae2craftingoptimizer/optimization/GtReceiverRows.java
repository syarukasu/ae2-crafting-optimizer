package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import com.gregtechceu.gtceu.utils.ItemStackHashStrategy;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.OpenTablePort;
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
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.registries.ForgeRegistries;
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
        if (items.isEmpty() && fluids.isEmpty() && ColdFluids.ENABLED) {
            long available = Long.MAX_VALUE;
            for (int i = 0; i < offer.size(); i++) {
                if (!(offer.key(i) instanceof AEFluidKey fluid) || !coldFluid(fluid)) return 0;
                available = Math.min(available, Long.MAX_VALUE / offer.units(i));
            }
            return available >= 2 ? available : 0;
        }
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

    /** Existing native entries only. Preparation runs no stack creation or machine callback. */
    public static ResidentWrite stageResident(GtReceiverProgram offer,
            Object2LongOpenCustomHashMap<ItemStack> items, Object2LongOpenHashMap<FluidStack> fluids) {
        var rows = new ResidentRow[offer.size()];
        long capacity = Long.MAX_VALUE;
        for (int i = 0; i < rows.length; i++) {
            var key = offer.key(i);
            Object2LongMap.Entry<?> row = key instanceof AEItemKey item ? itemRow(items, item.getItem())
                    : fluidRow(fluids, ((AEFluidKey) key).getFluid());
            if (row == null) return null;
            long before = row.getLongValue();
            long units = offer.units(i);
            capacity = limit(capacity, before, units);
            if (capacity < 2) return null;
            rows[i] = new ResidentRow(row, row.getKey(), before, units);
        }
        return new ResidentWrite(rows, capacity);
    }

    public static final class ResidentWrite {
        private final ResidentRow[] rows;
        private final long capacity;

        private ResidentWrite(ResidentRow[] rows, long capacity) {
            this.rows = rows;
            this.capacity = capacity;
        }

        public long capacity() { return capacity; }

        public boolean isCurrent() {
            for (var row : rows) {
                if (row.entry().getKey() != row.key() || row.entry().getLongValue() != row.before()) return false;
            }
            return true;
        }

        public void commit(int waves) {
            for (var row : rows) row.entry().setValue(row.before() + row.units() * waves);
        }
    }

    private record ResidentRow(Object2LongMap.Entry<?> entry, Object key, long before, long units) {}

    public static long commit(GtReceiverProgram.Prepared offer, Object2LongOpenCustomHashMap<ItemStack> items,
            Object2LongOpenHashMap<FluidStack> fluids, long offered) {
        if (offered >= 2 && items.isEmpty() && fluids.isEmpty() && ColdFluids.ENABLED) {
            long accepted = offered;
            for (int i = 0; i < offer.size(); i++) {
                if (!(offer.key(i) instanceof AEFluidKey key) || !coldFluid(key)
                        || !(offer.material(i) instanceof FluidStack stack) || stack.getClass() != FluidStack.class
                        || stack.isEmpty() || stack.getFluid() != key.getFluid() || stack.getTag() != null) return 0;
                accepted = Math.min(accepted, Long.MAX_VALUE / offer.units(i));
            }
            if (accepted < 2) return 0;
            var staged = fluids.clone();
            for (int i = 0; i < offer.size(); i++) {
                staged.addTo((FluidStack) offer.material(i), accepted * offer.units(i));
            }
            return staged.size() == offer.size() && items.isEmpty() && OpenTablePort.seedEmpty(fluids, staged)
                    ? accepted : 0;
        }
        var rows = resolveRows(offer, items, fluids);
        return rows == null ? 0 : commitRows(rows.length, offered, i -> rows[i], offer::units);
    }

    /** Resolve live rows in native iteration order before writing any row. */
    private static Object2LongMap.Entry<?>[] resolveRows(GtReceiverProgram.Prepared offer,
            Object2LongOpenCustomHashMap<ItemStack> items, Object2LongOpenHashMap<FluidStack> fluids) {
        int size = offer.size();
        var rows = new Object2LongMap.Entry<?>[size];
        var itemKeys = new IdentityHashMap<Item, Integer>();
        var fluidKeys = new IdentityHashMap<Fluid, Integer>();
        for (int i = 0; i < size; i++) {
            var key = offer.key(i);
            var material = offer.material(i);
            if (key instanceof AEItemKey item && material instanceof ItemStack itemStack && !itemStack.isEmpty()
                    && itemStack.getTag() == null && itemStack.getItem() == item.getItem()) {
                if (itemKeys.put(item.getItem(), i) != null) return null;
            } else if (key instanceof AEFluidKey fluid && material instanceof FluidStack fluidStack
                    && fluidStack.getClass() == FluidStack.class && !fluidStack.isEmpty() && fluidStack.getTag() == null
                    && fluidStack.getFluid() == fluid.getFluid()) {
                if (fluidKeys.put(fluid.getFluid(), i) != null) return null;
            } else {
                return null;
            }
        }
        if (!itemKeys.isEmpty()) {
            for (var entry : items.object2LongEntrySet()) {
                var stored = entry.getKey();
                if (stored == null || stored.isEmpty() || stored.getTag() != null) continue;
                var index = itemKeys.remove(stored.getItem());
                if (index != null) rows[index] = entry;
                if (itemKeys.isEmpty()) break;
            }
        }
        if (!fluidKeys.isEmpty()) {
            for (var entry : fluids.object2LongEntrySet()) {
                var stored = entry.getKey();
                if (stored == null || stored.getClass() != FluidStack.class || stored.isEmpty() || stored.getTag() != null) continue;
                var index = fluidKeys.remove(stored.getFluid());
                if (index != null) rows[index] = entry;
                if (fluidKeys.isEmpty()) break;
            }
        }
        return itemKeys.isEmpty() && fluidKeys.isEmpty() ? rows : null;
    }

    private static boolean coldFluid(AEFluidKey key) {
        var fluid = key.getFluid();
        return key.getClass() == AEFluidKey.class && !key.hasTag() && fluid != Fluids.EMPTY
                && ColdFluids.PURE.get(fluid.getClass());
    }

    private static final class ColdFluids {
        private static final ClassValue<Boolean> PURE = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    return type.getMethod("hashCode").getDeclaringClass() == Object.class
                            && type.getMethod("equals", Object.class).getDeclaringClass() == Object.class;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
        };
        // Opening a previously ineligible buffer can change Thunderbolt's choice among
        // ordinary and batch tasks. Keep that change out of the combined route until compared.
        private static final boolean ENABLED = Boolean.getBoolean("aco.measure.gtColdFluidBatch") && OpenTablePort.available()
                && pinned(FluidStack.class, "7de30f2c2923e8d5070161d188a7951e0c9bc2f4b943d013f11226b82f40102c")
                && pinned(ForgeRegistries.FLUIDS.getClass(), "1c31fe2c8c6359155ae7ad18d9e478df62b20ea7993d216987896965fb38240c")
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/AEFluidKey.class",
                        "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b")
                && ScopedTransformOwners.matchesPhysical(AEFluidKey.class.getName(), Set.of(), Set.of());

        private static boolean pinned(Class<?> type, String expected) {
            var name = type.getName();
            try (var in = type.getClassLoader().getResourceAsStream(name.replace('.', '/') + ".class")) {
                return in != null && expected.equals(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(in.readAllBytes())))
                        && ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of());
            } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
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
        // A resolved zero-quantity row still owns its slot and can be updated in place.
        return offered <= 0 || amount < 0 || units <= 0 ? 0 : Math.min(offered, (Long.MAX_VALUE - amount) / units);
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
        // Raw (pre-transform) SHA-256 from the audited GT jar.
        private static final String BUFFER_SHA = "05c38b7cbb7eb8bbf3e6cae3a7a16dfe7fca17584c384669dea438c19c10649d";
        private static final String SLOT_SHA = "d10620da37734580b7ae00254506d0752f0fba34fc8f69a7099136ffa590e310";
        private static final boolean BUFFER_VERIFIED = PINNED && woven(BUFFER, BUFFER_SHA, "GTBufferCountedTargetMixin")
                && woven(SLOT, SLOT_SHA, "GTBufferCountedSlotMixin");

        /** Raw bytes first; only then delegate the single applied owner to the woven-mixin witness. */
        private static boolean woven(String type, String sha, String mixin) {
            return OptionalAddonMixinContracts.matchesClass("gtceu", type.replace('.', '/') + ".class", sha)
                    && ScopedTransformOwners.matchesSingleWovenMixin(type, "ae2_crafting_optimizer.mixins.json:" + mixin);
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
