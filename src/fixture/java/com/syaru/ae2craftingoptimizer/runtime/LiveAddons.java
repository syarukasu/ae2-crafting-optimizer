package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import cn.dancingsnow.neoecoae.grid.crafting.execution.external.ECOExternalCpuJob;
import com.lhy.ae2utility.card.NbtTearCardThreadLocal;
import com.lhy.ae2utility.card.NbtTearFilter;
import com.lhy.ae2utility.card.NbtTearPatternContext;
import com.lhy.ae2utility.card.NbtTearScope;
import com.lhy.ae2utility.card.NbtTearSimulationEnv;
import com.lhy.ae2utility.integration.ae2.NbtTearLogicAccess;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.example.addon.BatchTaker;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * Crafts of the add-ons ACO knows by name, on AE2's own classes with stand-ins of their mixins ({@code
 * live.LiveFixture}): NeoECOAE's providers take whole batches and send what they made straight to the craft; a provider
 * with AE2 Utility's tear card takes and gives back variants. What becomes of each is the same with ACO, on its engine.
 */
public final class LiveAddons {
    private static final int MOST_TICKS = 2_000;
    private final boolean aco;
    private final LiveWorld world = new LiveWorld();
    private final AEKey leaf = LiveOrders.key("leaf");
    private final AEKey mid = LiveOrders.key("mid");
    private final AEKey top = LiveOrders.key("top");
    private final AEKey leafWorn = new BigWorld.Key("leaf'", BigWorld.ITEMS, leaf.getPrimaryKey(), 0, 0);
    private final AEKey midWorn = new BigWorld.Key("mid'", BigWorld.ITEMS, mid.getPrimaryKey(), 0, 0);
    private final AEKey topWorn = new BigWorld.Key("top'", BigWorld.ITEMS, top.getPrimaryKey(), 0, 0);

    private LiveAddons(boolean aco) throws Exception {
        this.aco = aco;
    }

