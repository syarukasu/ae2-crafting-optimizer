package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.LockCraftingMode;
import appeng.api.config.Settings;
import appeng.api.config.YesNo;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.StuckProbe;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBlockTarget;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallDiagnostic;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallReason;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;

/**
 * Why a craft on ACO's engine does not go on, asked through API v5 over AE2's own CPU, crafting service and pattern
 * providers: each reason with its key, its amount and the blocks it is about, nothing for a craft that runs, what {@code
 * /aco stuck} writes, and that asking, at every tick of a craft, changes nothing of it.
 */
public final class LiveStalls {
    private static final BlockPos POS = new BlockPos(5, 64, -7);
    private static final AcoBlockTarget UP = new AcoBlockTarget("minecraft:the_nether", 5, 64, -7, "up", true, 5, 65, -7);
    private static final AcoBlockTarget ALONE = new AcoBlockTarget("minecraft:the_nether", 5, 64, -7, "up", false, 5, 65, -7);
    private final AEKey top = LivePatterns.key(Items.DIAMOND);
    private final AEKey mid = LivePatterns.key(Items.STICK);
    private final AEKey leaf = LivePatterns.key(Items.STONE);
    private final IPatternDetails makeMid = LivePatterns.encoded(Items.STICK, Items.STONE, 3);
    private final IPatternDetails makeTop = LivePatterns.encoded(Items.DIAMOND, Items.STICK, 2);
    private final LiveWorld world = new LiveWorld();
    private final LiveProviders providers = new LiveProviders(world);
    private final CraftingCPUCluster cpu = world.cpu(3);

    private LiveStalls() throws Exception {
        world.stock.put(leaf, 1_000L);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        new LiveStalls().noProvider();
        new LiveStalls().offline();
        new LiveStalls().full();
        new LiveStalls().noMachine();
        new LiveStalls().busy();
        new LiveStalls().locked();
        new LiveStalls().blocking();
        new LiveStalls().noEnergy();
        new LiveStalls().foreign();
        new LiveStalls().advanced();
        new LiveStalls().directional();
        new LiveStalls().severalProviders();
        new LiveStalls().waiting();
        new LiveStalls().paused();
        new LiveStalls().runs();
        changesNothing();
        System.out.println("LIVE stalls told apart");
    }

    /** Twenty of the middle item, from sixty stones. */
    private void order() {
        submit(LiveWorld.plan(mid, 20, Map.of(leaf, 60L), Map.of(makeMid, 20L)));
    }

    private void submit(appeng.api.networking.crafting.ICraftingPlan plan) {
        world.service.onServerEndTick();
        check(world.submit(plan, null, cpu).successful(), "submitted");
        check(((FrontLogic) (Object) cpu.craftingLogic).aco$front() != null, "on ACO's engine");
    }

    private List<AcoStallDiagnostic<AEKey>> ask() {
        return AcoV5.api().diagnoseGrid(world.grid);
    }

    private UnifiedJob job() {
        return ((UnifiedHost) (Object) cpu).aco$jobs().job();
    }

    /** The one entry there is. */
    private void only(AcoStallReason reason, AEKey key, long left, AcoBlockTarget... blocks) {
        List<AcoStallDiagnostic<AEKey>> found = ask();
        check(found.size() == 1, reason + " alone: " + found);
        entry(found.get(0), reason, key, left, blocks);
    }

    private void entry(AcoStallDiagnostic<AEKey> entry, AcoStallReason reason, AEKey key, long left, AcoBlockTarget... blocks) {
        check(entry.reason() == reason && key.equals(entry.waitingKey()) && entry.remaining().equals(BigInteger.valueOf(left)),
                reason + " of " + left + " x " + key + ": " + entry);
        check(entry.locations().equals(List.of(blocks)), "at " + List.of(blocks) + ": " + entry);
        check(entry.jobId().equals(job().meta().jobId()) && entry.targetKey().equals(cpu.getJobStatus().crafting().what()),
                "of the job: " + entry);
    }

    private void noProvider() throws Exception {
        order();
        world.tick();
        only(AcoStallReason.NO_PROVIDER, mid, 20);
        UUID id = job().meta().jobId();
        check(AcoV5.api().diagnoseJob(world.grid, id).equals(ask()) && AcoV5.api().diagnoseJob(world.grid, UUID.randomUUID())
                .isEmpty(), "one job by its id");
        int slot = ((UnifiedHost) (Object) cpu).aco$jobs().slotId();
        check(AcoV5.api().diagnoseCpu(world.grid, slot).equals(ask()) && AcoV5.api().diagnoseCpu(world.grid, slot + 1).isEmpty(),
                "one CPU by its slot");
        check(AcoV5.api().diagnoseGrid(null).isEmpty(), "no grid, no jobs");
    }

    private void offline() throws Exception {
        providers.ae2(POS, makeMid, new LiveProviders.Machine(100)).online()[0] = false;
        order();
        only(AcoStallReason.NO_PROVIDER, mid, 20, UP);
    }

