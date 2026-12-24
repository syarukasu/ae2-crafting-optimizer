package com.syaru.ae2craftingoptimizer.runtime.bulk;

import com.syaru.ae2craftingoptimizer.runtime.CpuWorld;
import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import net.minecraft.core.Direction;
import java.util.List;
import java.util.Map;

/**
 * R01 of the 2.0.6 baseline on the v2 classes: a crafting provider executes every pattern exactly as
 * AE2 would. The send list of a partial insert and a failing provider are as in AE2, and patterns or
 * providers ACO does not know stay on AE2's own path.
 */
public final class SingleCraftingProviderExecutionFixture {
    private static final AEKeyType ITEMS = FixtureSupport.type("items", 1);
    private static final AEKey X = new FixtureSupport.Key("x", ITEMS);
    private static final AEKey V = new FixtureSupport.Key("v", ITEMS);
    private static final AEKey Z = new FixtureSupport.Key("z", ITEMS);
    private static final AEKey W = new FixtureSupport.Key("w", ITEMS);

    private SingleCraftingProviderExecutionFixture() {
    }

    public static void main(String[] args) {
        unknownPatternsAndProvidersStaySlow();
        adapterRemainderGoesToTheSendList();
        remainderNeverWithoutSide();
        pendingSendsBlockFastPushes();
        inactiveNodeRefusesFastPushes();
        fastPushTellsTheProvider();
        providerFaultPropagates();
        System.out.println("R01 single crafting provider execution fixture passed");
    }

    private static GenericStack[] out(AEKey key, long amount) {
        return new GenericStack[] {new GenericStack(key, amount)};
    }

    private static CpuWorld.Input in(AEKey key, long amount) {
        return new CpuWorld.Input(new GenericStack(key, 1), amount, null);
    }

