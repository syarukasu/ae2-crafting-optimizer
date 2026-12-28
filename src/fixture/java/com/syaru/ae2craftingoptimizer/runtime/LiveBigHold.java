package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.LiveOrders.key;

import appeng.api.config.Actionable;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.me.storage.NetworkStorage;
import appeng.menu.me.crafting.CraftConfirmMenu;
import appeng.menu.me.crafting.CraftingPlanSummary;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import com.google.gson.internal.UnsafeAllocator;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.order.PlanSummary;
import com.syaru.ae2craftingoptimizer.unified.plan.BigConfirm;
import com.syaru.ae2craftingoptimizer.unified.plan.PlanFutureProbe;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import net.example.addon.TreeView;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The start of an order beyond AE2's int whose stock moved while its plan was shown, over AE2's own confirm menu, crafting
 * service, network storage and CPUs: what is left of its items is held while it is planned again, nothing takes them, the
 * craft starts with them on the CPU chosen and ends; and however else it goes every item is back. Amounts are in billions.
 */
public final class LiveBigHold extends LiveTerminal {
    private static final int RANDOM = 400;
    private static final long B = 1_000_000_000L;
    private static final BigInteger LONG = BigInteger.valueOf(Long.MAX_VALUE);
    private final AEKey top = key("top");
    private final AEKey mid = key("mid");
    private final AEKey leaf = key("leaf");
    /** An add-on hangs its data on AE2's summaries. */
    private static boolean addon;
    private BigConfirm order;

