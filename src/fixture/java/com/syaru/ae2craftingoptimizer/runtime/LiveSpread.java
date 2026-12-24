package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

/**
 * One pattern in several of AE2's own pattern providers, each before a machine of its own: what each machine holds after
 * every tick, with batches or a copy at a time, is what AE2's round robin gives it.
 */
public final class LiveSpread {
    private static final int CASES = Integer.getInteger("aco.spreads", 300);
    private final AEKey made = LivePatterns.key(Items.STICK);
    private final AEKey used = LivePatterns.key(Items.STONE);
    private final LiveWorld world = new LiveWorld();
    private final LiveProviders providers = new LiveProviders(world);
    private final List<LiveProviders.Provider> all = new ArrayList<>();

    private LiveSpread() throws Exception {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        Random random = new Random(20_261_225L);
        for (int c = 0; c < CASES; c++) {
            new LiveSpread().run(c, new Random(random.nextLong()));
            new LiveSpread().chain(c, new Random(random.nextLong()));
        }
    }

    private String state(int provider) {
        return " " + all.get(provider).machine().got + (all.get(provider).logic().isBusy() ? "+" : "");
    }

    private void run(int number, Random random) throws Exception {
        int each = 1 + random.nextInt(4);
        IPatternDetails pattern = LivePatterns.encoded(Items.STICK, Items.STONE, each);
        int count = 2 + random.nextInt(8);
        boolean endless = random.nextInt(3) == 0;
        boolean blocking = random.nextInt(4) == 0;
        // A machine that works while a small CPU is still pushing makes the course one of time, not of the deal.
        boolean still = random.nextBoolean();
        long[] speed = new long[count];
        long[] full = new long[count];
        StringBuilder what = new StringBuilder("spread " + number + " takes " + each + (blocking ? " blocking" : "") + " rooms");
        for (int i = 0; i < count; i++) {
            full[i] = endless ? 1_000_000L : 1 + random.nextInt(random.nextBoolean() ? 20 : 300);
            speed[i] = still ? 0 : random.nextInt(random.nextBoolean() ? 3 : 40);
            what.append(' ').append(full[i]).append('/').append(speed[i]);
            LiveProviders.Provider provider = providers.ae2(new BlockPos(i, 0, 0), pattern, new LiveProviders.Machine(full[i]));
            provider.config().putSetting(Settings.BLOCKING_MODE, blocking ? YesNo.YES : YesNo.NO);
            all.add(provider);
        }
        world.stock.put(used, 1_000_000L);
        world.service.onServerEndTick();
        int orders = 1 + random.nextInt(3);
        boolean slow = still && random.nextInt(3) == 0;
        CraftingCPUCluster cpu = world.cpu(slow ? random.nextInt(4) : 16 * 200);
        for (int order = 0; order < orders; order++) {
            long amount = 1 + random.nextInt(slow || random.nextBoolean() ? 60 : 2_000);
            if (!world.submit(LiveWorld.plan(made, amount, Map.of(used, amount * each), Map.of(pattern, amount)), null, cpu)
                    .successful()) {
                throw new AssertionError("not submitted");
            }
            StringBuilder course = new StringBuilder();
            for (int tick = 0; tick < (slow ? 300 : 30) && cpu.isBusy(); tick++) {
                world.tick();
                if (!slow) {
                    course.append(" |");
                }
                for (int i = 0; i < count; i++) {
                    LiveProviders.Machine machine = all.get(i).machine();
                    if (!slow) {
                        course.append(state(i));
                    }
                    long done = Math.min(speed[i], machine.got / each);
                    machine.got -= done * each;
                    machine.room = Math.min(full[i], machine.room + done * each);
                    if (done > 0) {
                        world.machine.add(new GenericStack(made, done));
                    }
                }
            }
            for (int i = 0; slow && i < count; i++) {
                course.append(state(i));
            }
            System.out.println("LIVE " + what + " order " + order + " of " + amount + " cpu " + cpu.getCoProcessors() + course);
            if (cpu.isBusy()) {
                return;
            }
        }
    }

    /** What a chain is made of: its middle item trickles in from machines of its own speed. */
    private void chain(int number, Random random) throws Exception {
        AEKey top = LivePatterns.key(Items.DIAMOND);
        int each = 1 + random.nextInt(3);
        IPatternDetails middle = LivePatterns.encoded(Items.STICK, Items.STONE, 1);
        IPatternDetails last = LivePatterns.encoded(Items.DIAMOND, Items.STICK, each);
        int makers = 1 + random.nextInt(4);
        int count = makers + 2 + random.nextInt(7);
        boolean blocking = random.nextInt(4) == 0;
        boolean ranks = random.nextInt(4) == 0;
        long[] full = new long[count];
        long[] speed = new long[count];
        StringBuilder what = new StringBuilder("chain " + number + " takes " + each + " makers " + makers
                + (blocking ? " blocking" : "") + (ranks ? " ranks" : "") + " rooms");
        for (int i = 0; i < count; i++) {
            full[i] = random.nextInt(3) == 0 ? 1_000_000L : 1 + random.nextInt(random.nextBoolean() ? 20 : 300);
            speed[i] = 1 + random.nextInt(random.nextBoolean() ? 3 : 40);
            what.append(' ').append(full[i]).append('/').append(speed[i]);
            LiveProviders.Provider provider = providers.ae2(new BlockPos(i, 0, 0), i < makers ? middle : last,
                    new LiveProviders.Machine(full[i]), ranks ? random.nextInt(3) : 0);
            provider.config().putSetting(Settings.BLOCKING_MODE, blocking ? YesNo.YES : YesNo.NO);
            all.add(provider);
        }
        world.service.onServerEndTick();
        int cpus = Math.max(1, random.nextInt(4));
        for (int i = 0; i < cpus; i++) {
            long amount = 1 + random.nextInt(random.nextBoolean() ? 30 : 500);
            world.stock.merge(used, amount * each, Long::sum);
            if (!world.submit(LiveWorld.plan(top, amount, Map.of(used, amount * each), Map.of(middle, amount * each, last,
                    amount)), null, world.cpu(16 * 200)).successful()) {
                throw new AssertionError("not submitted");
            }
            what.append(" order ").append(amount);
        }
        StringBuilder course = new StringBuilder();
        for (int tick = 0; tick < 40; tick++) {
            world.tick();
            course.append(" |");
            for (int i = 0; i < count; i++) {
                LiveProviders.Machine machine = all.get(i).machine();
                course.append(state(i));
                int takes = i < makers ? 1 : each;
                long done = Math.min(speed[i], machine.got / takes);
                machine.got -= done * takes;
                machine.room = Math.min(full[i], machine.room + done * takes);
                if (done > 0) {
                    world.machine.add(new GenericStack(i < makers ? made : top, done));
                }
            }
        }
        System.out.println((cpus == 1 ? "LIVE one " : "LIVE several ") + what + " cpu" + " " + course);
    }
}
