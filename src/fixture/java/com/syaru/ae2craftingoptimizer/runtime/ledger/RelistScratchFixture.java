package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.service.StorageService;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.runtime.LedgerWorld;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import net.minecraft.network.chat.Component;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * 3.0.1: a polled mount (an external storage bus) is listed into the ledger's one reused counter, holding no
 * sub-map left over from earlier listings. AE2's {@code KeyCounter.clear()} keeps one empty sub-map per primary
 * key, so a counter only cleared made every bus listing walk every key a full cell scan had listed; the ledger
 * empties it with {@code removeEmptySubmaps} and drops zero rows with {@code removeZeros}. The ledger is
 * compared with AE2's own update after every step (values and notifications, reconciliation with
 * {@code -Daco.diag=true}).
 */
public final class RelistScratchFixture {
    private static final int CELL_KEYS = 512;
    private static final int STEPS = 300;

    private RelistScratchFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        check(AcoFlags.ENABLE_DIAG, "run with -Daco.diag=true");
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Basic cell = new LedgerWorld.Basic();
        Probe bus = new Probe(aeCounter(world.reference), keys("b", 3));
        AEKey[] cellKeys = keys("c", CELL_KEYS);
        for (AEKey key : cellKeys) {
            cell.insert(key, 7, Actionable.MODULATE, null);
        }
        bus.rows.put(bus.keys[0], 5);
        world.network.mount(0, cell);
        world.network.mount(1, bus);
        world.step();
        check(Diag.get(Diag.Counter.LEDGER_FULL_CELL_SCANS) > 0, "the cell was listed in full first");
        run(world, cell, bus, cellKeys);
        check(bus.listings > STEPS, "the bus is listed by the ledger every update: " + bus.listings);
        check(bus.seen.size() == 1, "every bus listing reuses the ledger's one counter: " + bus.seen.size());
        check(Diag.get(Diag.Counter.LEDGER_RECONCILE_ERRORS) == 0, "AE2 listing reconcile errors");
        check(Diag.get(Diag.Counter.LEDGER_BIGINT_ERRORS) == 0, "BigInteger truth errors");
        System.out.println("3.0.1 relist scratch fixture passed (" + bus.listings + " bus listings into one reused"
                + " counter, emptied to no sub-map each time after a " + CELL_KEYS + "-key cell scan)");
    }

    /** Random changes to the cell (journalled) and to the bus (behind the ledger's back), compared every step. */
    private static void run(LedgerWorld world, LedgerWorld.Basic cell, Probe bus, AEKey[] cellKeys)
            throws ReflectiveOperationException {
        Random random = new Random(301);
        for (int step = 0; step < STEPS; step++) {
            AEKey key = cellKeys[random.nextInt(cellKeys.length)];
            if (random.nextBoolean()) {
                cell.insert(key, 1 + random.nextInt(50), Actionable.MODULATE, null);
            } else {
                cell.extract(key, 1 + random.nextInt(50), Actionable.MODULATE, null);
            }
            bus.change(random);
            world.step();
        }
    }

    private static AEKey[] keys(String prefix, int count) {
        AEKey[] keys = new AEKey[count];
        for (int i = 0; i < count; i++) {
            keys[i] = new FixtureSupport.Key(prefix + i);
        }
        return keys;
    }

    /** AE2's own cached counter: AE2 lists into it (its empty sub-maps are removed only after listing). */
    private static KeyCounter aeCounter(StorageService reference) throws ReflectiveOperationException {
        Field field = StorageService.class.getDeclaredField("cachedAvailableStacks");
        field.setAccessible(true);
        return (KeyCounter) field.get(reference);
    }

    /** The number of sub-maps (one per primary key) a counter holds, empty ones included. */
    private static int subMaps(KeyCounter counter) {
        try {
            Field field = KeyCounter.class.getDeclaredField("lists");
            field.setAccessible(true);
            return ((Map<?, ?>) field.get(counter)).size();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("KeyCounter.lists", e);
        }
    }

    /** An external inventory that checks the counter the ledger lists it into. */
    private static final class Probe implements MEStorage {
        final Object2LongOpenHashMap<AEKey> rows = new Object2LongOpenHashMap<>();
        final Set<KeyCounter> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        final AEKey[] keys;
        private final KeyCounter ae2;
        int listings;

        Probe(KeyCounter ae2, AEKey[] keys) {
            this.ae2 = ae2;
            this.keys = keys;
        }

        void change(Random random) {
            AEKey key = keys[random.nextInt(keys.length)];
            long now = Math.max(0, rows.getLong(key) + random.nextInt(21) - 10);
            if (now == 0) {
                rows.removeLong(key);
            } else {
                rows.put(key, now);
            }
        }

        @Override
        public void getAvailableStacks(KeyCounter out) {
            if (listedByLedger()) {
                check(subMaps(out) == 0, "the bus is listed into a counter holding " + subMaps(out) + " sub-maps");
                check(out != ae2, "the ledger does not list into AE2's cached counter");
                seen.add(out);
                listings++;
            }
            for (Object2LongMap.Entry<AEKey> row : rows.object2LongEntrySet()) {
                out.add(row.getKey(), row.getLongValue());
            }
        }

        /** Called by the ledger's own listing of this mount, not by a whole-network listing (AE2's, audits). */
        private static boolean listedByLedger() {
            return StackWalker.getInstance().walk(frames -> frames.skip(2).findFirst())
                    .map(frame -> MountLedger.class.getName().equals(frame.getClassName())).orElse(false);
        }

        @Override
        public Component getDescription() {
            return Component.literal("probe bus");
        }
    }
}
