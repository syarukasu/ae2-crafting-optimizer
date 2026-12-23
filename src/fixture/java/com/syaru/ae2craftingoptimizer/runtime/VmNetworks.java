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

    /** A layered network and its root. */
    record Layered(BigWorld world, AEKey root) {
    }

    /**
     * A network of {@code layers} layers of {@code width} keys: the root takes one of each key of the first layer, every
     * key above the last has two patterns, each making two of it from one each of two keys of the layer below, and the
     * last layer is leaves with {@code stock} times 0.5 to 1.5 each. Every leaf is about as scarce as the others, so the
     * most the stock can plan is where nearly every leaf runs out together: the border of the program of patterns.
     */
    static Layered layered(Random random, int layers, int width, long stock) {
        BigWorld world = new BigWorld();
        AEKey[][] keys = layerKeys(layers, width);
        AEKey root = new BigWorld.Key("layered", BigWorld.ITEMS, null, 1, 0);
        world.add(new BigWorld.Pattern("layered", new GenericStack[] {new GenericStack(root, 1)}, ones(keys[0])));
        for (int layer = 0; layer + 1 < layers; layer++) {
            for (int at = 0; at < width; at++) {
                world.add(twoOf(random, keys, layer, at));
                world.add(twoOf(random, keys, layer, at));
            }
        }
        for (AEKey leaf : keys[layers - 1]) {
            world.stock.add(leaf, stock / 1000 * (500 + random.nextInt(1000)));
        }
        return new Layered(world, root);
    }

    /** The keys of {@code layers} layers of {@code width}. */
    private static AEKey[][] layerKeys(int layers, int width) {
        AEKey[][] keys = new AEKey[layers][width];
        for (int layer = 0; layer < layers; layer++) {
            for (int at = 0; at < width; at++) {
                keys[layer][at] = new BigWorld.Key("l" + layer + "_" + at, BigWorld.ITEMS, null, 1, 0);
            }
        }
        return keys;
    }

    /** One input of one of each of {@code keys}. */
    private static BigWorld.Input[] ones(AEKey... keys) {
        BigWorld.Input[] inputs = new BigWorld.Input[keys.length];
        for (int at = 0; at < keys.length; at++) {
            inputs[at] = new BigWorld.Input(new GenericStack[] {new GenericStack(keys[at], 1)}, 1, null, false);
        }
        return inputs;
    }

    /** A pattern of key {@code at} of {@code layer}: two of it from one each of two keys of the layer below. */
    private static BigWorld.Pattern twoOf(Random random, AEKey[][] keys, int layer, int at) {
        int width = keys[layer].length;
        int first = random.nextInt(width);
        int second = (first + 1 + random.nextInt(width - 1)) % width;
        return new BigWorld.Pattern("l" + layer + "_" + at, new GenericStack[] {new GenericStack(keys[layer][at], 2)},
                ones(keys[layer + 1][first], keys[layer + 1][second]));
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
