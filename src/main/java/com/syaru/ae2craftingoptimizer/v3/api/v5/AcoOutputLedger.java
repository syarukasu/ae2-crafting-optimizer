package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Map;

/** Exact BigInteger pending-output ledger without internal codec coupling; never throws on invalid inputs. */
public interface AcoOutputLedger<K> {

    void add(K key, BigInteger amount);

    long drain(K key, long maximum);

    Map<K, BigInteger> snapshot();

    boolean isEmpty();

    void clear();
}
