package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Random crafting networks for the planner: shared sub-DAGs (diamonds), outputs above one, partial stock, emitters,
 * byproducts, substitutes with and without stock, template amounts above one, keys requested in several template
 * amounts, several patterns per key, container items and cycles.
 */
final class VmNetworks {
    private VmNetworks() {
    }

    record Generated(BigWorld world, List<AEKey> keys) {
    }

    static Generated generate(Random random) {
        BigWorld world = new BigWorld();
        List<AEKey> keys = new ArrayList<>();
        int count = 3 + random.nextInt(random.nextBoolean() ? 8 : 30);
        long[] template = new long[count];
        Object family = new Object();
        for (int i = 0; i < count; i++) {
            boolean fluid = random.nextInt(6) == 0;
            Object own = random.nextInt(25) == 0 ? family : null;
            keys.add(new BigWorld.Key("n" + i, fluid ? BigWorld.FLUIDS : BigWorld.ITEMS, own, 1 + random.nextInt(9), 0));
            template[i] = fluid && random.nextBoolean() ? 1000 : random.nextInt(9) == 0 ? 2 + random.nextInt(2) : 1;
        }
        int leaves = 1 + random.nextInt(Math.max(1, count / 3));
        for (int i = 0; i < count; i++) {
            if (i > 0 && random.nextInt(14) == 0) {
                world.emitters.add(keys.get(i));
            }
            int patterns = i >= count - leaves ? (random.nextInt(10) == 0 ? 1 : 0)
                    : random.nextInt(9) == 0 ? 2 : 1;
            for (int p = 0; p < patterns; p++) {
                world.add(pattern(random, keys, template, i, "p" + i + "_" + p));
            }
            if (random.nextInt(3) == 0) {
                long amount = random.nextInt(4) == 0 ? random.nextInt(5_000) : random.nextInt(60);
                world.stock.add(keys.get(i), amount * (random.nextBoolean() ? template[i] : 1));
            }
        }
        return new Generated(world, keys);
    }

    private static BigWorld.Pattern pattern(Random random, List<AEKey> keys, long[] template, int index, String name) {
        int count = keys.size();
        List<GenericStack> outputs = new ArrayList<>();
        long out = 1 + random.nextInt(random.nextBoolean() ? 1 : 4);
        outputs.add(new GenericStack(keys.get(index), out * template[index]));
        if (random.nextInt(8) == 0) {
            outputs.add(new GenericStack(keys.get(random.nextInt(count)), 1 + random.nextInt(2)));
        }
        int slots = 1 + random.nextInt(3);
        BigWorld.Input[] inputs = new BigWorld.Input[slots];
        for (int x = 0; x < slots; x++) {
            int from = random.nextInt(40) == 0 ? random.nextInt(count)
                    : Math.min(count - 1, index + 1 + random.nextInt(Math.max(1, Math.min(4, count - index - 1))));
            long amount = random.nextInt(25) == 0 ? template[from] + 1 : template[from];
            GenericStack primary = new GenericStack(keys.get(from), amount);
            GenericStack[] possible = random.nextInt(9) == 0
                    ? new GenericStack[] {primary, new GenericStack(keys.get(random.nextInt(count)), amount)}
                    : new GenericStack[] {primary};
            AEKey remaining = random.nextInt(30) == 0 ? keys.get(random.nextInt(count)) : null;
            long multiplier = 1 + random.nextInt(random.nextInt(6) == 0 ? 9 : 3);
            inputs[x] = new BigWorld.Input(possible, multiplier, remaining, random.nextInt(12) == 0);
        }
        return new BigWorld.Pattern(name, outputs.toArray(GenericStack[]::new), inputs);
    }
}