    /** {@code args}: {@code aco} where its mixins are applied. */
    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        boolean aco = Set.of(args).contains("aco");
        for (long room : new long[] {1_000L, 7L, 1L}) {
            new LiveAddons(aco).batches(room, 3, false);
            new LiveAddons(aco).batches(room, 3, true);
        }
        new LiveAddons(aco).paused();
        for (boolean worn : new boolean[] {false, true}) {
            new LiveAddons(aco).cards(worn, false);
            new LiveAddons(aco).cards(worn, true);
        }
        if (aco) {
            new LiveAddons(true).planned();
            new LiveAddons(true).cardMidway();
        }
    }

    /** A provider of 1000 mid of 3 leaf and 500 top of 2 mid that takes {@code room} crafts a tick, in batches or one by one. */
    private final class Eco implements BatchTaker {
        private final IPatternDetails makeMid = LiveOrders.pattern("mid", mid, leaf, 3);
        private final IPatternDetails makeTop = LiveOrders.pattern("top", top, mid, 2);
        private final List<GenericStack> made = new ArrayList<>();
        private long room;
        private long batched;
        private UUID craft;

        @Override
        public long room() {
            return room;
        }

        @Override
        public boolean takeBatch(IPatternDetails pattern, long crafts, UUID job) {
            make(pattern, crafts);
            batched += crafts;
            craft = job;
            return true;
        }

        private void make(IPatternDetails pattern, long crafts) {
            room -= crafts;
            for (GenericStack output : pattern.getOutputs()) {
                made.add(new GenericStack(output.what(), output.amount() * crafts));
            }
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of(makeMid, makeTop);
        }

        @Override
        public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) {
            if (room <= 0) {
                return false;
            }
            make(pattern, 1);
            return true;
        }

        @Override
        public boolean isBusy() {
            return false;
        }
    }

    private Eco eco(CraftingCPUCluster cpu) {
        Eco eco = new Eco();
        world.stock.put(leaf, 3_000L);
        world.provide(eco);
        world.service.onServerEndTick();
        submit(cpu, LiveWorld.plan(top, 500, Map.of(leaf, 3_000L), Map.of(eco.makeMid, 1_000L, eco.makeTop, 500L)));
        return eco;
    }

    /** {@code direct}: its workers insert into the craft's CPU themselves, and what that does not take into its inventory. */
    private void batches(long room, int coprocessors, boolean direct) throws Exception {
        CraftingCPUCluster cpu = world.cpu(coprocessors);
        Eco eco = eco(cpu);
        UUID craft = cpu.craftingLogic.getLastLink().getCraftingID();
        int ticks = 0;
        while (cpu.isBusy() && ticks++ < MOST_TICKS) {
            work(eco, room, direct ? cpu.craftingLogic : null);
        }
        check(!cpu.isBusy(), "the craft ends");
        // A single craft left of a pattern or of the tick's room goes by itself.
        check(room == 1L ? eco.batched == 0L : eco.batched > 1_000L && craft.equals(eco.craft),
                "in batches, for the craft: " + eco.batched);
        say("batches of " + room + (direct ? " direct" : ""), "");
    }

    private void work(Eco eco, long room, CraftingCpuLogic logic) throws Exception {
        List<GenericStack> made = List.copyOf(eco.made);
        eco.made.clear();
        eco.room = room;
        for (GenericStack stack : made) {
            if (logic == null) {
                world.insert(stack.what(), stack.amount(), Actionable.MODULATE);
            } else {
                long taken = logic.insert(stack.what(), stack.amount(), Actionable.MODULATE);
                logic.getInventory().insert(stack.what(), stack.amount() - taken, Actionable.MODULATE);
            }
        }
        world.tick();
    }

    /** The player pauses the craft: nothing is pushed until it goes on. */
    private void paused() throws Exception {
        CraftingCPUCluster cpu = world.cpu(3);
        Eco eco = eco(cpu);
        Field field = CraftingCpuLogic.class.getDeclaredField("job");
        field.setAccessible(true);
        ECOExternalCpuJob job = (ECOExternalCpuJob) field.get(cpu.craftingLogic);
        work(eco, 7, null);
        work(eco, 7, null);
        job.neoecoae$suspended(true);
        long before = world.energyUsed == 0 ? -1 : Math.round(world.energyUsed);
        for (int i = 0; i < 20; i++) {
            work(eco, 7, null);
        }
        check(before == Math.round(world.energyUsed) && cpu.isBusy(), "nothing pushed while paused");
        job.neoecoae$suspended(false);
        for (int i = 0; i < MOST_TICKS && cpu.isBusy(); i++) {
            work(eco, 7, null);
        }
        say("paused", "");
    }

    /** 20 mid of 3 leaf each, 10 top of 2 mid each, by a provider that may hold a card and gives back worn or plain. */
    private final class Tear implements NbtTearLogicAccess, appeng.api.networking.crafting.ICraftingProvider {
        private final IPatternDetails makeMid = pattern(mid, leaf, 3);
        private final IPatternDetails makeTop = pattern(top, mid, 2);
        private final Map<String, Integer> pushed = new TreeMap<>();
        private final List<GenericStack> made = new ArrayList<>();
        private ItemStack card = new ItemStack(Items.PAPER);
        private boolean worn;

        private IPatternDetails pattern(AEKey out, AEKey in, long amount) {
            GenericStack[] outputs = {new GenericStack(out, 1)};
            GenericStack[] listed = {new GenericStack(in, 1)};
            IPatternDetails.IInput[] inputs = {new IPatternDetails.IInput() {
                @Override
                public GenericStack[] getPossibleInputs() {
                    return listed;
                }

                @Override
                public long getMultiplier() {
                    return amount;
                }

                @Override
                public boolean isValid(AEKey key, Level level) {
                    return key == in || carded() && key.getPrimaryKey() == in.getPrimaryKey();
                }

                @Override
                public AEKey getRemainingKey(AEKey template) {
                    return null;
                }
            }};
            return BigWorld.proxy(IPatternDetails.class, (m, a) -> switch (m.getName()) {
                case "getInputs" -> inputs;
                case "getOutputs" -> outputs;
                case "getPrimaryOutput" -> outputs[0];
                case "supportsPushInputsToExternalInventory" -> true;
                default -> null;
            });
        }

        /** Whether the slot is asked about a pattern in a network where a provider of it holds a card. */
        private boolean carded() {
            IPatternDetails asked = NbtTearPatternContext.get();
            boolean found = false;
            if (asked != null && NbtTearSimulationEnv.get() != null) {
                for (var provider : NbtTearSimulationEnv.get().getProviders(asked)) {
                    found |= provider instanceof NbtTearLogicAccess access
                            && !access.ae2utility$getEffectiveTearCardStack().isEmpty();
                }
            }
            return found;
        }

        @Override
        public ItemStack ae2utility$getEffectiveTearCardStack() {
            return card;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of(makeMid, makeTop);
        }

        @Override
        public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) {
            StringBuilder took = new StringBuilder(pattern == makeMid ? "mid" : "top");
            for (var entry : inputs[0]) {
                if (entry.getLongValue() > 0) {
                    took.append(' ').append(entry.getLongValue()).append(' ').append(entry.getKey());
                }
            }
            pushed.merge(took.toString(), 1, Integer::sum);
            AEKey plain = pattern == makeMid ? mid : top;
            AEKey other = pattern == makeMid ? midWorn : topWorn;
            made.add(new GenericStack(worn ? other : plain, 1));
            return true;
        }

        @Override
        public boolean isBusy() {
            return false;
        }
    }

    private Tear tear() {
        Tear tear = new Tear();
        world.provide(tear);
        world.service.onServerEndTick();
        return tear;
    }

    private Order order(Tear tear, AEKey used) {
        return new Order(Map.of(used, 60L), Map.of(tear.makeMid, 20L, tear.makeTop, 10L));
    }

    private record Order(Map<AEKey, Long> used, Map<IPatternDetails, Long> crafts) {
    }

    /** {@code stocked}: the network holds worn leaf; {@code worn}: the machine gives back worn keys. */
    private void cards(boolean stocked, boolean worn) throws Exception {
        CraftingCPUCluster cpu = world.cpu(3);
        Tear tear = tear();
        tear.worn = worn;
        AEKey used = stocked ? leafWorn : leaf;
        world.stock.put(used, 60L);
        Order order = order(tear, used);
        submit(cpu, LiveWorld.plan(top, 10, order.used(), order.crafts()));
        give(tear, cpu);
        check(!cpu.isBusy(), "the craft ends");
        say("cards " + stocked + " " + worn, tear.pushed.toString());
    }

    private void give(Tear tear, CraftingCPUCluster cpu) throws Exception {
        for (int i = 0; i < 100 && cpu.isBusy(); i++) {
            List<GenericStack> made = List.copyOf(tear.made);
            tear.made.clear();
            try (NbtTearScope ignored = NbtTearCardThreadLocal.enter(tear.card.isEmpty() ? null
                    : new NbtTearFilter(List.of()))) {
                for (GenericStack stack : made) {
                    world.insert(stack.what(), stack.amount(), Actionable.MODULATE);
                }
            }
            world.tick();
        }
    }

    /** ACO's planner takes the worn leaf for a provider with a card, and none for one without. */
    private void planned() throws Exception {
        Tear tear = tear();
        KeyCounter stock = new KeyCounter();
        stock.add(leafWorn, 60);
        BigPlan plan = new BigCalculation(world.service, world.level, BigStock.of(stock), top).run(BigInteger.TEN, false);
        check(!plan.is(BigPlan.SIMULATION) && plan.items().used().get(leafWorn).longValue() == 60L, "planned on worn leaf");
        tear.card = ItemStack.EMPTY;
        for (int i = 0; i < 12; i++) {
            world.tick();
        }
        BigPlan without = new BigCalculation(world.service, world.level, BigStock.of(stock), top).run(BigInteger.TEN, false);
        check(without.is(BigPlan.SIMULATION), "and not without the card");
    }

    /** A craft that waits for its leaf, the network's worn: a card put in while it runs lets it go on. */
    private void cardMidway() throws Exception {
        CraftingCPUCluster cpu = world.cpu(3);
        Tear tear = tear();
        tear.card = ItemStack.EMPTY;
        world.stock.put(leafWorn, 60L);
        Order order = order(tear, leafWorn);
        submit(cpu, LiveWorld.plan(top, 10, order.used(), order.crafts()));
        give(tear, cpu);
        check(cpu.isBusy() && tear.pushed.isEmpty(), "it waits");
        tear.card = new ItemStack(Items.PAPER);
        give(tear, cpu);
        check(!cpu.isBusy(), "the card lets it end");
    }

    private void submit(CraftingCPUCluster cpu, appeng.api.networking.crafting.ICraftingPlan plan) {
        check(world.submit(plan, null, cpu).successful(), "submitted");
        check(!aco || ((FrontLogic) (Object) cpu.craftingLogic).aco$front() != null, "on ACO's engine");
    }

    private void say(String name, String more) {
        Map<String, Long> stock = new TreeMap<>();
        world.stock.forEach((key, amount) -> {
            if (amount != 0) {
                stock.put(key.toString(), amount);
            }
        });
        System.out.println("LIVE " + name + ": " + stock + " energy " + Math.round(world.energyUsed) + " " + more);
    }

    private static void check(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }
}
