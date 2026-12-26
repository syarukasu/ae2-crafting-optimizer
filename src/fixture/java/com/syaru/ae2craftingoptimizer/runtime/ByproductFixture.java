package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.runtime.patterns.ByproductIndex;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a pattern makes besides its first output ({@link ByproductIndex}) is listed, planned and made as any output: after
 * the patterns that make it first, by priority, never what a pattern only gives back. A craft whose outputs an order
 * needs both of is made once for both; an order of a byproduct ends with it delivered and the rest in the network.
 */
public final class ByproductFixture {
    private final AEKey water = key("water", BigWorld.FLUIDS);
    private final AEKey hydrogen = key("hydrogen", BigWorld.FLUIDS);
    private final AEKey oxygen = key("oxygen", BigWorld.FLUIDS);
    private final AEKey ore = key("ore", BigWorld.ITEMS);
    private final AEKey oxide = key("oxide", BigWorld.ITEMS);
    private final AEKey metal = key("metal", BigWorld.ITEMS);
    private final AEKey mold = key("mold", BigWorld.ITEMS);
    private final AEKey plate = key("plate", BigWorld.ITEMS);
    private final AEKey rocket = key("rocket", BigWorld.ITEMS);
    private final BigWorld.Pattern split = pattern("split", List.of(of(hydrogen, 200), of(oxygen, 100)), of(water, 200));
    private final BigWorld.Pattern smelt = pattern("smelt", List.of(of(metal, 1), of(oxygen, 50)), of(ore, 1));
    private final BigWorld.Pattern heat = pattern("heat", List.of(of(oxygen, 1_000)), of(oxide, 1));
    private final BigWorld.Pattern cast = pattern("cast", List.of(of(plate, 1), of(mold, 1)), of(metal, 1), of(mold, 1));
    private final BigWorld.Pattern fuel = pattern("fuel", List.of(of(rocket, 1)), of(hydrogen, 2_000), of(oxygen, 1_000));

