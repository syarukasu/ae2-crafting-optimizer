package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Orders over small random networks full of recipes that give back a key they take, planned and run as jobs: every plan
 * that lacks nothing finishes. Nine of these networks once stood still for good, the last of such a key gone into
 * another recipe ({@code LoopSeed}); they are run first.
 */
public final class LoopJobFixture {
    private static final int[] ONCE_STOPPED = {2981, 2991, 13714, 300514, 302233, 303805, 304864, 314015, 335391};
    private static final int CASES = 8_000;

    private LoopJobFixture() {
    }

    public static void main(String[] args) throws Exception {
        FixtureSupport.markBootstrapped();
        for (int seed : ONCE_STOPPED) {
            check(finishes(seed), "the order of network " + seed + " is planned");
        }
        int plans = 0;
        for (int seed = 0; seed < CASES; seed++) {
            plans += finishes(20_000_000 + seed) ? 1 : 0;
        }
        check(plans > CASES / 3, "most networks can make their order: " + plans);
        System.out.println("Loop job fixture passed (" + plans + " orders over networks of recipes that go round, all "
                + "finished; " + ONCE_STOPPED.length + " that once stood still too)");
    }

    /** Plans and runs the order of network {@code seed}; false where something is missing. */
    private static boolean finishes(int seed) throws Exception {
        Random random = new Random(seed);
        AEKey[] keys = new AEKey[3 + random.nextInt(4)];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = RecipeVmFixture.key("k" + i);
        }
        BigWorld world = network(random, keys);
        BigInteger amount = BigInteger.valueOf(1 + random.nextInt(8));
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), keys[0]).run(amount, false);
        if (plan.is(BigPlan.SIMULATION)) {
            return false;
        }
        String problem = RealJobStressFixture.job(world, plan);
        check(problem == null, "network " + seed + ": " + problem);
        return true;
    }

    /** Each key above the leaves has a pattern or two of keys below it, half of them giving some key below back. */
    private static BigWorld network(Random random, AEKey[] keys) {
        BigWorld world = new BigWorld();
        int leaf = keys.length - 1 - random.nextInt(2);
        for (int i = 0; i < leaf; i++) {
            int patterns = 1 + (random.nextInt(5) == 0 ? 1 : 0);
            for (int p = 0; p < patterns; p++) {
                pattern(world, random, keys, i, p);
            }
        }
        for (int i = 1; i < keys.length; i++) {
            if (random.nextInt(3) != 0 || i >= leaf) {
                long held = random.nextInt(8);
                if (held > 0) {
                    world.stock.add(keys[i], held);
                }
            }
        }
        return world;
    }

    private static void pattern(BigWorld world, Random random, AEKey[] keys, int made, int number) {
        BigWorld.Input[] inputs = new BigWorld.Input[1 + random.nextInt(3)];
        int last = -1;
        for (int j = 0; j < inputs.length; j++) {
            last = last >= 0 && random.nextInt(2) == 0 ? last : below(random, keys, made);
            inputs[j] = RecipeVmFixture.in(keys[last], random.nextInt(4) == 0 ? 2 : 1);
        }
        List<GenericStack> outputs = new ArrayList<>();
        outputs.add(new GenericStack(keys[made], 1));
        if (random.nextInt(2) == 0) {
            AEKey back = keys[below(random, keys, made)];
            outputs.add(new GenericStack(back, 1 + random.nextInt(4)));
        }
        RecipeVmFixture.add(world, "p" + made + "_" + number, outputs.toArray(new GenericStack[0]), inputs);
    }

    private static int below(Random random, AEKey[] keys, int made) {
        return made + 1 + random.nextInt(keys.length - made - 1);
    }
}