    /**
     * Review item 3: AE2's {@code pushPattern} refuses while the provider's node is not active (no channel, no power),
     * and {@code getProviders} keeps such a provider; the fast lane refuses it too, untouched, and takes it again
     * once the node is active.
     */
    static void inactiveNodeRefusesFastPushes() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Provider provider = world.provider(1);
        FlatPattern pattern = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3)));
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7);
        provider.active = false;
        check(!sink.ready() && sink.probeMaxBatches(pattern, 5) == 0, "an inactive provider takes no fast batch");
        check(sink.insertBatches(pattern, 2) == DirectBatchSink.Outcome.REFUSED && provider.machine.contents.isEmpty()
                && provider.sendList.isEmpty() && provider.sendDirection == null, "and is left untouched");
        provider.active = true;
        check(sink.ready() && sink.probeMaxBatches(pattern, 5) > 0, "the active provider takes batches again");
        System.out.println("  inactive provider node: no fast push, as AE2's pushPattern refuses");
    }

    /**
     * AE2's push calls {@code onPushPatternSuccess} with the pattern it pushed, which resets the crafting lock and sets
     * it again in a lock mode that locks on a push; a fast batch tells the provider once, with its pattern, and a refused
     * batch does not tell it at all.
     */
    static void fastPushTellsTheProvider() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Provider provider = world.provider(1);
        CpuWorld.Pattern details = world.pattern(out(Z, 1), in(X, 3));
        FlatPattern pattern = FlatPatterns.build(details);
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7).pattern(details);
        check(sink.insertBatches(pattern, 4) == DirectBatchSink.Outcome.COMPLETE && provider.successes == 1
                && provider.succeeded == details, "a batch of 4 copies calls onPushPatternSuccess once, with its pattern");
        provider.active = false;
        check(sink.insertBatches(pattern, 4) == DirectBatchSink.Outcome.REFUSED && provider.successes == 1,
                "a refused batch does not call it");
        System.out.println("  onPushPatternSuccess: once per fast batch, with the pattern pushed");
    }

    /** A pattern that is not an AE2 processing pattern and a provider that is not AE2's stay slow. */
    private static void unknownPatternsAndProvidersStaySlow() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Pattern pattern = world.pattern(out(Z, 1), in(X, 1));
        check(FlatPatterns.of(pattern) == null, "a foreign pattern class is not flattened");
        check(Lanes.fastSink(new Object(), pattern) == null, "a foreign provider is slow");
        check(Lanes.fastSink(world.provider(1), pattern) == null, "a provider wrapper is slow");
    }

    /**
     * The batch sink inserts like the provider: a remainder (the target took less than its SIMULATE
     * promised) goes to the send list with the send list's side set, so AE2's {@code sendStacksOut}
     * delivers it instead of throwing; probes are exact.
     */
    private static void adapterRemainderGoesToTheSendList() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Provider provider = world.provider(1);
        provider.machine.capacity.put(X, 10L);
        FlatPattern pattern = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3)));
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7);
        check(sink.probeMaxBatches(pattern, 100) == 3, "probe: 3 copies of 3 fit into 10");
        check(sink.probeMaxBatches(pattern, 2) == 2, "probe is limited by the caller");
        check(sink.insertBatches(pattern, 3) == DirectBatchSink.Outcome.COMPLETE && provider.sendDirection == null,
                "3 copies are inserted whole");
        check(sink.probeMaxBatches(pattern, 100) == 0, "a single X left: nothing fits");
        check(sink.insertBatches(pattern, 2) == DirectBatchSink.Outcome.PARTIAL_QUEUED, "a partial insert is still a push, as in AE2");
        check(provider.machine.contents.getLong(X) == 10 && provider.sendList.getLong(X) == 5,
                "the remainder is in the send list, as PatternProviderLogic keeps it");
        check(provider.sendDirection == provider.side, "the send list's side is set with the remainder");
        check(provider.isBusy() && sink.targetPos() == 7, "the provider is busy with its send list");
        provider.flush();
        provider.machine.capacity.put(X, 100L);
        provider.flush();
        check(!provider.isBusy() && provider.machine.contents.getLong(X) == 15 && provider.sendDirection == null,
                "the provider's own tick delivers the remainder to that side (no exception)");
    }

    /**
     * Regression of #262: a remainder must never sit in a send list without a side. A sink with no side,
     * or whose provider still has a send list, or whose target takes nothing of the first key, inserts
     * nothing and refuses (the caller keeps its inputs and falls back); a fast lane never adds to a
     * pending send list, and a partial accept queues its remainder with the sink's side.
     */
    static void remainderNeverWithoutSide() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Provider provider = world.provider(1);
        FlatPattern pattern = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3)));
        AdapterSink sideless = new AdapterSink(provider, provider.machine, null, 7);
        check(!sideless.ready() && sideless.insertBatches(pattern, 2) == DirectBatchSink.Outcome.REFUSED
                && provider.machine.contents.isEmpty() && provider.sendList.isEmpty(),
                "a sink without a side inserts nothing");
        provider.sendList.put(X, 1);
        provider.sendDirection = Direction.EAST;
        AdapterSink north = new AdapterSink(provider, provider.machine, Direction.NORTH, 7);
        check(!north.ready() && north.insertBatches(pattern, 2) == DirectBatchSink.Outcome.REFUSED,
                "another side's send list refuses the batch");
        check(provider.machine.contents.isEmpty() && provider.sendList.getLong(X) == 1
                && provider.sendDirection == Direction.EAST, "and leaves the provider untouched");
        provider.sendDirection = Direction.NORTH;
        check(!north.ready(), "a send list on the sink's own side refuses too: fast pushes never add to one");
        provider.sendList.clear();
        provider.sendDirection = null;
        provider.machine.capacity.put(X, 0L);
        check(north.insertBatches(pattern, 2) == DirectBatchSink.Outcome.REFUSED && provider.sendList.isEmpty()
                && provider.sendDirection == null, "a target that takes nothing: refused, no side effect");
        provider.machine.capacity.put(X, 4L);
        check(north.insertBatches(pattern, 2) == DirectBatchSink.Outcome.PARTIAL_QUEUED && provider.sendList.getLong(X) == 2
                && provider.sendDirection == Direction.NORTH, "a lying target's remainder gets the side");
        provider.flush();
        check(provider.sendList.getLong(X) == 2, "sendStacksOut with a side keeps the rest without throwing");
    }

    /**
     * A provider whose send list holds items takes no fast push, however much its target has room for,
     * and a huge batch limit (a quantum computer's operation budget) never overflows a long.
     */
    private static void pendingSendsBlockFastPushes() {
        CpuWorld world = new CpuWorld();
        CpuWorld.Provider provider = world.provider(1);
        FlatPattern pattern = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3)));
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7);
        check(sink.probeMaxBatches(pattern, 10) == 10, "an idle provider takes the batch");
        provider.sendList.put(X, 1);
        check(sink.probeMaxBatches(pattern, 10) == 0, "items still to send: no fast push adds to them");
        provider.sendList.clear();
        long amount = 1L << 40;
        FlatPattern heavy = FlatPatterns.build(world.pattern(out(Z, 1), in(X, amount)));
        long fit = sink.probeMaxBatches(heavy, Long.MAX_VALUE);
        check(fit > 0 && fit <= Long.MAX_VALUE / amount, "a huge budget never overflows a long: " + fit);
        check(sink.insertBatches(heavy, fit) == DirectBatchSink.Outcome.COMPLETE && provider.sendList.isEmpty(),
                "the probed batch fits whole");
    }

    /** A provider that throws: the exception leaves executeCrafting as in AE2 and the next pass runs. */
    private static void providerFaultPropagates() {
        CpuWorld[] worlds = {new CpuWorld(), new CpuWorld()};
        for (CpuWorld world : worlds) {
            world.inventory.insert(X, 1000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 2)), 300, world.provider(1), world.provider(2));
        }
        for (int tick = 0; tick < 6; tick++) {
            for (CpuWorld world : worlds) {
                CpuWorld.Provider faulty = world.allProviders.get(1);
                faulty.failure = tick == 2 ? new IllegalStateException("provider fault") : null;
                try {
                    world.tick(40);
                    check(tick != 2, "the fault reached the caller");
                } catch (IllegalStateException e) {
                    check(tick == 2 && "provider fault".equals(e.getMessage()), "the provider's own exception");
                }
            }
        }
        CpuWorld.assertSame(worlds[0], worlds[1], "provider fault");
        System.out.println("  provider fault: equal to AE2, passes " + worlds[0].passes + " -> " + worlds[1].passes);
    }
}
