package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import java.lang.invoke.MethodHandles;
import java.util.Random;

/** Exercise the exact AE2 sub-index, including removeZeros, reuse, refusal and split rows. */
public final class MatrixRowsFixture {
    private MatrixRowsFixture() {
    }

    public static void verify(AEKey x, AEKey y) throws ReflectiveOperationException {
        var actual = new KeyCounter();
        var access = MethodHandles.privateLookupIn(KeyCounter.class, MethodHandles.lookup());
        var field = access.findVarHandle(KeyCounter.class, "lists", Reference2ObjectMap.class);
        var buckets = (Reference2ObjectMap<Object, ?>) field.get(actual);
        var row = new MatrixRows.Row<>(buckets);
        row.begin();
        row.add(actual, x, 9);
        Object first = buckets.get(x.getPrimaryKey());
        actual.remove(x, 9);
        actual.removeZeros();
        check(buckets.isEmpty(), "AE2 unlinked the consumed row");
        row.begin();
        row.add(actual, x, 3);
        check(first != null && buckets.get(x.getPrimaryKey()) == first, "same empty bucket reused");
        check(actual.get(x) == 3, "new quantity");
        row.begin();
        row.add(actual, y, 4);
        check(actual.get(x) == 0 && actual.get(y) == 4, "refusal discarded and key changed");
        Random random = new Random(9007L);
        for (int i = 0; i < 12000; i++) {
            KeyCounter fresh = new KeyCounter();
            row.begin();
            for (int j = 0, n = random.nextInt(4) + 1; j < n; j++) {
                AEKey key = random.nextBoolean() ? x : y;
                long amount = random.nextInt(10);
                row.add(actual, key, amount);
                fresh.add(key, amount);
            }
            same(actual, fresh);
            if (i % 4 != 0) {
                actual.remove(x, fresh.get(x));
                actual.remove(y, fresh.get(y));
                actual.removeZeros();
                check(actual.isEmpty(), "matrix consumed one copy");
            }
        }
        System.out.println("  12000 live AE2 matrix rows with refusal, substitutions and zero entries in order");
    }

    private static void same(KeyCounter actual, KeyCounter fresh) {
        var left = actual.iterator();
        var right = fresh.iterator();
        while (right.hasNext()) {
            check(left.hasNext(), "row missing");
            var a = left.next();
            var b = right.next();
            check(a.getKey() == b.getKey() && a.getLongValue() == b.getLongValue(), "row content or order changed");
        }
        check(!left.hasNext(), "unexpected key");
    }

    private static void check(boolean ok, String error) {
        if (!ok) {
            throw new AssertionError(error);
        }
    }
}
