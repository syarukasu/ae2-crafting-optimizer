package com.syaru.ae2craftingoptimizer.runtime;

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
 * AE2 would, whatever ACO does around it. The provider round robin, the push result, the send list of a
 * partial insert and a failing provider are all as in AE2, and patterns or providers ACO does not know
 * stay on AE2's own path.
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
        roundRobinWithAShortTask();
        unknownPatternsAndProvidersStaySlow();
        pushResultIsPassedThrough();
        adapterRemainderGoesToTheSendList();
        remainderNeverWithoutSide();
        pendingSendsBlockFastPushes();
        providerFaultPropagates();
        System.out.println("R01 single crafting provider execution fixture passed");
    }

    private static GenericStack[] out(AEKey key, long amount) {
        return new GenericStack[] {new GenericStack(key, amount)};
    }

    private static CpuWorld.Input in(AEKey key, long amount) {
        return new CpuWorld.Input(new GenericStack(key, 1), amount, null);
    }

    /** Two providers per pattern; one task waits for stock, the other runs: cursors equal AE2's. */
    private static void roundRobinWithAShortTask() {
        CpuWorld[] worlds = {new CpuWorld(false), new CpuWorld(true)};
        for (CpuWorld world : worlds) {
            world.inventory.insert(V, 50_000, Actionable.MODULATE);
            world.task(world.pattern(out(Z, 1), in(X, 7)), 40, world.provider(1), world.provider(2));
            world.task(world.pattern(out(W, 1), in(V, 1)), 50_000, world.provider(3), world.provider(4));
        }
        for (int tick = 0; tick < 15; tick++) {
            for (CpuWorld world : worlds) {
                world.tick(97 + tick);
                if (tick % 4 == 1) {
                    world.inventory.insert(X, 23, Actionable.MODULATE);
                }
            }
        }
        CpuWorld.assertSame(worlds[0], worlds[1], "round robin with a short task");
        check(worlds[1].extractionAttempts < worlds[0].extractionAttempts, "the short task's extraction was skipped");
        check(worlds[1].passes <= worlds[0].passes, "never more passes than AE2");
        System.out.println("  round robin with a short task: equal to AE2, passes " + worlds[0].passes + " -> "
                + worlds[1].passes);
    }

    /** A pattern that is not an AE2 processing pattern and a provider that is not AE2's stay slow. */
    private static void unknownPatternsAndProvidersStaySlow() {
        CpuWorld world = new CpuWorld(true);
        CpuWorld.Pattern pattern = world.pattern(out(Z, 1), in(X, 1));
        check(FlatPattern.of(pattern) == null, "a foreign pattern class is not flattened");
        check(Lanes.classifyStructure(new Object(), pattern) == DispatchLane.SLOW, "a foreign provider is slow");
        check(Lanes.classifyStructure(world.provider(1), pattern) == DispatchLane.SLOW, "a provider wrapper is slow");
    }

    /**
     * The push hook only observes: outside a pass it does nothing, and once a pass is over its guard no
     * longer answers for any provider or extraction.
     */
    private static void pushResultIsPassedThrough() {
        CpuWorld world = new CpuWorld(true);
        CpuWorld.Pattern pattern = world.pattern(out(Z, 1), in(X, 1));
        CpuWorld.Provider provider = world.provider(1);
        world.inventory.insert(X, 3, Actionable.MODULATE);
        world.task(pattern, 3, provider);
        world.tick(10);
        Map<String, Object> before = world.state();
        PassContext.onRefused(provider, pattern);
        check(before.equals(world.state()) && !PassContext.refuses(provider, pattern),
                "a refusal outside a pass changes nothing");

        LoopGuard gate = new LoopGuard();
        PushRefusals refusals = new PushRefusals();
        gate.begin(new Object(), world.inventory, details -> List.of(), 1);
        refusals.begin(1);
        PassContext.onRefused(provider, world.pattern(out(W, 1), in(V, 1)));
        gate.end();
        check(!PassContext.refuses(provider, pattern), "a closed pass refuses nothing");
        check(!PassContext.skipExtraction(world.inventory, pattern), "a closed pass never skips");
    }

    /**
     * The batch sink inserts like the provider: a remainder (the target took less than its SIMULATE
     * promised) goes to the send list with the send list's side set, so AE2's {@code sendStacksOut}
     * delivers it instead of throwing; probes are exact.
     */
    private static void adapterRemainderGoesToTheSendList() {
        CpuWorld world = new CpuWorld(true);
        CpuWorld.Provider provider = world.provider(1);
        provider.machine.capacity.put(X, 10L);
        FlatPattern pattern = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3)));
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7);
        check(sink.probeMaxBatches(pattern, 100) == 3, "probe: 3 copies of 3 fit into 10");
        check(sink.probeMaxBatches(pattern, 2) == 2, "probe is limited by the caller");
        check(sink.insertBatches(pattern, 3) == InsertOutcome.COMPLETE && provider.sendDirection == null,
                "3 copies are inserted whole");
        check(sink.probeMaxBatches(pattern, 100) == 0, "a single X left: nothing fits");
        check(sink.insertBatches(pattern, 2) == InsertOutcome.PARTIAL_QUEUED, "a partial insert is still a push, as in AE2");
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
        CpuWorld world = new CpuWorld(true);
        CpuWorld.Provider provider = world.provider(1);
        FlatPattern pattern = FlatPatterns.build(world.pattern(out(Z, 1), in(X, 3)));
        AdapterSink sideless = new AdapterSink(provider, provider.machine, null, 7);
        check(!sideless.ready() && sideless.insertBatches(pattern, 2) == InsertOutcome.REFUSED
                && provider.machine.contents.isEmpty() && provider.sendList.isEmpty(),
                "a sink without a side inserts nothing");
        provider.sendList.put(X, 1);
        provider.sendDirection = Direction.EAST;
        AdapterSink north = new AdapterSink(provider, provider.machine, Direction.NORTH, 7);
        check(!north.ready() && north.insertBatches(pattern, 2) == InsertOutcome.REFUSED,
                "another side's send list refuses the batch");
        check(provider.machine.contents.isEmpty() && provider.sendList.getLong(X) == 1
                && provider.sendDirection == Direction.EAST, "and leaves the provider untouched");
        provider.sendDirection = Direction.NORTH;
        check(!north.ready(), "a send list on the sink's own side refuses too: fast pushes never add to one");
        provider.sendList.clear();
        provider.sendDirection = null;
        provider.machine.capacity.put(X, 0L);
        check(north.insertBatches(pattern, 2) == InsertOutcome.REFUSED && provider.sendList.isEmpty()
                && provider.sendDirection == null, "a target that takes nothing: refused, no side effect");
        provider.machine.capacity.put(X, 4L);
        check(north.insertBatches(pattern, 2) == InsertOutcome.PARTIAL_QUEUED && provider.sendList.getLong(X) == 2
                && provider.sendDirection == Direction.NORTH, "a lying target's remainder gets the side");
        provider.flush();
        check(provider.sendList.getLong(X) == 2, "sendStacksOut with a side keeps the rest without throwing");
    }

    /**
     * A provider whose send list holds items takes no fast push, however much its target has room for,
     * and a huge batch limit (a quantum computer's operation budget) never overflows a long.
     */
    private static void pendingSendsBlockFastPushes() {
        CpuWorld world = new CpuWorld(true);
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
        check(sink.insertBatches(heavy, fit) == InsertOutcome.COMPLETE && provider.sendList.isEmpty(),
                "the probed batch fits whole");
    }

    /** A provider that throws: the exception leaves executeCrafting as in AE2 and the next pass runs. */
    private static void providerFaultPropagates() {
        CpuWorld[] worlds = {new CpuWorld(false), new CpuWorld(true)};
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