    private void full() throws Exception {
        LiveProviders.Provider provider = providers.ae2(POS, makeMid, new LiveProviders.Machine(6));
        order();
        world.tick();
        world.tick();
        check(provider.machine().got == 6 && provider.machine().room == 0, "two crafts went in");
        List<AcoStallDiagnostic<AEKey>> found = ask();
        check(found.size() == 2, "the machine is full, and two crafts are out: " + found);
        entry(found.get(0), AcoStallReason.TARGET_FULL, mid, 18, UP);
        entry(found.get(1), AcoStallReason.WAITING_OUTPUT, mid, 2, UP);
        List<String> lines = new ArrayList<>();
        List<Component> chat = new ArrayList<>();
        check(StuckProbe.grid(found, line -> { lines.add(line.getString()); chat.add(line); }) == 2, "two steps held up");
        check(lines.size() == 3 && lines.get(0).startsWith("job " + job().meta().jobId()) && lines.get(1).contains("TARGET_FULL")
                && lines.get(1).contains(" x 18") && lines.get(1).contains("provider [5 64 -7] up to [5 65 -7]"), "in chat: " + lines);
        check(chat.get(1).toString().contains("/execute in minecraft:the_nether run tp @s 5 65 -7"), "a click goes there: " + chat);
        provider.machine().room = 1_000L;
        check(ask().isEmpty(), "room again, and the craft goes on: " + ask());
    }

    private void noMachine() throws Exception {
        providers.ae2(POS, makeMid, null);
        order();
        only(AcoStallReason.TARGET_FULL, mid, 20, ALONE);
    }

    private void busy() throws Exception {
        LiveProviders.Provider provider = providers.ae2(POS, makeMid, new LiveProviders.Machine(0));
        provider.holds(new GenericStack(leaf, 2));
        order();
        only(AcoStallReason.PROVIDER_BUSY, mid, 20, UP);
    }

    private void locked() throws Exception {
        LiveProviders.Provider provider = providers.ae2(POS, makeMid, new LiveProviders.Machine(100));
        provider.config().putSetting(Settings.LOCK_CRAFTING_MODE, LockCraftingMode.LOCK_UNTIL_RESULT);
        order();
        world.tick();
        List<AcoStallDiagnostic<AEKey>> found = ask();
        check(found.size() == 2, "locked until the craft it took comes back: " + found);
        entry(found.get(0), AcoStallReason.PROVIDER_BUSY, mid, 19, UP);
        entry(found.get(1), AcoStallReason.WAITING_OUTPUT, mid, 1, UP);
    }

    private void blocking() throws Exception {
        LiveProviders.Provider provider = providers.ae2(POS, makeMid, new LiveProviders.Machine(100));
        provider.config().putSetting(Settings.BLOCKING_MODE, YesNo.YES);
        provider.machine().got = 1;
        order();
        only(AcoStallReason.PROVIDER_BUSY, mid, 20, UP);
    }

    private void noEnergy() throws Exception {
        providers.ae2(POS, makeMid, new LiveProviders.Machine(100));
        order();
        world.dark = true;
        only(AcoStallReason.NO_ENERGY, mid, 20);
    }

    /** A provider that says nothing may take the next push: known only by its place. */
    private void foreign() throws Exception {
        providers.foreign(POS, makeMid);
        order();
        only(AcoStallReason.UNKNOWN, mid, 20, new AcoBlockTarget("minecraft:the_nether", 5, 64, -7, "", false, 5, 64, -7));
    }

    /** Advanced AE's provider: its machine full, then blocking for it, then free. */
    private void advanced() throws Exception {
        LiveProviders.Machine machine = new LiveProviders.Machine(0);
        var config = providers.advanced(POS, makeMid, face -> machine);
        order();
        only(AcoStallReason.TARGET_FULL, mid, 20, UP);
        machine.room = 100;
        machine.got = 1;
        config.putSetting(Settings.BLOCKING_MODE, YesNo.YES);
        only(AcoStallReason.PROVIDER_BUSY, mid, 20, UP);
        config.putSetting(Settings.BLOCKING_MODE, YesNo.NO);
        check(ask().isEmpty(), "free: " + ask());
    }

    /** Advanced AE's pattern that names a face: the room of that face counts, not of the default one. */
    private void directional() throws Exception {
        LiveProviders.Machine open = new LiveProviders.Machine(100);
        LiveProviders.Machine named = new LiveProviders.Machine(0);
        IPatternDetails west = AdvDirectionalFixture.adv(List.of(new GenericStack(mid, 3)), List.of(mid), new long[] {3},
                Map.of(mid, Direction.WEST));
        world.stock.put(mid, 60L);
        providers.advanced(POS, west, face -> face == Direction.WEST ? named : open);
        submit(LiveWorld.plan(leaf, 20, Map.of(mid, 60L), Map.of(west, 20L)));
        only(AcoStallReason.TARGET_FULL, leaf, 20, UP);
        named.room = 100;
        check(ask().isEmpty(), "room on the face named: " + ask());
    }

