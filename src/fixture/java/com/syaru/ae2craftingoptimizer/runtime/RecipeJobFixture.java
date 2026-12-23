package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.add;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.crafts;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.in;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.key;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.out;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.plan;
import static com.syaru.ae2craftingoptimizer.runtime.RecipeVmFixture.used;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.big.RecipeJobProbe;
import java.math.BigInteger;
import java.util.Map;

/**
 * The loops the planner counts on as the job runs them (3.0.3, {@code RecipeLoops}): a loop that turns over one seed
 * finishes a huge order at once instead of round after round, and a pattern's slots that take one key take it
 * together, in the job's run and in what a loop's keys hold without the loop.
 */
final class RecipeJobFixture {
    private RecipeJobFixture() {
    }

    static void run() {
        hugeSeedLoop();
        sameKeyRun();
        sameKeySupply();
        System.out.println("  a loop on one seed for 10^1024, slots of one key taken together");
    }

    /**
     * P makes 4 R and gives its S back, taking 2 T that come back and 1 S; T takes 4 S, so T and P both take S and the
     * job runs T first: 9 S in stock leave one S that goes round P. An order of 35 runs 9 crafts of P on it; one of
     * 35 * 10^1024 runs 8.75 * 10^1024 on the same S, planned at once (before, the job's run took a round per craft
     * and never ended), still 9 S used and nothing missing.
     */
    private static void hugeSeedLoop() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey s = key("s");
        AEKey t = key("t");
        AEKey w = key("w");
        add(world, "p", new GenericStack[] {new GenericStack(r, 4), new GenericStack(s, 1)},
                new BigWorld.Input(new GenericStack[] {new GenericStack(t, 1)}, 2, t, false), in(s, 1));
        add(world, "t", out(t, 1), in(w, 3), in(s, 4));
        world.stock.add(s, 9);
        world.stock.add(w, 6);
        BigPlan small = plan(world, r, 35, false, "one seed for 35");
        check(crafts(small, "p") == 9 && crafts(small, "t") == 2 && used(small, s) == 9,
                "9 crafts of P on one seed: " + small.items().crafts() + " " + small.items().used().entries());
        BigInteger amount = BigInteger.valueOf(35).multiply(BigInteger.TEN.pow(1024));
        BigPlan huge = new BigCalculation(world.service, null, BigStock.of(world.stock), r).run(amount, false);
        check(huge.known() && !huge.is(BigPlan.SIMULATION), "one seed for 35 * 10^1024: planned, missing "
                + huge.items().missing().entries());
        BigInteger runs = BigInteger.ZERO;
        for (var entry : huge.items().crafts().entrySet()) {
            runs = entry.getKey().toString().equals("p") ? entry.getValue() : runs;
        }
        BigInteger seeds = huge.items().used().get(s);
        check(runs.equals(amount.divide(BigInteger.valueOf(4))) && seeds.equals(BigInteger.valueOf(9)),
                "8.75 * 10^1024 crafts of P on the same 9 S: " + runs + " " + huge.items().used().entries());
    }

    /**
     * P makes R and gives one S back from two slots of one S each: each craft holds 2 S and is left with 1 more. N
     * crafts need N + 1 S: with N in stock the last craft finds one S and the job stops; the job's run must see it,
     * the two slots taking the node's S together (before, each slot alone found the one S enough).
     */
    private static void sameKeyRun() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey s = key("s");
        add(world, "p", new GenericStack[] {new GenericStack(r, 1), new GenericStack(s, 1)}, in(s, 1), in(s, 1));
        world.stock.add(s, 8);
        RecipeJobProbe enough = probe(world, r, 7);
        check(enough.crafts(r).intValue() == 7 && enough.finishes(), "7 crafts on 8 S finish");
        RecipeJobProbe lacking = probe(world, r, 8);
        check(lacking.crafts(r).intValue() == 8 && !lacking.finishes(), "8 crafts on 8 S stop at the last craft");
        BigPlan plan = plan(world, r, 7, false, "two slots of one key");
        check(used(plan, s) == 8, "7 crafts use 8 S: " + plan.items().used().entries());
        plan(world, r, 8, true, "two slots of one key, one S short");
    }

    /**
     * G makes R from M and gives S back; Q makes M from two slots of one S each. Without the loop, what S holds feeds
     * half as many crafts of Q, so M holds half of it (before, each slot alone counted all of S and M held as much).
     */
    private static void sameKeySupply() {
        BigWorld world = new BigWorld();
        AEKey r = key("r");
        AEKey m = key("m");
        AEKey s = key("s");
        add(world, "g", new GenericStack[] {new GenericStack(r, 1), new GenericStack(s, 1)}, in(m, 1));
        add(world, "q", out(m, 1), in(s, 1), in(s, 1));
        world.stock.add(s, 4);
        Map<AEKey, BigInteger> supply = probe(world, r, 10).supply(r, m, s);
        check(supply.get(s).signum() > 0 && supply.get(m).equals(supply.get(s).shiftRight(1)),
                "S feeds half as many crafts of Q: " + supply);
    }

    private static RecipeJobProbe probe(BigWorld world, AEKey root, long amount) {
        return RecipeJobProbe.of(new BigCalculation(world.service, null, BigStock.of(world.stock), root),
                BigStock.of(world.stock), BigInteger.valueOf(amount));
    }
}
