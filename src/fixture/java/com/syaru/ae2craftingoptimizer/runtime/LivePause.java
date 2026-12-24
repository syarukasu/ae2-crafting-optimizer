package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import java.util.Map;
import java.util.Set;
import net.example.addon.Seen;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;

/**
 * AE2-UELM's button that pauses a CPU's job ({@code live.PauseButton}): a paused craft pushes nothing, takes what comes
 * back and goes on where it was, the same with ACO, on its engine; the pause is saved with the CPU and ends with the
 * craft.
 */
public final class LivePause {
    private final AEKey top = LivePatterns.key(Items.DIAMOND);
    private final AEKey mid = LivePatterns.key(Items.STICK);
    private final AEKey leaf = LivePatterns.key(Items.STONE);
    private final IPatternDetails makeMid = LivePatterns.encoded(Items.STICK, Items.STONE, 3);
    private final IPatternDetails makeTop = LivePatterns.encoded(Items.DIAMOND, Items.STICK, 2);
    private final boolean aco;

    private LivePause(boolean aco) {
        this.aco = aco;
    }

    /** {@code args}: {@code aco} where its mixins are applied. */
    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        boolean aco = Set.of(args).contains("aco");
        new LivePause(aco).paused();
        if (aco) {
            // The button of the fixture's AE2 is not saved, as AE2-UELM's is.
            new LivePause(true).saved();
        }
    }

    private LiveWorld world(long leaves) throws Exception {
        LiveWorld world = new LiveWorld();
        world.stock.put(leaf, leaves);
        world.provide(makeMid, makeTop);
        world.service.onServerEndTick();
        return world;
    }

    private void submit(LiveWorld world, CraftingCPUCluster cpu) {
        check(world.submit(LiveWorld.plan(top, 10, Map.of(leaf, 60L), Map.of(makeMid, 20L, makeTop, 10L)), null, cpu)
                .successful(), "submitted");
        check(!aco || ((FrontLogic) (Object) cpu.craftingLogic).aco$front() != null, "on ACO's engine");
        check(!suspended(cpu.craftingLogic), "a new craft is not paused");
    }

    private void paused() throws Exception {
        LiveWorld world = world(200L);
        CraftingCPUCluster cpu = world.cpu(3);
        submit(world, cpu);
        world.tick();
        suspend(cpu.craftingLogic, true);
        check(suspended(cpu.craftingLogic), "the screen shows it paused");
        int before = world.pushed.size();
        check(before > 0 && !world.run(20) && world.pushed.size() == before, "nothing is pushed while paused");
        check(world.machine.isEmpty() && world.stock.getOrDefault(mid, 0L) == 0L, "what comes back is the craft's");
        suspend(cpu.craftingLogic, false);
        check(!suspended(cpu.craftingLogic) && world.run(100), "it goes on and ends");
        submit(world, cpu);
        world.tick();
        suspend(cpu.craftingLogic, true);
        cpu.cancelJob();
        check(!suspended(cpu.craftingLogic) && !cpu.isBusy(), "a cancelled craft is paused no more");
        world.run(5);
        submit(world, cpu);
        check(world.run(100), "nor is the next");
        System.out.println("LIVE pause: made " + world.stock(top) + " hooks " + Seen.CALLS);
        Seen.CALLS.clear();
    }

    private void saved() throws Exception {
        LiveWorld world = world(60L);
        CraftingCPUCluster cpu = world.cpu(3);
        submit(world, cpu);
        world.tick();
        suspend(cpu.craftingLogic, true);
        CompoundTag saved = new CompoundTag();
        cpu.writeToNBT(saved);
        LiveWorld next = world(0L);
        CraftingCPUCluster restored = next.cpu(3);
        restored.readFromNBT(saved.copy());
        check(suspended(restored.craftingLogic), "paused after the reload");
        next.service.onServerEndTick();
        next.machine.addAll(world.machine);
        check(!next.run(20) && next.pushed.isEmpty(), "and pushes nothing");
        suspend(restored.craftingLogic, false);
        check(next.run(100) && next.stock(top) == 10L, "it goes on and ends");
    }

    private static boolean suspended(CraftingCpuLogic logic) {
        try {
            return (Boolean) logic.getClass().getMethod("isJobSuspended").invoke(logic);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError(missing);
        }
    }

    private static void suspend(CraftingCpuLogic logic, boolean on) {
        try {
            logic.getClass().getMethod("setJobSuspended", boolean.class).invoke(logic, on);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError(missing);
        }
    }

    private static void check(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }
}