    /** One free provider is enough to go on; of those that are not, the full machine tells most. */
    private void severalProviders() throws Exception {
        providers.ae2(POS, makeMid, new LiveProviders.Machine(0));
        providers.ae2(POS.east(), makeMid, new LiveProviders.Machine(100)).holds(new GenericStack(leaf, 2));
        LiveProviders.Provider third = providers.ae2(POS.west(), makeMid, new LiveProviders.Machine(100));
        order();
        check(ask().isEmpty(), "the third takes it: " + ask());
        third.online()[0] = false;
        only(AcoStallReason.TARGET_FULL, mid, 20, UP);
    }

    /** What is out comes before the steps that wait for it. */
    private void waiting() throws Exception {
        providers.ae2(POS, makeMid, new LiveProviders.Machine(1_000));
        providers.ae2(POS.east(), makeTop, new LiveProviders.Machine(1_000));
        submit(LiveWorld.plan(top, 10, Map.of(leaf, 60L), Map.of(makeMid, 20L, makeTop, 10L)));
        for (int i = 0; i < 40; i++) {
            world.tick();
        }
        List<AcoStallDiagnostic<AEKey>> found = ask();
        check(found.size() == 2, "all of the middle is out, the top waits for it: " + found);
        entry(found.get(0), AcoStallReason.WAITING_OUTPUT, mid, 20, UP);
        entry(found.get(1), AcoStallReason.WAITING_INPUT, mid, 10);
        List<String> lines = new ArrayList<>();
        check(StuckProbe.grid(found, line -> lines.add(line.getString())) == 1 && lines.get(2).contains("1 step(s) wait"),
                "the waiting step only counted: " + lines);
        lines.clear();
        StuckProbe.job(found, line -> lines.add(line.getString()));
        check(lines.size() == 3 && lines.get(2).contains("WAITING_INPUT"), "listed for the job alone: " + lines);
        world.insert(mid, 20, appeng.api.config.Actionable.MODULATE);
        check(ask().isEmpty(), "it came back, and the top goes on: " + ask());
    }

    private void paused() throws Exception {
        providers.ae2(POS, makeMid, new LiveProviders.Machine(1_000));
        order();
        cpu.craftingLogic.getClass().getMethod("setJobSuspended", boolean.class).invoke(cpu.craftingLogic, true);
        only(AcoStallReason.PAUSED, mid, 20);
    }

    /** A craft that runs has nothing to say, in the middle of it or at its end. */
    private void runs() throws Exception {
        LiveProviders.Provider provider = providers.ae2(POS, makeMid, new LiveProviders.Machine(1_000));
        order();
        world.tick();
        check(provider.machine().got > 0 && provider.machine().got < 60 && ask().isEmpty(), "in the middle: " + ask());
        List<String> lines = new ArrayList<>();
        check(StuckProbe.grid(ask(), line -> lines.add(line.getString())) == 0 && lines.size() == 1, "one line: " + lines);
    }

    /** The same craft, asked about at every tick and never asked about. */
    private static void changesNothing() throws Exception {
        List<String> asked = new LiveStalls().course(true);
        List<String> left = new LiveStalls().course(false);
        check(asked.equals(left), "asking changes nothing:\n" + asked + "\n" + left);
    }

    private List<String> course(boolean asking) throws Exception {
        List<LiveProviders.Provider> three = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            three.add(providers.ae2(POS.east(i), makeMid, new LiveProviders.Machine(4)));
        }
        order();
        Object watcher = watcher(job().cpuInventory());
        List<String> course = new ArrayList<>();
        for (int tick = 0; tick < 60 && cpu.isBusy(); tick++) {
            if (asking) {
                ask();
                check(job() == null || watcher(job().cpuInventory()) == watcher, "the job's stock is watched as before");
            }
            world.tick();
            StringBuilder state = new StringBuilder();
            long gone = 0L;
            for (LiveProviders.Provider provider : three) {
                state.append(provider.machine().got).append(provider.logic().isBusy() ? "+ " : " ");
                gone += provider.machine().got / 3;
                provider.machine().room = tick % 3 == 0 ? 4 : provider.machine().room;
            }
            long made = gone - world.stock.getOrDefault(mid, 0L);
            if (made > 0) {
                world.machine.add(new GenericStack(mid, made));
            }
            course.add(state + "" + world.stock + world.energyUsed);
        }
        return course;
    }

    private static Object watcher(BigCountTable table) throws Exception {
        Field events = BigCountTable.class.getDeclaredField("events");
        events.setAccessible(true);
        Field watcher = events.getType().getDeclaredField("watcher");
        watcher.setAccessible(true);
        return watcher.get(events.get(table));
    }

    private static void check(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }
}
