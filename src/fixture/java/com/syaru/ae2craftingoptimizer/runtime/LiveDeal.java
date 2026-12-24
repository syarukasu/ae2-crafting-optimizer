package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.Items;

/**
 * Orders of one pattern that eight providers serve, one after another and at once on CPUs of their own: AE2 keeps the
 * round robin over a pattern's providers for the whole grid, so an order goes on where the one before stopped, and each
 * provider ends with what it gets without ACO. A list that
 * changes starts anew.
 */
public final class LiveDeal {
    private static final int PROVIDERS = 8;
    private final AEKey made = LivePatterns.key(Items.STICK);
    private final AEKey used = LivePatterns.key(Items.STONE);
    private final IPatternDetails pattern = LivePatterns.encoded(Items.STICK, Items.STONE, 1);
    private final LiveWorld world = new LiveWorld();
    private final List<Long> taken = new ArrayList<>();

    private LiveDeal() throws Exception {
        for (int i = 0; i < PROVIDERS; i++) {
            provider();
        }
        world.stock.put(used, 1_000L);
        world.service.onServerEndTick();
    }

    /** {@code args}: {@code aco} where its mixins are applied. */
    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        for (long[] orders : new long[][] {{1, 1, 1, 1, 1}, {3, 3, 3}, {50, 50, 50}, {9, 1, 20, 2}}) {
            new LiveDeal().inTurn(orders);
            new LiveDeal().atOnce(orders);
        }
        new LiveDeal().changed();
    }

    /** A provider that takes every push and gives its outputs back a tick later. */
    private void provider() {
        int index = taken.size();
        taken.add(0L);
        world.provide(BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> List.of(pattern);
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy" -> false;
            case "pushPattern" -> {
                taken.set(index, taken.get(index) + 1L);
                yield world.take((IPatternDetails) a[0], true);
            }
            default -> throw new AssertionError(m.getName());
        }));
    }

    private void order(long amount, CraftingCPUCluster cpu) {
        if (!world.submit(LiveWorld.plan(made, amount, Map.of(used, amount), Map.of(pattern, amount)), null, cpu)
                .successful()) {
            throw new AssertionError("not submitted");
        }
    }

    private void inTurn(long... orders) throws Exception {
        CraftingCPUCluster cpu = world.cpu(3);
        for (long amount : orders) {
            order(amount, cpu);
            ended();
        }
        System.out.println("LIVE deal in turn " + Arrays.toString(orders) + " " + taken);
    }

    private void atOnce(long... orders) throws Exception {
        for (long amount : orders) {
            order(amount, world.cpu(3));
        }
        ended();
        // How many copies each CPU pushes in a tick is its own: only that no provider falls behind is the same.
        long most = taken.stream().mapToLong(Long::longValue).max().orElseThrow();
        long least = taken.stream().mapToLong(Long::longValue).min().orElseThrow();
        System.out.println("LIVE deal at once " + Arrays.toString(orders) + " evenly " + (most - least <= 1L));
    }

    /** A provider joins between two orders. */
    private void changed() throws Exception {
        CraftingCPUCluster cpu = world.cpu(3);
        order(3L, cpu);
        ended();
        provider();
        world.service.onServerEndTick();
        order(2L, cpu);
        ended();
        System.out.println("LIVE deal changed " + taken);
    }

    private void ended() throws Exception {
        if (!world.run(200)) {
            throw new AssertionError("an order did not end");
        }
        long made = world.stock.getOrDefault(this.made, 0L);
        if (made != taken.stream().mapToLong(Long::longValue).sum()) {
            throw new AssertionError("made " + made + " of " + taken);
        }
    }
}