    /** A billion {@code made} of {@code amount} billion {@code used}: no order here takes more than a few pushes. */
    private static BigWorld.Pattern pattern(String name, AEKey made, AEKey used, long amount) {
        return new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(made, B)}, new BigWorld.Input[] {
            new BigWorld.Input(new GenericStack[] {new GenericStack(used, 1)}, amount * B, null, false)});
    }

    private LiveBigHold(long mids, long leaves) throws Exception {
        // A leaf's worth of each item: a mid is made of 3 leaf, a top of 2 mid.
        worth.putAll(Map.of(top, 6L, mid, 3L, leaf, 1L));
        world.stock.put(mid, mids * B);
        world.stock.put(leaf, leaves * B);
        world.provide(pattern("mid", mid, leaf, 3), pattern("top", top, mid, 2));
        world.service.onServerEndTick();
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        addon = List.of(args).contains("addon");
        new LiveBigHold(20, 100).untouched();
        for (int chosen = 0; chosen < 3; chosen++) {
            new LiveBigHold(20, 100).moved(chosen);
        }
        new LiveBigHold(20, 100).movedAgain();
        new LiveBigHold(20, 100).startsItself();
        new LiveBigHold(20, 100).shownNotGiven();
        new LiveBigHold(20, 100).gone();
        new LiveBigHold(20, 100).takenEveryTime();
        for (Off off : Off.values()) {
            new LiveBigHold(20, 100).calledOff(off);
        }
        new LiveBigHold(20, 100).planningFails();
        new LiveBigHold(20, 100).storageFails();
        new LiveBigHold(20, 100).terminalGone();
        new LiveBigHold(20, 100).noCpu();
        new LiveBigHold(20, 100).throwing();
        new LiveBigHold(20, 100).fullNetwork();
        new LiveBigHold(0, 0).beyondLong();
        int started = 0;
        for (int seed = 0; seed < RANDOM; seed++) {
            Random random = new Random(seed);
            started += new LiveBigHold(random.nextInt(25), random.nextInt(120)).random(random) ? 1 : 0;
        }
        check(started > RANDOM / 10 && started < RANDOM * 9 / 10, "both ends are met: " + started + " of " + RANDOM);
        System.out.println("LIVE big holds: " + started + " of " + RANDOM + " random orders started");
    }

    /** {@code amount} of {@code what} ordered as the amount screen orders it, planned and shown. */
    private BigPlan show(AEKey what, BigInteger amount) throws Exception {
        order = new BigConfirm(what, amount);
        ((BigConfirm.Menu) menu).aco$begin(order);
        arrives();
        shown(order.plan());
        return order.plan();
    }

    /** AE2's summary shows the exact rows, and has what an add-on gives every summary of AE2's. */
    private void shown(BigPlan plan) {
        CraftingPlanSummary exact = PlanSummary.of(plan).toAe2();
        CraftingPlanSummary shown = menu.getPlan();
        check(shown.getUsedBytes() == exact.getUsedBytes() && shown.isSimulation() == exact.isSimulation()
                && shown.getEntries().size() == exact.getEntries().size(), "the exact summary is shown");
        for (int i = 0; i < exact.getEntries().size(); i++) {
            CraftingPlanSummaryEntry row = shown.getEntries().get(i);
            CraftingPlanSummaryEntry right = exact.getEntries().get(i);
            check(row.getWhat() == right.getWhat() && row.getCraftAmount() == right.getCraftAmount()
                    && row.getStoredAmount() == right.getStoredAmount() && row.getMissingAmount() == right.getMissingAmount(),
                    "row " + i + " is the exact one");
        }
        BigInteger crafts = BigInteger.ZERO;
        for (BigInteger times : plan.items().crafts().values()) {
            crafts = crafts.add(times);
        }
        check(!addon || ((TreeView) shown).addon$crafts() == crafts.longValueExact(), "with the add-on's own data");
    }

    private BigPlan show() throws Exception {
        return show(top, BigInteger.valueOf(10 * B));
    }

    /** AE2's {@code broadcastChanges} once nothing is planned any more: whether the order started then. */
    private boolean arrives() throws Exception {
        int before = left;
        while (planning()) {
            planned();
            broadcast();
        }
        return left > before;
    }

    private boolean planning() {
        return PlanFutureProbe.pending(order) != null;
    }

    /** Waits until the planning in progress is over, the server thread's part of it done here. */
    private void planned() throws Exception {
        CompletableFuture<BigPlan> pending = PlanFutureProbe.pending(order);
        long end = System.nanoTime() + 30_000_000_000L;
        while (!pending.isDone()) {
            serve();
            check(System.nanoTime() < end, "the planning ends");
            Thread.sleep(0L, 100_000);
        }
    }

    private void broadcast() throws Exception {
        handler("aco$showExactPlan", new CallbackInfo("broadcastChanges", false));
    }

    /** Calls ACO's part of a menu method whose rest the fixture's menu has no use for. */
    private void handler(String name, Object... args) throws Exception {
        for (Method method : CraftConfirmMenu.class.getDeclaredMethods()) {
            if (method.getName().endsWith(name)) {
                method.setAccessible(true);
                try {
                    method.invoke(menu, args);
                } catch (InvocationTargetException thrown) {
                    if (thrown.getCause() instanceof RuntimeException cause) {
                        throw cause;
                    }
                    throw thrown;
                }
                return;
            }
        }
        throw new AssertionError("no " + name);
    }

    private String said() {
        return player.messages + ", " + (menu.submitError == null ? null : menu.submitError.result());
    }

    private void ends(long total, CraftingCPUCluster on) throws Exception {
        check(left == 1 && menu.submitError.result() == null, "the menu closes, the order started: " + said());
        check(on.isBusy() && ReturnStores.ids().length == 0, "the CPU has the items, nothing is held any more");
        check(world.run(200), "the craft ends");
        check(world.stock(top) == 10 * B && total() == total, "ten billion top, nothing lost or made: " + total() + " of " + total);
    }

    private long used(AEKey key) {
        return order.plan().items().used().get(key).longValueExact() / B;
    }

    /** Nothing moved: it starts as it is. */
    private void untouched() throws Exception {
        long total = total();
        show();
        check(left == 0 && !cpu.isBusy(), "shown, not started");
        menu.startJob();
        check(!planning() && player.messages.isEmpty(), "an order whose items are there starts at once");
        ends(total, cpu);
    }

    /** The mid moved; it starts on the CPU {@code chosen} of two, or for 2 on the one the network picks. */
    private void moved(int chosen) throws Exception {
        CraftingCPUCluster other = world.cpu(7);
        world.service.onServerEndTick();
        CraftingCPUCluster on = chosen == 2 ? null : List.of(cpu, other).get(chosen);
        set(CraftConfirmMenu.class, "selectedCpu", menu, on);
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        check(planning() && !cpu.isBusy() && !other.isBusy(), "it is planned again: " + said());
        check(world.stock(mid) == 0 && ReturnStores.pending(mid).longValueExact() == 12 * B && total() == total,
                "the 12 mid left are out of the network and held");
        check(steal(mid, 5) == 0, "nothing takes them");
        menu.startJob();
        check(planning() && ReturnStores.ids().length == 1, "pressing start again changes nothing");
        planned();
        broadcast();
        // The leaf the new plan takes was held as it came back, before anything else could take it.
        check(left == 1 && !menu.isAutoStart(), "it starts by itself, " + chosen + ": " + said());
        check(used(mid) == 12 && used(leaf) == 24 && steal(leaf, 1_000 * B) == 76 * B, "12 mid, and 8 made of 24 leaf");
        check(player.messages.equals(List.of("aco.order.start_held", "aco.order.start_replanned")), said());
        check(on == null || on.isBusy(), "on the CPU chosen");
        ends(total, cpu.isBusy() ? cpu : other);
    }

    /** The leaf the planning counts on goes while it plans: planned once more, on what is left. */
    private void movedAgain() throws Exception {
        long total = total();
        show();
        steal(mid, 4 * B);
        menu.startJob();
        steal(leaf, 90 * B);
        check(!arrives() && !cpu.isBusy(), "10 leaf make 3 of the 4 mid: not started");
        check(player.messages.equals(List.of("aco.order.start_held", "aco.order.start_short")), said());
        nothingHeld(total, "short");
        world.stock.merge(leaf, 90 * B, Long::sum);
        gone -= 90 * B;
        show();
        steal(mid, B);
        menu.startJob();
        steal(leaf, 80 * B);
        check(arrives(), "20 leaf make the 5 mid: " + said());
        ends(total, cpu);
    }

    /** An order asked to start by itself, once planned: it does, and another in the same menu is shown first. */
    private void startsItself() throws Exception {
        long total = total();
        menu.setAutoStart(true);
        order = new BigConfirm(top, BigInteger.valueOf(10 * B));
        ((BigConfirm.Menu) menu).aco$begin(order);
        check(arrives(), "started: " + said());
        ends(total, cpu);
    }

    private void gone() throws Exception {
        long total = total();
        BigPlan first = show();
        steal(mid, 20 * B);
        steal(leaf, 60 * B);
        menu.startJob();
        check(!arrives(), "40 leaf are not enough");
        check(order.plan() != first && order.plan().is(BigPlan.SIMULATION), "the menu shows what is missing");
        check(menu.getPlan().isSimulation() && !cpu.isBusy(), "nothing started");
        nothingHeld(total, "not enough");
        menu.startJob();
        check(!planning() && left == 0, "nothing to start");
        world.stock.merge(leaf, 60 * B, Long::sum);
        gone -= 60 * B;
        show();
        check(left == 0 && !cpu.isBusy(), "another planning in the menu does not start by itself");
    }

    /** The network shows 8 mid it does not give: they are not counted beside the held ones. */
    private void shownNotGiven() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        world.phantom.put(mid, 8 * B);
        menu.startJob();
        planned();
        broadcast();
        check(left == 1 && used(mid) == 12, "only the 12 it gave, planned once: " + said());
        world.phantom.clear();
        ends(total, cpu);
    }

    /** Whatever a new plan counts on is taken before it can be held: given up after as many plannings as an order has. */
    private void takenEveryTime() throws Exception {
        AEKey wide = key("wide");
        List<AEKey> kinds = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            kinds.add(key("kind " + i));
            world.stock.put(kinds.get(i), 10 * B);
        }
        world.provide(new BigWorld.Pattern("wide", new GenericStack[] {new GenericStack(wide, B)}, new BigWorld.Input[] {
            new BigWorld.Input(kinds.stream().map(kind -> new GenericStack(kind, 1)).toArray(GenericStack[]::new), B, null,
                    false)}));
        world.service.onServerEndTick();
        show(wide, BigInteger.valueOf(10 * B));
        check(used(kinds.get(0)) == 10, "of the first kind");
        world.stock.put(kinds.get(0), 0L);
        menu.startJob();
        int next = 1;
        while (planning()) {
            planned();
            world.stock.put(kinds.get(next++), 0L);
            broadcast();
        }
        check(next > PlanFutureProbe.maxReplans() && next < kinds.size(), "planned " + next + " times");
        check(left == 0 && !cpu.isBusy() && menu.submitError.result() != null, "tried once, AE2 says why not: " + said());
        check(ReturnStores.ids().length == 0 && player.messages.equals(List.of("aco.order.start_held")), said());
    }

    /** How the player calls the order off. */
    private enum Off { CLOSED, BACK, REPLAN, AE2_ORDER }

    private void calledOff(Off off) throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        CompletableFuture<BigPlan> held = PlanFutureProbe.pending(order);
        check(total() == total && ReturnStores.ids().length == 1, "held");
        switch (off) {
            case CLOSED -> handler("aco$stopPlanning", player, new CallbackInfo("removed", false));
            case BACK -> menu.goBack();
            case REPLAN -> menu.replan();
            default -> check(menu.planJob(top, 1, CalculationStrategy.REPORT_MISSING_ITEMS), "an order of AE2's own");
        }
        nothingHeld(total, off + "");
        check(held.isDone() && world.stock(mid) == 12 * B, "the network has its 12 mid");
        Thread.sleep(20L);
        serve();
        broadcast();
        nothingHeld(total, off + ", the planning over");
        if (off == Off.REPLAN) {
            check(!arrives() && used(mid) == 12 && left == 0, "planned anew on the 12 mid, and shown");
            menu.startJob();
            ends(total, cpu);
        }
        check(!cpu.isBusy(), "nothing runs");
    }

    /** The planning ends in an error. */
    private void planningFails() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        set(BigConfirm.class, "pending", order, CompletableFuture.failedFuture(new IllegalStateException("broken")));
        check(!arrives() && player.messages.contains("aco.order.failed"), said());
        nothingHeld(total, "a planning that failed");
    }

    /** A storage throws as the new plan is checked: the order ends, not the server's tick (issue 337). */
    private void storageFails() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        fails = new IllegalStateException("another mod's storage");
        check(!arrives() && !planning() && player.messages.contains("aco.order.failed"), said());
        fails = null;
        nothingHeld(total, "a storage that threw");
    }

    /** The terminal is no longer on a network when the new plan is there. */
    private void terminalGone() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        planned();
        set(appeng.menu.AEBaseMenu.class, "blockEntity", menu, null);
        broadcast();
        check(!planning() && left == 0 && !cpu.isBusy(), "not started");
        nothingHeld(total, "no terminal");
    }

    /** The CPU is taken meanwhile: AE2's error, everything back, and the start button works again. */
    private void noCpu() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        // Of another item: the planning still under way may see its pattern.
        AEKey nail = key("nail");
        worth.put(nail, 3L);
        BigWorld.Pattern small = LiveOrders.pattern("small", nail, leaf, 3);
        world.provide(small);
        world.service.onServerEndTick();
        check(world.submit(LiveWorld.plan(nail, 2, Map.of(leaf, 6L), Map.of(small, 2L)), null, cpu).successful(), "taken");
        check(!arrives() && menu.submitError.result() != null, "the menu shows AE2's error");
        check(ReturnStores.ids().length == 0 && world.stock(mid) == 12 * B, "everything is back");
        check(world.run(100) && total() == total, "the other craft ends");
        menu.startJob();
        check(!planning(), "all of the new plan is there");
        ends(total, cpu);
    }

    /** The submit throws once the held items are in the network. */
    private void throwing() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        planned();
        CraftingCPUCluster none = UnsafeAllocator.INSTANCE.newInstance(CraftingCPUCluster.class);
        set(CraftConfirmMenu.class, "selectedCpu", menu, none);
        try {
            broadcast();
            throw new AssertionError("the submit throws");
        } catch (NullPointerException expected) {
            check(expected.getMessage() != null, "as the CPU does");
        }
        nothingHeld(total, "after a submit that threw");
        check(((NetworkStorage) world.network).extract(mid, 50 * B, Actionable.SIMULATE, world.player) == 12 * B, "once");
    }

    /** The network takes nothing back: the items wait in the store. */
    private void fullNetwork() throws Exception {
        long total = total();
        show();
        steal(mid, 8 * B);
        menu.startJob();
        full = true;
        menu.goBack();
        check(total() == total && ReturnStores.pending(mid).longValueExact() == 12 * B, "they wait");
    }

    /**
     * What an order takes of one item is at most a long, the most that can be held: a new plan that would need more, of
     * what is held and what the network shows together, does not start.
     */
    private void beyondLong() throws Exception {
        AEKey sand = key("sand");
        AEKey glass = key("glass");
        AEKey pane = key("pane");
        long much = Long.MAX_VALUE / B;
        world.provide(pattern("glass", glass, sand, 1), new BigWorld.Pattern("pane", new GenericStack[] {
            new GenericStack(pane, B)}, new BigWorld.Input[] {
                new BigWorld.Input(new GenericStack[] {new GenericStack(glass, 1)}, B, null, false),
                new BigWorld.Input(new GenericStack[] {new GenericStack(sand, 1)}, B, null, false)}));
        world.service.onServerEndTick();
        world.stock.put(sand, Long.MAX_VALUE);
        world.stock.put(glass, much * B);
        BigPlan first = show(pane, BigInteger.valueOf(much * B));
        check(!first.is(BigPlan.SIMULATION) && used(sand) == much, "every sand and glass there is");
        world.stock.put(glass, 0L);
        world.phantom.put(sand, much * B);
        menu.startJob();
        check(ReturnStores.pending(sand).equals(BigInteger.valueOf(much * B)), "the sand is held");
        check(!arrives() && !cpu.isBusy(), "what is held and as much again is more than a long");
        check(order.plan().is(BigPlan.SIMULATION) && order.plan().items().used().get(sand).compareTo(LONG) <= 0,
                "no plan counts on more: " + order.plan().items().used().get(sand));
        check(player.messages.equals(List.of("aco.order.start_held", "aco.order.start_short")), said());
        check(ReturnStores.ids().length == 0 && world.stock(sand) == Long.MAX_VALUE, "all of the sand is back");
    }
    /** Others take at random while the order starts; whether it started. */
    private boolean random(Random random) throws Exception {
        long total = total();
        if (show().is(BigPlan.SIMULATION)) {
            return false;
        }
        trade(random);
        menu.startJob();
        while (planning()) {
            trade(random);
            planned();
            trade(random);
            broadcast();
        }
        if (left == 1) {
            ends(total, cpu);
            return true;
        }
        nothingHeld(total, "not started");
        check(!cpu.isBusy(), "no craft runs");
        return false;
    }

    private void trade(Random random) {
        Map<AEKey, Integer> most = new LinkedHashMap<>();
        most.put(mid, 12);
        most.put(leaf, 60);
        for (Map.Entry<AEKey, Integer> entry : most.entrySet()) {
            if (random.nextInt(3) == 0) {
                steal(entry.getKey(), random.nextInt(entry.getValue()) * B);
            }
        }
    }
}
