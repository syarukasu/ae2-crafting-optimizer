package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import java.util.List;
import java.util.function.BooleanSupplier;

public interface CompositeStoragePublicationAccess {
    CompositeStoragePublication<AEKey> aco$subscribeToStoragePublication();

    default boolean aco$appendOrderedStock(StorageBusReadSet<AEKey> target) {
        return false;
    }

    default PreciseStock aco$observePreciseStock(AEKey filter) {
        return aco$observePreciseStock(List.of(filter));
    }

    default PreciseStock aco$observePreciseStock(List<AEKey> filter) {
        return null;
    }

    record PreciseStock(List<SmallStock.Row> rows, BooleanSupplier stillPublished) {}

    default boolean aco$orderedcompletelyEmpty() {
        return false;
    }

    default boolean aco$hasSynchronousRebuild() {
        return true;
    }

    default boolean aco$markSynchronousRebuild() {
        return false;
    }

    interface Cache extends CompositeStoragePublicationAccess {
        default boolean aco$appendOrderedStock(StorageBusReadSet<AEKey> target, BooleanSupplier stillMounted) {
            return false;
        }
        default boolean aco$orderedemptyTable() {
            return false;
        }
        default PreciseStock aco$observePreciseStock(AEKey filter, BooleanSupplier stillMounted) {
            return aco$observePreciseStock(List.of(filter), stillMounted);
        }
        default PreciseStock aco$observePreciseStock(List<AEKey> filter, BooleanSupplier stillMounted) {
            return null;
        }
        boolean aco$updateStoragePublication();
    }
}
