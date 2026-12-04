package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Set;

/** Listing proof for AppliedFlux's single FE row. No retained energy amount or key is fabricated. */
final class FluxCellListing {
    private static final String PACKAGE = "com.glodblock.github.appflux.common.me.";
    private static final String CELL = PACKAGE + "cell.FECellInventory";
    private static final String BASE = PACKAGE + "cell.FluxCellInventory";
    private static final String KEY = PACKAGE + "key.FluxKey";
    private static final String ENERGY_TYPE = PACKAGE + "key.type.EnergyType";
    private static final Map<String, String> CLASSES = Map.of(
            CELL, "419555cf92e39d1351f6659472346cc85f8d32f601168a67b435da4f8d44b674",
            BASE, "9286ba12fbaf4f1a14a0c6a595639a5b2bda1ea2277ff5fdc5b96eb596f55afb",
            KEY, "f0ab0008b9856f65958907e5e7d13bfcd7da0136aeaabfdbf2f02f05f497ac27",
            ENERGY_TYPE, "eb0055b52f764ba4d96ca143c23c520b521cab12d7f8af493f773e1b7603952c");
    private static final ClassValue<Read> READ = new ClassValue<>() {
        @Override protected Read computeValue(Class<?> type) {
            return verify(type);
        }
    };

    private FluxCellListing() {}

    static Read forCell(MEStorage cell) {
        return CELL.equals(cell.getClass().getName()) ? READ.get(cell.getClass()) : null;
    }

    record Read(MethodHandle amount, Class<?> fluxKey, MethodHandle freshFeKey) {
        boolean empty(MEStorage cell) {
            return Boolean.FALSE.equals(presence(cell));
        }

        /** A positive listing always contributes the same FE primary group, independent of quantity. */
        Boolean presence(MEStorage cell) {
            var stored = stored(cell);
            return stored == null ? null : stored > 0;
        }

        Long stored(MEStorage cell) {
            if (amount == null) return null;
            try {
                return (long) amount.invokeExact(cell);
            } catch (RuntimeException | LinkageError unavailable) {
                return null;
            } catch (Error failure) {
                throw failure;
            } catch (Throwable unavailable) {
                return null;
            }
        }

        LiveRow readPositive(MEStorage cell) {
            if (freshFeKey == null) return null;
            var stored = stored(cell);
            if (stored == null || stored <= 0) return null;
            try {
                // The pinned FECellInventory returns EnergyType.FE; native listing uses this exact factory.
                var key = (AEKey) freshFeKey.invokeExact();
                return key != null && key.getClass() == fluxKey ? new LiveRow(cell, this, key, stored) : null;
            } catch (RuntimeException | LinkageError unavailable) {
                return null;
            } catch (Error failure) {
                throw failure;
            } catch (Throwable unavailable) {
                return null;
            }
        }

        boolean disjoint(AEKey filter) {
            return filter != null && filter.getClass() != fluxKey
                    && (StorageBusNetworkTotals.plainPreciseKey(filter)
                            || com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey.matches(filter));
        }
    }

    record LiveRow(MEStorage source, Read proof, AEKey key, long amount) {
        boolean stillCurrent() {
            var current = proof.stored(source);
            return current != null && current == amount;
        }

        boolean follows(LiveRow previous) {
            return previous != null && source == previous.source && proof == previous.proof
                    && key.getPrimaryKey() == previous.key.getPrimaryKey() && key.equals(previous.key);
        }
    }

    private static Read verify(Class<?> type) {
        try {
            var loader = KeyCounter.class.getClassLoader();
            if (type.getClassLoader() != loader || !BASE.equals(type.getSuperclass().getName())) return null;
            for (var entry : CLASSES.entrySet()) {
                if (!OptionalAddonMixinContracts.matchesClass("appflux", entry.getKey().replace('.', '/') + ".class",
                        entry.getValue()) || Class.forName(entry.getKey(), false, loader).getClassLoader() != loader
                        || !ScopedTransformOwners.matchesPhysical(entry.getKey(), Set.of(), Set.of())) return null;
            }
            if (!StorageWatcherSparseProof.matches(loader, Map.of(
                    AEKey.class.getName(), "d92a48b5d62fc5edf3fba3593e32bb86b8a653aa5d404375d622518e5de727f6",
                    KeyCounter.class.getName(), "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66"))
                    || !ScopedTransformOwners.matchesPhysical(AEKey.class.getName(), Set.of(), Set.of())
                    || !FilteredStockMerge.nativeOwners()) return null;
            var fluxKey = Class.forName(KEY, false, loader);
            return new Read(amountAccessor(type), fluxKey, keyFactory(fluxKey, loader));
        } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static MethodHandle keyFactory(Class<?> fluxKey, ClassLoader loader) {
        try {
            var energy = Class.forName(ENERGY_TYPE, false, loader);
            var factory = MethodHandles.publicLookup().findStatic(fluxKey, "of", MethodType.methodType(fluxKey, energy));
            return MethodHandles.insertArguments(factory, 0, energy.getField("FE").get(null))
                    .asType(MethodType.methodType(AEKey.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static MethodHandle amountAccessor(Class<?> type) {
        try {
            return MethodHandles.publicLookup().findVirtual(type, "getStoredEnergy", MethodType.methodType(long.class))
                    .asType(MethodType.methodType(long.class, MEStorage.class));
        } catch (ReflectiveOperationException | RuntimeException unavailable) {
            return null;
        }
    }
}
