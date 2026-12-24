package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.ledger.FlatNetworkLedger;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.stacks.AEKey;
import appeng.me.storage.NetworkStorage;
import java.lang.reflect.Field;
import java.util.Map;

/**
 * SB01 (regression fixture of the 2.0.6 baseline, re-expressed on the v2 ledger): external mounts
 * such as storage buses are read in full every update and only their difference is published. Checked
 * against AE2's own update: initial publication, unchanged duplicate mounts, remount order, unmounting
 * one duplicate, ordered complete changes equal to a full rebuild, failure and re-entry gaps, empty
 * observation gaps, a large change set, and a long history of single-key changes.
 */
public final class StorageBusReadSetFixture {
    private static final AEKey IRON = new FixtureSupport.Key("iron");
    private static final AEKey GOLD = new FixtureSupport.Key("gold");
    private static final AEKey COPPER = new FixtureSupport.Key("copper");

    private StorageBusReadSetFixture() {
    }

    public static void main(String[] args) throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Bus first = bus(IRON, 18, GOLD, 7);
        LedgerWorld.Bus second = bus(IRON, 6, null, 0);
        world.network.mount(0, first);
        world.network.mount(0, second);
        world.network.mount(0, first);
        world.step();
        check(world.host.stacks.get(IRON) == 18 + 6 + 18, "initial publications with a duplicate mount");

        world.step();
        check(world.host.events.isEmpty() && world.referenceEvents.isEmpty(), "unchanged duplicate mounts");

        world.network.unmount(first);
        world.network.unmount(second);
        world.network.unmount(first);
        world.network.mount(0, second);
        world.network.mount(0, first);
        world.network.mount(0, first);
        world.step();
        check(world.host.events.isEmpty(), "remount order changes nothing published");

        world.network.unmount(first);
        world.step();
        check(world.host.stacks.get(IRON) == 18 + 6 && world.host.events.size() == 2, "unmount one duplicate");

        world.network.mount(0, first);
        world.step();
        first.rows.put(IRON, 20);
        first.rows.put(COPPER, 3);
        first.rows.removeLong(GOLD);
        world.step();
        check(world.host.events.size() == 3, "ordered complete changes: iron, copper, gold withdrawn");
        check(world.host.stacks.get(IRON) == 46 && world.host.stacks.get(COPPER) == 6
                && world.host.stacks.get(GOLD) == 0, "network sum includes both copies of the mount");
        checkFullRebuild(world);

        failureAndReentryGaps(world, first);
        emptyObservationGaps(world);
        largeChangeSet(world, first);
        retainedHistory(world, second);
        System.out.println("SB01 storage bus read set fixture passed");
    }

    private static LedgerWorld.Bus bus(AEKey key, long amount, AEKey other, long otherAmount) {
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        bus.rows.put(key, amount);
        if (other != null) {
            bus.rows.put(other, otherAmount);
        }
        return bus;
    }

    /** The difference-maintained totals equal a ledger built from nothing on the same mounts. */
    private static void checkFullRebuild(LedgerWorld world) {
        LedgerWorld.Host rebuilt = new LedgerWorld.Host(world.network);
        check(new FlatNetworkLedger().update(rebuilt, world.tick), "a fresh ledger serves the update");
        Map<AEKey, Long> fresh = FixtureSupport.snapshot(rebuilt.stacks);
        check(fresh.equals(FixtureSupport.snapshot(world.host.stacks)), "delta equals full rebuild");
    }

    /**
     * Re-entry (mounts in use) declines the update and AE2's own update runs instead; changes made in
     * that gap are published by AE2. The next ledger update starts from scratch and must be exact.
     */
    private static void failureAndReentryGaps(LedgerWorld world, LedgerWorld.Bus bus)
            throws ReflectiveOperationException {
        Field inUse = NetworkStorage.class.getDeclaredField("mountsInUse");
        inUse.setAccessible(true);
        inUse.set(world.network, true);
        check(!world.ledger.update(world.host, world.tick + 1), "re-entrant update is declined");
        inUse.set(world.network, false);
        bus.rows.put(GOLD, 11);
        bus.rows.removeLong(COPPER);
        world.referenceOnly();
        world.step();
        check(world.host.events.isEmpty() && world.referenceEvents.isEmpty(), "reentry gap: nothing left to publish");
        bus.rows.put(GOLD, 12);
        world.step();
        check(world.host.events.size() == 1, "after the gap the difference update resumes");
        world.ledger.invalidate();
        bus.rows.put(IRON, 21);
        world.referenceOnly();
        world.step();
        check(world.host.events.isEmpty(), "failure gap (invalidated ledger): exact again");
    }

    private static void emptyObservationGaps(LedgerWorld world) throws ReflectiveOperationException {
        for (int i = 0; i < 50; i++) {
            world.step();
            check(world.host.events.isEmpty() && world.referenceEvents.isEmpty(), "empty polls publish nothing");
        }
    }

    private static void largeChangeSet(LedgerWorld world, LedgerWorld.Bus bus) throws ReflectiveOperationException {
        for (int i = 0; i < 257; i++) {
            bus.rows.put(new FixtureSupport.Key("lot-" + i), 1);
        }
        world.step();
        check(world.host.events.size() == 257 * 2 - 257, "a large change set is published in full once");
        bus.rows.keySet().removeIf(key -> key.toString().startsWith("lot-"));
        world.step();
    }

    private static void retainedHistory(LedgerWorld world, LedgerWorld.Bus bus) throws ReflectiveOperationException {
        for (long amount = 2; amount < 258; amount++) {
            bus.rows.put(IRON, amount);
            world.step();
            check(world.host.events.size() == 1, "each single-key change is one notification");
        }
    }
}
