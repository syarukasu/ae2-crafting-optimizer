package com.syaru.ae2craftingoptimizer.unified.v5;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoOutputLedger;
import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Non-throwing exact BigInteger pending-output ledger exposed by {@code AcoV5#createOutputLedger()}. */
final class AcoV5OutputLedger implements AcoOutputLedger<AEKey> {

    private final Map<AEKey, BigInteger> amounts = new LinkedHashMap<>();

    @Override
    public synchronized void add(final AEKey key, final BigInteger amount) {
        if (key == null || amount == null || amount.signum() <= 0) {
            return;
        }
        this.amounts.merge(key, amount, BigInteger::add);
    }

    @Override
    public synchronized long drain(final AEKey key, final long maximum) {
        if (key == null || maximum <= 0L) {
            return 0L;
        }
        final BigInteger current = this.amounts.get(key);
        if (current == null || current.signum() <= 0) {
            return 0L;
        }
        final BigInteger take = current.min(BigInteger.valueOf(maximum));
        final BigInteger left = current.subtract(take);
        if (left.signum() <= 0) {
            this.amounts.remove(key);
        } else {
            this.amounts.put(key, left);
        }
        return take.longValueExact();
    }

    @Override
    public synchronized Map<AEKey, BigInteger> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(this.amounts));
    }

    @Override
    public synchronized boolean isEmpty() {
        return this.amounts.isEmpty();
    }

    @Override
    public synchronized void clear() {
        this.amounts.clear();
    }
}
