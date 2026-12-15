package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.lang.reflect.Proxy;
import java.util.Random;

/** Check the old list order when queues change size and jobs share scratch buffers. */
public final class ParkedOrderFixture {
    private final Random random = new Random(74611L);
    private final IntArrayList actual = new IntArrayList();
    private final ParkedTasks queues = new ParkedTasks(actual);
    private final long[] versions = new long[131];
    private long epoch;
    private final BatchSink sink = (BatchSink) Proxy.newProxyInstance(BatchSink.class.getClassLoader(),
            new Class<?>[]{BatchSink.class}, (self, method, args) -> switch (method.getName()) {
                case "networkVersion" -> epoch;
                case "networkKeyVersion" -> versions[(int) args[0]];
                default -> throw new AssertionError(method);
            });

    public static void runAll() {
        var test = new ParkedOrderFixture();
        for (int i = 0; i < 300; i++) {
            test.job(i % 3 == 0 ? i % 7 : test.random.nextInt(1400));
        }
        System.out.println("Parked order: 300 jobs, 2400 passes, same FIFO, version and supply order");
    }

    private void job(int count) {
        var table = new BigCountTable();
        var groups = new Int2ObjectOpenHashMap<IntArrayList>();
        var any = new IntArrayList();
        var expected = new IntArrayList();
        actual.clear();
        boolean[] waiting = new boolean[count];
        queues.start(count);
        queues.wake(table, sink, actual);
        if (!actual.isEmpty()) throw new AssertionError("previous job leaked");
        for (int pass = 0; pass < 8; pass++) {
            for (int i = count - 1; i >= 0; i--) {
                if (waiting[i]) continue;
                int k = random.nextInt(4) == 0 ? -1 : random.nextInt(versions.length);
                waiting[i] = true;
                queues.park(i, k, sink);
                if (k < 0) {
                    any.add(i);
                } else {
                    if (!groups.containsKey(k)) groups.put(k, new IntArrayList());
                    groups.get(k).add(i);
                }
            }
            actual.clear();
            expected.clear();
            if (pass % 4 != 0) {
                for (int j = 0; j < 46; j++) {
                    int key = j == 0 ? 0 : random.nextInt(versions.length);
                    table.addLong(key, 1L);
                    var group = groups.remove(key);
                    if (group != null) expected.addAll(group);
                }
            }
            if ((pass & 1) != 0) {
                epoch++;
                boolean[] changed = new boolean[versions.length];
                for (int k = 0; k < versions.length; k++) {
                    if (random.nextBoolean()) {
                        changed[k] = true;
                        versions[k]++;
                    }
                }
                var iter = Int2ObjectMaps.fastIterator(groups);
                while (iter.hasNext()) {
                    var row = iter.next();
                    if (changed[row.getIntKey()]) {
                        expected.addAll(row.getValue());
                        iter.remove();
                    }
                }
            }
            if (pass % 4 != 0) {
                expected.addAll(any);
                any.clear();
            }
            queues.wake(table, sink, actual);
            if (!actual.equals(expected)) throw new AssertionError("wake order/count at pass " + pass);
            for (int i : actual) {
                if (!waiting[i]) throw new AssertionError("duplicate");
                waiting[i] = false;
            }
        }
    }
}