    private ByproductFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        ByproductFixture fixture = new ByproductFixture();
        fixture.listed();
        fixture.keptKeys();
        fixture.ordered();
        fixture.madeOnceForBoth();
        fixture.afterFirstOutputs();
        fixture.made();
        System.out.println("Byproduct fixture passed");
    }

    private void listed() {
        ByproductIndex index = index();
        check(List.copyOf(index.withPatterns(oxygen, List.of(heat))).equals(List.of(heat, smelt, split)),
                "oxygen: its own pattern, then the others by priority: " + index.withPatterns(oxygen, List.of(heat)));
        check(index.withPatterns(hydrogen, List.of(split)).equals(List.of(split)), "a first output is listed as before");
        check(index.withPatterns(mold, List.of()).isEmpty(), "a mold that comes back is not made");
        check(index.withKeys(Set.of(metal), null).equals(Set.of(metal, oxygen)), "oxygen can be ordered: "
                + index.withKeys(Set.of(metal), null));
        check(index.withKeys(Set.of(metal), key -> key != oxygen).equals(Set.of(metal)), "the caller's filter holds");
        check(index.fuzzy(oxygen, key -> true) == oxygen && index.fuzzy(mold, key -> true) == null, "the fuzzy search");
        check(index.fuzzy(oxygen, null) == oxygen && index.fuzzy(mold, null) == null, "no filter takes every key");
    }

    /** AE2 hands out one view of its keys for good: the answer is kept for it, and made anew once the view has grown. */
    private void keptKeys() {
        ByproductIndex index = index();
        Set<AEKey> own = new HashSet<>(Set.of(metal));
        Set<AEKey> view = Collections.unmodifiableSet(own);
        Set<AEKey> all = index.withKeys(view, null);
        check(all.equals(Set.of(metal, oxygen)) && index.withKeys(view, null) == all, "kept for the same view: " + all);
        check(own.equals(Set.of(metal)), "AE2's own keys are left alone: " + own);
        own.add(plate);
        check(index.withKeys(view, null).equals(Set.of(metal, plate, oxygen)), "the view has grown: "
                + index.withKeys(view, null));
        check(index.withKeys(Set.of(rocket), null).equals(Set.of(rocket, oxygen)), "another set, another answer");
        check(index.withKeys(view, key -> key == oxygen).equals(Set.of(metal, plate, oxygen)), "a filter is never kept");
        check(index.withKeys(view, key -> false).equals(own), "a filter that takes none");
        Set<AEKey> fresh = new HashSet<>(Set.of(ore));
        check(index.withKeys(fresh, null) == fresh && fresh.equals(Set.of(ore, oxygen)), "AE2's set for one answer: " + fresh);
    }

    private ByproductIndex index() {
        Map<IPatternDetails, List<ICraftingProvider>> methods = new LinkedHashMap<>();
        methods.put(split, List.of(provider(1)));
        methods.put(cast, List.of(provider(9)));
        methods.put(heat, List.of(provider(0)));
        methods.put(smelt, List.of(provider(-3), provider(5)));
        return new ByproductIndex(methods);
    }

    private static ICraftingProvider provider(int priority) {
        return BigWorld.proxy(ICraftingProvider.class, (m, a) -> {
            check("getPatternPriority".equals(m.getName()), m.getName());
            return priority;
        });
    }

    /** A network of {@code patterns}, each listed under its first output, and then as {@link ByproductIndex} lists them. */
    private static BigWorld world(BigWorld.Pattern... patterns) {
        BigWorld world = new BigWorld();
        Map<IPatternDetails, List<ICraftingProvider>> methods = new LinkedHashMap<>();
        for (BigWorld.Pattern pattern : patterns) {
            world.patterns.computeIfAbsent(pattern.getPrimaryOutput().what(), key -> new ArrayList<>()).add(pattern);
            methods.put(pattern, List.of(provider(0)));
        }
        ByproductIndex index = new ByproductIndex(methods);
        for (AEKey key : index.withKeys(Set.copyOf(world.patterns.keySet()), null)) {
            world.patterns.put(key, List.copyOf(index.withPatterns(key, world.patterns.getOrDefault(key, List.of()))));
        }
        return world;
    }

    private static BigPlan plan(BigWorld world, AEKey what, long amount) {
        return new BigCalculation(world.service, null, BigStock.of(world.stock), what).run(BigInteger.valueOf(amount), false);
    }

    private static long crafts(BigPlan plan, IPatternDetails pattern) {
        return plan.items().crafts().getOrDefault(pattern, BigInteger.ZERO).longValueExact();
    }

    private void ordered() {
        BigWorld world = world(split);
        world.stock.add(water, 10_000);
        BigPlan plan = plan(world, oxygen, 1_000);
        check(!plan.is(BigPlan.SIMULATION) && crafts(plan, split) == 10 && plan.items().used().get(water).intValue() == 2_000,
                "1000 oxygen: 10 splits of 200 water: " + plan.items().crafts());
    }

    private void madeOnceForBoth() {
        BigWorld world = world(fuel, split);
        world.stock.add(water, 100_000);
        BigPlan plan = plan(world, rocket, 3);
        check(!plan.is(BigPlan.SIMULATION) && crafts(plan, split) == 30 && plan.items().used().get(water).intValue() == 6_000,
                "the splits for the hydrogen give the oxygen too: " + plan.items().crafts());
    }

    private void afterFirstOutputs() {
        BigWorld world = world(split, heat);
        world.stock.add(water, 10_000);
        world.stock.add(oxide, 1);
        BigPlan one = plan(world, oxygen, 1_000);
        check(crafts(one, heat) == 1 && crafts(one, split) == 0, "its own pattern first: " + one.items().crafts());
        BigPlan more = plan(world, oxygen, 1_500);
        check(!more.is(BigPlan.SIMULATION) && crafts(more, split) >= 5, "the byproduct where that falls short: "
                + more.items().crafts());
    }

    private void made() {
        BigWorld network = world(split);
        network.stock.add(water, 10_000);
        UnifiedJobFixture.World world = new UnifiedJobFixture.World(network);
        check(UnifiedSubmit.submit(world.grid, world.plan(oxygen, 950), -1, 0).isAccepted(), "submitted");
        world.tickUntilIdle(500);
        check(!world.slot.busy() && world.stock(oxygen).intValue() == 1_000 && world.stock(hydrogen).intValue() == 2_000
                && world.stock(water).intValue() == 8_000, "950 oxygen ordered: all 10 splits' products are in the network, "
                + world.stock(oxygen) + " oxygen, " + world.stock(hydrogen) + " hydrogen, " + world.stock(water) + " water");
    }

    private static AEKey key(String name, appeng.api.stacks.AEKeyType type) {
        return new BigWorld.Key(name, type, null, 0, 0);
    }

    private static GenericStack of(AEKey key, long amount) {
        return new GenericStack(key, amount);
    }

    private static BigWorld.Pattern pattern(String name, List<GenericStack> outputs, GenericStack... inputs) {
        BigWorld.Input[] slots = new BigWorld.Input[inputs.length];
        for (int slot = 0; slot < slots.length; slot++) {
            slots[slot] = new BigWorld.Input(new GenericStack[] {new GenericStack(inputs[slot].what(), 1)},
                    inputs[slot].amount(), null, false);
        }
        return new BigWorld.Pattern(name, outputs.toArray(GenericStack[]::new), slots);
    }
}