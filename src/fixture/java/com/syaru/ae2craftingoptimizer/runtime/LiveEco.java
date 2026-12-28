package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import cn.dancingsnow.neoecoae.api.me.provider.ECOIndeterminateBatchException;
import cn.dancingsnow.neoecoae.grid.crafting.execution.external.ECOExternalCpuJob;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.example.addon.BatchTaker;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.level.Level;

/**
 * NeoECOAE's whole batches where a craft gives back its tool, and where the provider breaks off without knowing what it
 * holds, on AE2's CPU with ACO's engine and a stand-in of NeoECOAE: a batch leaves the other tasks their inputs (issue 338),
 * and a craft paused in the middle of a tick pushes nothing more in it (issue 339).
 */
public final class LiveEco {
    private final LiveWorld world = new LiveWorld();
    private final AEKey iron = LiveOrders.key("iron");
    private final AEKey steel = LiveOrders.key("steel");
    private final AEKey part = LiveOrders.key("part");
    private final AEKey plate = LiveOrders.key("plate");
    private final AEKey top = LiveOrders.key("top");
    private final AEKey saw = LiveOrders.key("saw");
    private final AEKey worn = new BigWorld.Key("saw'", BigWorld.ITEMS, saw.getPrimaryKey(), 0, 0);
    private final List<GenericStack> made = new ArrayList<>();
    private final List<String> log = new ArrayList<>();

    private LiveEco() throws Exception {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        new LiveEco().reserved(false);
        new LiveEco().reserved(true);
        new LiveEco().oneSaw();
        new LiveEco().brokenOff(1);
        new LiveEco().brokenOff(2);
        System.out.println("LIVE eco: tools in batches leave the rest its inputs; a batch of unknown outcome is the tick's last push");
    }

    private record In(AEKey left, long amount, AEKey... listed) implements IPatternDetails.IInput {
        @Override
        public GenericStack[] getPossibleInputs() {
            GenericStack[] possible = new GenericStack[listed.length];
            for (int i = 0; i < listed.length; i++) {
                possible[i] = new GenericStack(listed[i], 1);
            }
            return possible;
        }

        @Override
        public long getMultiplier() {
            return amount;
        }

        @Override
        public boolean isValid(AEKey key, Level level) {
            return List.of(listed).contains(key);
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            return left;
        }
    }

    private static IPatternDetails pattern(AEKey out, In... inputs) {
        GenericStack[] outputs = {new GenericStack(out, 1)};
        return BigWorld.proxy(IPatternDetails.class, (m, a) -> switch (m.getName()) {
            case "getInputs" -> inputs;
            case "getOutputs" -> outputs;
            case "getPrimaryOutput" -> outputs[0];
            case "supportsPushInputsToExternalInventory" -> true;
            default -> null;
        });
    }

