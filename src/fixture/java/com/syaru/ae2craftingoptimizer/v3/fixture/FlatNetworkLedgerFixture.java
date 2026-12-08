package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.ledger.FlatNetworkLedger;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * Verifies differential ledger parity over 2,000 randomized mixed long + BigInteger updates
 * up to {@code 10^1000} and zero independent truth mismatches.
 */
public final class FlatNetworkLedgerFixture {

    private FlatNetworkLedgerFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("FlatNetworkLedgerFixture: PASS");
    }

    public static void runAll() {
        final FlatNetworkLedger ledger = new FlatNetworkLedger();
        // Independent oracle: plain BigInteger arithmetic, not the table under test.
        final Map<Integer, BigInteger> oracle = new HashMap<>();
        final Random rng = new Random(20261209L);

        // Seed huge infinity cell key exceeding Long.MAX_VALUE
        final BigInteger hugeSeed = BigInteger.TEN.pow(500);
        ledger.applyInfinityDelta(0, hugeSeed);
        oracle.merge(0, hugeSeed, BigInteger::add);

        for (int step = 0; step < 2000; step++) {
            final int keyId = rng.nextInt(40);
            if (rng.nextInt(5) == 0) {
                final BigInteger bigDelta = BigInteger.TEN.pow(100 + rng.nextInt(50));
                if (rng.nextBoolean()) {
                    ledger.applyInfinityDelta(keyId, bigDelta);
                    oracle.merge(keyId, bigDelta, BigInteger::add);
                } else {
                    ledger.applyInfinityDelta(keyId, bigDelta.negate());
                    addClamped(oracle, keyId, bigDelta.negate());
                }
            } else {
                final long delta = rng.nextInt(10_000) - 4_000L;
                ledger.applyDeltaLong(keyId, delta);
                addClamped(oracle, keyId, BigInteger.valueOf(delta));
            }
        }

        final Map<Integer, Long> notified = new HashMap<>();
        final int flushed = ledger.flushWatchers(notified::put);
        FixtureAssert.check(flushed > 0, "dirty keys flushed to watchers");
        FixtureAssert.checkEquals(
                Long.MAX_VALUE,
                notified.get(0),
                "infinity key watcher value clamped at Long.MAX_VALUE");

        final BigCountTable truth = new BigCountTable();
        oracle.forEach(truth::setExact);
        final int mismatches = ledger.verifyAgainstIndependentTruth(truth);
        FixtureAssert.checkEquals(0, mismatches, "independent BigInteger truth mismatch must be 0");
    }

    /** Adds a signed delta, never below zero (the ledger's contract for extractions). */
    private static void addClamped(final Map<Integer, BigInteger> oracle, final int key, final BigInteger delta) {
        oracle.put(key, oracle.getOrDefault(key, BigInteger.ZERO).add(delta).max(BigInteger.ZERO));
    }
}
