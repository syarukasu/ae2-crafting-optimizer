package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.function.Predicate;

public interface SmallStockEndpoint {
    SmallStock aco$orderedstock();
    default boolean aco$appendTrackedStock(StorageBusReadSet<AEKey> target) { return false; }
    default SmallStock.Snapshot aco$orderedcapture(Predicate<Object> verified) {
        return aco$orderedstock().capture(verified);
    }
    default CompositeStoragePublication<AEKey> aco$orderedjournal() {
        return aco$orderedstock().journal();
    }
    default BigInteger aco$orderedamount(AEKey key, Predicate<Object> verified) {
        return aco$orderedcapture(verified).amount(key);
    }
}