    private void make(IPatternDetails pattern, long crafts) {
        for (GenericStack output : pattern.getOutputs()) {
            made.add(new GenericStack(output.what(), output.amount() * crafts));
        }
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            AEKey left = input.getRemainingKey(input.getPossibleInputs()[0].what());
            if (left != null) {
                made.add(new GenericStack(left, input.getMultiplier() * crafts));
            }
        }
    }

    /** A NeoECOAE provider; {@code breaks}: its first batch is taken, but it cannot say so. */
    private final class Eco implements BatchTaker {
        private final String name;
        private final List<IPatternDetails> patterns;
        private final long room;
        private boolean breaks;

        private Eco(String name, long room, boolean breaks, IPatternDetails... patterns) {
            this.name = name;
            this.room = room;
            this.breaks = breaks;
            this.patterns = List.of(patterns);
        }

        @Override
        public long room() {
            return room;
        }

        @Override
        public boolean takeBatch(IPatternDetails pattern, long crafts, UUID job) {
            log.add(name + " batch of " + crafts + (breaks ? " (breaks off)" : ""));
            make(pattern, crafts);
            if (breaks) {
                breaks = false;
                throw new ECOIndeterminateBatchException("nobody knows", null);
            }
            return true;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return patterns;
        }

        @Override
        public boolean pushPattern(IPatternDetails pattern, KeyCounter[] inputs) {
            log.add(name + " single");
            make(pattern, 1);
            return true;
        }

        @Override
        public boolean isBusy() {
            return false;
        }
    }

    private ICraftingProvider plain(IPatternDetails... patterns) {
        return BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> List.of(patterns);
            case "getPatternPriority" -> 0;
            case "getEmitableItems" -> Set.of();
            case "isBusy" -> false;
            case "pushPattern" -> {
                make((IPatternDetails) a[0], 1);
                yield true;
            }
            default -> throw new AssertionError(m.getName());
        });
    }

    private void tick() throws Exception {
        List<GenericStack> out = List.copyOf(made);
        made.clear();
        for (GenericStack stack : out) {
            world.insert(stack.what(), stack.amount(), Actionable.MODULATE);
        }
        world.tick();
    }

    private void submit(CraftingCPUCluster cpu, AEKey what, long amount, Map<AEKey, Long> used, Map<IPatternDetails, Long> crafts) {
        used.forEach(world.stock::put);
        if (!world.submit(LiveWorld.plan(what, amount, used, crafts), null, cpu).successful()
                || ((FrontLogic) (Object) cpu.craftingLogic).aco$front() == null) {
            throw new AssertionError("not on ACO's engine");
        }
    }

    /** 1000 parts of a saw and iron or steel (600 and 400 planned), 400 plates of iron alone; 200 top of 5 parts and 2 plates. */
    private void reserved(boolean eco) throws Exception {
        IPatternDetails makePart = pattern(part, new In(worn, 1, saw), new In(null, 1, iron, steel));
        IPatternDetails makePlate = pattern(plate, new In(null, 1, iron));
        IPatternDetails makeTop = pattern(top, new In(null, 5, part), new In(null, 2, plate));
        CraftingCPUCluster cpu = world.cpu(2_000);
        world.provide(eco ? new Eco("eco", 1_000_000L, false, makePart) : plain(makePart));
        world.provide(plain(makePlate, makeTop));
        world.service.onServerEndTick();
        Map<IPatternDetails, Long> crafts = new LinkedHashMap<>();
        crafts.put(makePart, 1_000L);
        crafts.put(makePlate, 400L);
        crafts.put(makeTop, 200L);
        submit(cpu, top, 200, Map.of(saw, 1_000L, iron, 1_000L, steel, 400L), crafts);
        int ticks = 0;
        while (cpu.isBusy() && ticks++ < 2_000) {
            tick();
        }
        check(!cpu.isBusy() && world.stock.getOrDefault(top, 0L) == 200L, "eco " + eco + ": 200 top made: " + world.stock + log);
        check(world.stock.getOrDefault(worn, 0L) == 1_000L && world.stock.getOrDefault(iron, 0L) == 0L
                && world.stock.getOrDefault(steel, 0L) == 0L, "the saws worn once are back, the rest is used: " + world.stock);
        // More saws than one of a kind bounds nothing: the parts still go in batches.
        check(!eco || log.stream().filter(line -> line.contains("batch")).count() == 2 && log.size() == 2, "in two batches: " + log);
    }

    /** One saw that lasts: a batch takes as many crafts as the iron covers, not as many as there are saws. */
    private void oneSaw() throws Exception {
        IPatternDetails makePart = pattern(part, new In(worn, 1, saw), new In(null, 1, iron));
        CraftingCPUCluster cpu = world.cpu(3);
        world.provide(new Eco("eco", 1_000_000L, false, makePart));
        world.service.onServerEndTick();
        submit(cpu, part, 500, Map.of(saw, 1L, iron, 500L), Map.of(makePart, 500L));
        tick();
        check(List.of("eco batch of 500").equals(log), "one saw, one batch: " + log);
    }

    /** 1000 parts of one iron; the first provider breaks off after a batch of 500, {@code providers} of them serve it. */
    private void brokenOff(int providers) throws Exception {
        IPatternDetails makePart = pattern(part, new In(null, 1, iron));
        CraftingCPUCluster cpu = world.cpu(2_000);
        world.provide(new Eco("first", 500L, true, makePart));
        if (providers > 1) {
            world.provide(new Eco("second", 500L, false, makePart));
        }
        world.service.onServerEndTick();
        submit(cpu, part, 1_000, Map.of(iron, 1_000L), Map.of(makePart, 1_000L));
        tick();
        Field field = CraftingCpuLogic.class.getDeclaredField("job");
        field.setAccessible(true);
        boolean paused = ((ECOExternalCpuJob) field.get(cpu.craftingLogic)).neoecoae$suspended();
        List<String> first = List.copyOf(log);
        long singles = first.stream().filter(line -> line.endsWith("single")).count();
        check(paused && first.equals(List.of("first batch of 500 (breaks off)")) && singles == 0L,
                providers + " provider(s): paused " + paused + ", nothing after the one that broke off: " + first.size());
        log.clear();
        tick();
        check(log.isEmpty() && cpu.isBusy(), "nor while it is paused");
        ((ECOExternalCpuJob) field.get(cpu.craftingLogic)).neoecoae$suspended(false);
        tick();
        check(!log.isEmpty(), "it goes on once the player lets it");
    }

    private static void check(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }
}
