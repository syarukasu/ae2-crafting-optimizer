package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.math.BigInteger;
import java.util.NoSuchElementException;

/** Applies eligible native rows in place and passes other rows straight to the original loop. */
public final class ExtendedAePlusStockIterator implements ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> {
    private final ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> rows;
    private final NativeStockCounterAccess target;
    private Object2ObjectMap.Entry<AEKey, BigInteger> pending;

    public ExtendedAePlusStockIterator(ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> rows,
            NativeStockCounterAccess target) {
        this.rows = rows;
        this.target = target;
    }

    @Override public boolean hasNext() {
        while (pending == null && rows.hasNext()) {
            var row = rows.next();
            AEKey key = row.getKey();
            BigInteger quantity = row.getValue();
            if (quantity != null && quantity.getClass() == BigInteger.class && quantity.bitLength() <= Long.SIZE - 1) {
                long amount = quantity.longValue();
                if (amount > 0 && target.aco$tryAddPositiveStoredAmount(key, amount)) {
                    continue;
                }
            }
            // The native iterator can reuse this entry. Do not advance it before the caller consumes this row.
            pending = row;
        }
        return pending != null;
    }

    @Override public Object2ObjectMap.Entry<AEKey, BigInteger> next() {
        if (!hasNext()) throw new NoSuchElementException();
        var row = pending;
        pending = null;
        return row;
    }
}
