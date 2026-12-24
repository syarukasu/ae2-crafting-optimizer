package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.example.addon.ForcedPlan;
import net.example.addon.JobView;
import net.example.addon.Seen;
import net.example.addon.mixin.JobTasks;
import net.example.addon.mixin.TaskCount;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;

/**
 * Orders on AE2's own classes with their mixins applied ({@code live.LiveFixture}: a JVM per set of mixins). Each case
 * says what became of it in one line, so that a run with ACO is held against one without: an add-on's hooks see and do
 * the same, whichever engine runs the craft.
 */
public final class LiveOrders {
    private final boolean aco;
    private final boolean addon;
    private final LiveWorld world = new LiveWorld();
    private final CraftingCPUCluster cpu = world.cpu(7);
    private final AEKey top = key("top");
    private final AEKey mid = key("mid");
    private final AEKey leaf = key("leaf");
    private final BigWorld.Pattern makeMid = pattern("mid", mid, leaf, 3);
    private final BigWorld.Pattern makeTop = pattern("top", top, mid, 2);

    private LiveOrders(boolean aco, boolean addon) throws Exception {
        this.aco = aco;
        this.addon = addon;
        world.stock.put(leaf, 100L);
    }

    /** {@code args}: {@code aco} and {@code addon} where their mixins are applied. */
    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        Set<String> with = Set.of(args);
        boolean aco = with.contains("aco");
        boolean addon = with.contains("addon");
        new LiveOrders(aco, addon).plain();
        new LiveOrders(aco, addon).cancelled();
        LiveSaves.run(aco, addon);
        if (addon) {
            new LiveOrders(aco, true).completedAtItsLastPush(true);
            new LiveOrders(aco, true).completedAtItsLastPush(false);
            new LiveOrders(aco, true).startedWithoutItems();
        }
    }

    private void provide(ICraftingProvider provider) {
        world.provide(provider);
        world.service.onServerEndTick();
    }

    /** 20 mid of 3 leaf each, 10 top of 2 mid each. */
    private ICraftingPlan plan(long leaves) {
        return LiveWorld.plan(top, 10, Map.of(leaf, leaves), Map.of(makeMid, 20L, makeTop, 10L));
    }

    private void submit(ICraftingPlan plan, boolean onAco) {
        check(world.submit(plan, null, cpu).successful(), "submitted");
        check(cpu.isBusy(), "the CPU is busy");
        check(!aco || (((FrontLogic) (Object) cpu.craftingLogic).aco$front() != null) == onAco,
                "the craft runs on " + (onAco ? "ACO's engine" : "AE2's logic"));
    }

    private void plain() throws Exception {
        provide(provider(true, 0));
        submit(plan(60), true);
        world.tick();
        String seen = tasks();
        check(world.run(100), "the craft ends");
        say("plain", seen);
    }

    private void cancelled() throws Exception {
        provide(provider(true, 0));
        submit(plan(60), true);
        world.tick();
        cpu.cancelJob();
        check(!cpu.isBusy(), "the CPU is free");
        world.run(5);
        say("cancelled", "");
    }

    /**
     * A card in the provider ends the craft at its last push, its outputs never coming back: as done (ExtendedAE Plus'
     * virtual crafting card) or as cancelled (Expanded AE's auto-complete card).
     */
    private void completedAtItsLastPush(boolean asDone) throws Exception {
        CraftingCPUCluster other = world.cpu(0);
        provide(provider(false, asDone ? 1 : 2));
        check(world.submit(LiveWorld.plan(mid, 5, Map.of(leaf, 15L), Map.of(makeMid, 5L)), null, other).successful(),
                "another craft beside it");
        world.stock.merge(mid, 20L, Long::sum);
        submit(LiveWorld.plan(top, 10, Map.of(mid, 20L), Map.of(makeTop, 10L)), true);
        check(world.run(100), "the craft ends though nothing comes back");
        say("completed " + asDone, "");
    }

    /** A craft forced to start without 9 of its leaf, which a player brings while it runs. */
    private void startedWithoutItems() throws Exception {
        provide(provider(true, 0));
        KeyCounter byHand = new KeyCounter();
        byHand.add(leaf, 9);
        submit(new ForcedPlan(plan(51), byHand), true);
        check(!world.run(50), "it waits for what is missing");
        String seen = awaited();
        bring(4);
        world.tick();
        seen += " " + awaited();
        bring(5);
        check(world.run(100), "then it ends");
        say("started without items", seen);
    }

    /** A player takes {@code amount} leaf out of the network and brings them to the craft. */
    private void bring(long amount) {
        world.stock.merge(leaf, -amount, Long::sum);
        world.insert(leaf, amount, appeng.api.config.Actionable.MODULATE);
    }

    /** What the CPU shows of its leaf. */
    private String awaited() {
        KeyCounter all = new KeyCounter();
        cpu.craftingLogic.getAllItems(all);
        Set<AEKey> keys = new java.util.HashSet<>();
        cpu.craftingLogic.getAllWaitingFor(keys);
        return cpu.craftingLogic.getWaitingFor(leaf) + "/" + all.get(leaf) + (keys.contains(leaf) ? " awaited" : "");
    }

    /** A provider that takes all; {@code card} 1 ends the craft at its last push as done, 2 as cancelled. */
    private ICraftingProvider provider(boolean gives, int card) {
        return BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> List.of(makeMid, makeTop);
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy" -> false;
            case "pushPattern" -> {
                if (card != 0) {
                    complete((IPatternDetails) a[0], card == 1);
                }
                yield world.take((IPatternDetails) a[0], gives);
            }
            default -> throw new AssertionError(m.getName());
        });
    }

    /** As those cards do: the first busy CPU whose craft has this pattern, at its last push with no other left. */
    private void complete(IPatternDetails details, boolean asDone) {
        for (ICraftingCPU busy : world.service.getCpus()) {
            CraftingCPUCluster cluster = (CraftingCPUCluster) busy;
            if (!busy.isBusy()) {
                continue;
            }
            Map<IPatternDetails, Object> tasks =
                    ((JobTasks) (Object) ((JobView) cluster.craftingLogic).addon$job()).addon$tasks();
            Object task = tasks.get(details);
            if (task != null && ((TaskCount) task).addon$value() <= 1 && tasks.size() == 1) {
                if (asDone) {
                    cluster.updateOutput(null);
                    ((JobView) cluster.craftingLogic).addon$finish(true);
                } else {
                    cluster.cancelJob();
                }
                return;
            }
        }
    }

    /** The craft's tasks as an add-on's accessors read them. */
    private String tasks() {
        if (!addon) {
            return "";
        }
        Map<String, Long> left = new TreeMap<>();
        ((JobTasks) (Object) ((JobView) cpu.craftingLogic).addon$job()).addon$tasks()
                .forEach((pattern, task) -> left.put(pattern.toString(), ((TaskCount) task).addon$value()));
        return left.toString();
    }

    private void say(String name, String more) {
        Map<String, Long> stock = new TreeMap<>();
        world.stock.forEach((key, amount) -> {
            if (amount != 0) {
                stock.put(key.toString(), amount);
            }
        });
        long tops = world.pushed.stream().filter(p -> p == makeTop).count();
        System.out.println("LIVE " + name + ": " + stock + " pushes " + world.pushed.size() + "/" + tops + " energy "
                + Math.round(world.energyUsed) + " hooks " + Seen.CALLS + " " + more);
        Seen.CALLS.clear();
    }

    static AEKey key(String name) {
        return new BigWorld.Key(name, BigWorld.ITEMS, null, 0, 0);
    }

    static BigWorld.Pattern pattern(String name, AEKey made, AEKey used, long amount) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(made, 1)}, new BigWorld.Input[] {
            new BigWorld.Input(new GenericStack[] {new GenericStack(used, 1)}, amount, null, false)});
    }
}
