package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.api.ProviderCycle;
import com.syaru.ae2craftingoptimizer.v3.core.DispatchLane;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor;
import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * One task's copies over several providers of its pattern against AE2 15.4.10's crafting CPU, which sweeps the
 * pattern's providers one copy each from where its cycle stands ({@code CraftingProviderList}), passes over a busy or
 * refusing provider, and stops its cycle after the provider of the last copy once the task is done (a sweep that goes
 * the whole way round leaves the cycle where it was). Every provider ends with the copies AE2's sweeps give it, the
 * same providers end busy, the task's cursor stands where AE2's cycle stands, and the providers are asked about once
 * each, however many copies: three and ten providers, even and uneven room, a first provider with a huge buffer,
 * providers busy from the start or busy after a partial copy, providers that take a few copies per call, and random
 * worlds.
 */
public final class ProviderRoundRobinFixture {
    private static final int PATTERN = 60;

    private ProviderRoundRobinFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("ProviderRoundRobinFixture: PASS");
    }

    public static void runAll() {
        named();
        shrunkList();
        final Random random = new Random(Long.getLong("aco.bigSeed", 20_261_220L));
        long worstCalls = 0L;
        for (int c = 0; c < 3_000; c++) {
            worstCalls = Math.max(worstCalls, randomWorld(random, c));
        }
        FixtureAssert.check(worstCalls <= 4L, "a provider that takes what it is asked is asked a few times at most: "
                + worstCalls);
        System.out.println("  3,000 random worlds equal AE2's sweeps; at most " + worstCalls + " asks per provider "
                + "(providers that take all they are asked for)");
    }

    /** A list that lost providers after a turn was read: the turn counts round what is left, and nothing is out of bounds. */
    private static void shrunkList() {
        final List<String> providers = new ArrayList<>(List.of("a", "b", "c", "d", "e"));
        final ProviderCycle.Turn<String> turn = new ProviderCycle.Turn<>(providers);
        turn.at(4);
        FixtureAssert.check("e".equals(turn.next()) && "a".equals(turn.next()), "round the whole list");
        providers.subList(2, 5).clear();
        for (int index = -3; index <= 7; index++) {
            turn.at(index);
            FixtureAssert.checkEquals(Math.floorMod(index, 2), turn.at(), "index " + index + " of a list of two");
            FixtureAssert.check(providers.get(Math.floorMod(index, 2)).equals(turn.next()), "the provider at " + index);
        }
        providers.clear();
        turn.at(4);
        FixtureAssert.check(turn.at() == 0 && !turn.hasNext(), "an empty list has no turn");
        providers.add("f");
        FixtureAssert.check("f".equals(turn.next()), "and starts at its first once it has one");
    }

    /** A provider: the copies it takes in all (a partial last copy counted), per call, and whether it ends busy. */
    private record Provider(long room, long perCall, boolean busyAtLimit, boolean busyAtStart) {
        static Provider of(final long room) {
            return new Provider(room, Long.MAX_VALUE, false, false);
        }
    }

    /** The scripted providers: each takes up to its room, at most {@code perCall} per call. */
    private static final class Sink implements BatchSink {
        final Provider[] providers;
        final long[] taken;
        final boolean[] busy;
        int calls;

        Sink(final Provider[] providers) {
            this.providers = providers;
            this.taken = new long[providers.length];
            this.busy = new boolean[providers.length];
            for (int i = 0; i < providers.length; i++) {
                busy[i] = providers[i].busyAtStart();
            }
        }

        @Override
        public List<ProviderBinding> providersFor(final int patternId) {
            final List<ProviderBinding> list = new ArrayList<>();
            for (int i = 0; i < providers.length; i++) {
                list.add(new ProviderBinding(i, 100 + i, false, false));
            }
            return list;
        }

        @Override
        public boolean providerBusy(final ProviderBinding binding) {
            return busy[binding.providerId()];
        }

        @Override
        public long pushSlowBatch(final ProviderBinding binding, final FlatPattern pattern, final long max) {
            final int i = binding.providerId();
            calls++;
            if (busy[i]) {
                return 0L;
            }
            final long took = Math.min(Math.min(max, providers[i].perCall()), providers[i].room() - taken[i]);
            taken[i] += took;
            busy[i] = taken[i] == providers[i].room() && providers[i].busyAtLimit();
            return took;
        }

        @Override
        public long queryFastCapacity(final ProviderBinding binding, final FlatPattern pat, final long maxBatch) {
            return 0L;
        }

        @Override
        public boolean pushFastBatch(final ProviderBinding binding, final FlatPattern pat, final long batchCount) {
            return false;
        }

        @Override
        public boolean slowInputsReady(final FlatPattern pat) {
            return true;
        }

        @Override
        public boolean pushSlowSingle(final ProviderBinding binding, final FlatPattern pat) {
            return pushSlowBatch(binding, pat, 1L) == 1L;
        }

        @Override
        public long boundByEnergy(final FlatPattern pat, final long maxBatch) {
            return maxBatch;
        }

        @Override
        public boolean consumeEnergy(final FlatPattern pat, final long executedCount) {
            return true;
        }
    }

    /** AE2's sweeps: the copies of each provider; the cycle's position after them in {@code [count]}. */
    private static long[] ae2(final Provider[] providers, final long copies, final int cursor) {
        final int count = providers.length;
        final long[] taken = new long[count + 1];
        final boolean[] busy = new boolean[count];
        for (int i = 0; i < count; i++) {
            busy[i] = providers[i].busyAtStart();
        }
        int position = cursor;
        long left = copies;
        boolean pushed = true;
        while (left > 0L && pushed) {
            pushed = false;
            for (int step = 0; step < count && left > 0L; step++) {
                final int i = position;
                position = (position + 1) % count;
                if (!busy[i] && taken[i] < providers[i].room()) {
                    taken[i]++;
                    left--;
                    pushed = true;
                    busy[i] = taken[i] == providers[i].room() && providers[i].busyAtLimit();
                }
            }
        }
        taken[count] = position;
        return taken;
    }

    /** One tick of the task over {@code providers}; the asks per provider. */
    private static long check(final String name, final Provider[] providers, final long copies, final int cursor) {
        final int count = providers.length;
        final Sink sink = new Sink(providers);
        final UnifiedJob job = job(copies);
        final TaskState task = job.tasks().get(0);
        task.advanceCursor(cursor, count);
        final long pushed = new BatchExecutor(catalog()).executeTick(job, Integer.MAX_VALUE, sink, new WaitingBitMask());
        final long[] expected = ae2(providers, copies, cursor);
        final long total = Arrays.stream(expected, 0, count).sum();
        FixtureAssert.checkEquals(total, pushed, name + ": the copies pushed");
        FixtureAssert.checkEquals(Arrays.toString(Arrays.copyOf(expected, count)), Arrays.toString(sink.taken),
                name + ": each provider's copies");
        FixtureAssert.checkEquals((int) expected[count], task.roundRobinCursor(), name + ": where the cycle stands");
        return (sink.calls + count - 1) / count;
    }

    private static void named() {
        final Provider free = Provider.of(Long.MAX_VALUE / 4);
        checkEquals("3 free providers, 10 copies", new Provider[] {free, free, free}, 10L, 0, "[4, 3, 3]");
        checkEquals("room 100, 1, 100", new Provider[] {Provider.of(100), Provider.of(1), Provider.of(100)}, 10L, 0,
                "[5, 1, 4]");
        final Provider huge = Provider.of(1_000_000_000L);
        final Provider[] ten = new Provider[10];
        Arrays.fill(ten, Provider.of(500));
        ten[0] = huge;
        checkEquals("a huge first buffer and nine of 500", ten, 1_000L, 0, "[100, 100, 100, 100, 100, 100, 100, 100, 100, 100]");
        check("a huge first buffer, past the others' room", ten, 10_000L, 3);
        final Provider[] mixed = {Provider.of(7), new Provider(3, Long.MAX_VALUE, true, false), free,
            new Provider(50, Long.MAX_VALUE, false, true), new Provider(40, 4, false, false), Provider.of(0),
            free, new Provider(12, 5, true, false), Provider.of(2), free};
        for (int cursor = 0; cursor < mixed.length; cursor++) {
            check("ten mixed providers from " + cursor, mixed, 200L, cursor);
            check("ten mixed providers past their room from " + cursor, mixed, 100_000L, cursor);
        }
        final long asks = check("ten providers, a million copies", tenOf(free), 1_000_000L, 7);
        FixtureAssert.check(asks == 1L, "each provider is asked once for its share of a million copies: " + asks);
    }

    private static Provider[] tenOf(final Provider provider) {
        final Provider[] providers = new Provider[10];
        Arrays.fill(providers, provider);
        return providers;
    }

    private static void checkEquals(final String name, final Provider[] providers, final long copies, final int cursor,
            final String shares) {
        check(name, providers, copies, cursor);
        FixtureAssert.checkEquals(shares, Arrays.toString(Arrays.copyOf(ae2(providers, copies, cursor), providers.length)),
                name + ": AE2's own shares");
    }

    private static long randomWorld(final Random random, final int index) {
        final int count = 2 + random.nextInt(11);
        final Provider[] providers = new Provider[count];
        for (int i = 0; i < count; i++) {
            final long room = switch (random.nextInt(5)) {
                case 0 -> 0L;
                case 1 -> Long.MAX_VALUE / 4;
                case 2 -> random.nextInt(4);
                default -> random.nextInt(400);
            };
            providers[i] = new Provider(room, random.nextInt(4) == 0 ? 1 + random.nextInt(7) : Long.MAX_VALUE,
                    random.nextBoolean(), random.nextInt(8) == 0);
        }
        final long copies = 1L + random.nextInt(random.nextBoolean() ? 30 : 3_000);
        final long asks = check("random world " + index, providers, copies, random.nextInt(count));
        return Arrays.stream(providers).allMatch(p -> p.perCall() == Long.MAX_VALUE) ? asks : 0L;
    }

    private static PatternCatalog catalog() {
        final FlatPattern pattern = new FlatPattern(PATTERN, FlatSide.of(new int[] {0}, new long[] {1L}),
                FlatSide.of(new int[] {1}, new long[] {1L}), DispatchLane.SLOW_AE2);
        return new PatternCatalog() {
            @Override
            public FlatPattern patternById(final int patternId) {
                return patternId == PATTERN ? pattern : null;
            }

            @Override
            public List<FlatPattern> patternsProducing(final int keyId) {
                return Collections.emptyList();
            }
        };
    }

    private static UnifiedJob job(final long copies) {
        final BigInteger execs = BigInteger.valueOf(copies);
        final UnifiedPlan plan = new UnifiedPlanBuilder(9, execs).addExtracted(0, execs).addTask(PATTERN, execs)
                .build(execs, false);
        return new UnifiedJob(UUID.randomUUID(), 3, plan, 0L);
    }
}
