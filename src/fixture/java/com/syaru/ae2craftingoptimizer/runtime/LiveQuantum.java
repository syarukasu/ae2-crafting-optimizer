package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.google.gson.internal.UnsafeAllocator;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.example.addon.ForcedPlan;
import net.example.addon.Seen;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPUCluster;
import net.pedroksl.advanced_ae.common.entities.AdvCraftingBlockEntity;

/** {@link LiveOrders} on Advanced AE's quantum computer: two crafts at once, one cancelled, both saved midway. */
public final class LiveQuantum {
    private final AEKey top = LivePatterns.key(Items.DIAMOND);
    private final AEKey mid = LivePatterns.key(Items.STICK);
    private final AEKey leaf = LivePatterns.key(Items.STONE);
    private final IPatternDetails makeMid = LivePatterns.encoded(Items.STICK, Items.STONE, 3);
    private final IPatternDetails makeTop = LivePatterns.encoded(Items.DIAMOND, Items.STICK, 2);
    private final boolean aco;

    private LiveQuantum(boolean aco) {
        this.aco = aco;
    }

    /** {@code args}: {@code aco} where its mixins are applied. */
    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        LiveQuantum cases = new LiveQuantum(Set.of(args).contains("aco"));
        cases.parallel(false);
        cases.parallel(true);
        cases.reloaded();
        if (Set.of(args).contains("addon")) {
            cases.startedWithoutItems();
        }
    }

    private AdvCraftingCPUCluster computer(LiveWorld world) throws Exception {
        AdvCraftingCPUCluster cluster = new AdvCraftingCPUCluster(BlockPos.ZERO, BlockPos.ZERO);
        Core core = UnsafeAllocator.INSTANCE.newInstance(Core.class);
        core.node = world.node(core, null);
        core.where = world.level;
        core.computer = cluster;
        Method add = AdvCraftingCPUCluster.class.getDeclaredMethod("addBlockEntity", AdvCraftingBlockEntity.class);
        add.setAccessible(true);
        add.invoke(cluster, core);
        world.machines.put(AdvCraftingBlockEntity.class, Set.of(core));
        world.others.add(() -> !cluster.getActiveCPUs().isEmpty());
        world.service.addNode(core.node, null);
        world.service.onServerEndTick();
        return cluster;
    }

    private LiveWorld world(long leaves) throws Exception {
        LiveWorld world = new LiveWorld();
        world.stock.put(leaf, leaves);
        world.provide(makeMid, makeTop);
        return world;
    }

    private void submitBoth(LiveWorld world, AdvCraftingCPUCluster cluster) {
        check(world.service.submitJob(LiveWorld.plan(top, 10, Map.of(leaf, 60L), Map.of(makeMid, 20L, makeTop, 10L)),
                null, null, false, world.player).successful(), "the first craft");
        check(world.service.submitJob(LiveWorld.plan(mid, 5, Map.of(leaf, 15L), Map.of(makeMid, 5L)),
                null, null, false, world.player).successful(), "the second craft");
        check(cluster.getActiveCPUs().size() == 2, "both run at once");
        fronted(cluster);
    }

    private void fronted(AdvCraftingCPUCluster cluster) {
        for (AdvCraftingCPU cpu : cluster.getActiveCPUs()) {
            check(!aco || ((FrontLogic) (Object) cpu.craftingLogic).aco$front() != null, "on ACO's engine");
        }
    }

    private void parallel(boolean cancel) throws Exception {
        LiveWorld world = world(100L);
        AdvCraftingCPUCluster cluster = computer(world);
        submitBoth(world, cluster);
        world.tick();
        if (cancel) {
            for (AdvCraftingCPU cpu : new ArrayList<>(cluster.getActiveCPUs())) {
                if (cpu.getJobStatus().crafting().what().equals(mid)) {
                    cpu.cancelJob();
                }
            }
        }
        check(world.run(200), "the crafts end");
        say(cancel ? "one cancelled" : "two at once", world, List.of());
    }

    /** A craft started without 9 of its leaf, beside another: a player brings them while both run. */
    private void startedWithoutItems() throws Exception {
        LiveWorld world = world(66L);
        AdvCraftingCPUCluster cluster = computer(world);
        KeyCounter byHand = new KeyCounter();
        byHand.add(leaf, 9);
        check(world.service.submitJob(new ForcedPlan(LiveWorld.plan(top, 10, Map.of(leaf, 51L),
                Map.of(makeMid, 20L, makeTop, 10L)), byHand), null, null, false, world.player).successful(), "started");
        check(world.service.submitJob(LiveWorld.plan(mid, 5, Map.of(leaf, 15L), Map.of(makeMid, 5L)),
                null, null, false, world.player).successful(), "the craft beside it");
        fronted(cluster);
        check(!world.run(60) && cluster.getActiveCPUs().size() == 1, "one waits for what is missing");
        long awaited = cluster.getActiveCPUs().get(0).craftingLogic.getWaitingFor(leaf);
        world.insert(leaf, 9, appeng.api.config.Actionable.MODULATE);
        check(world.run(100), "then it ends");
        say("started without " + awaited, world, List.of());
    }

    private void reloaded() throws Exception {
        LiveWorld world = world(100L);
        AdvCraftingCPUCluster cluster = computer(world);
        submitBoth(world, cluster);
        world.tick();
        CompoundTag saved = new CompoundTag();
        cluster.writeToNBT(saved);
        LiveWorld next = world(0L);
        next.stock.putAll(world.stock);
        AdvCraftingCPUCluster restored = computer(next);
        restored.readFromNBT(saved.copy());
        check(restored.getActiveCPUs().size() == 2, "both are restored");
        fronted(restored);
        next.service.onServerEndTick();
        next.machine.addAll(world.machine);
        check(next.run(200), "the crafts end after the reload");
        say("reloaded", next, world.pushed);
    }

    private static void say(String name, LiveWorld world, List<IPatternDetails> before) {
        Map<String, Long> stock = new TreeMap<>();
        world.stock.forEach((key, amount) -> stock.put(key.getId().getPath(), amount));
        System.out.println("LIVE quantum " + name + ": " + stock + " pushes " + (before.size() + world.pushed.size())
                + " hooks " + Seen.CALLS);
        Seen.CALLS.clear();
    }

    /** The computer's core block, as far as its cluster asks it. */
    static final class Core extends AdvCraftingBlockEntity {
        private IGridNode node;
        private Level where;
        private AdvCraftingCPUCluster computer;

        private Core() {
            super(null, null, null);
        }

        @Override
        public IGridNode getActionableNode() {
            return node;
        }

        @Override
        public AdvCraftingCPUCluster getCluster() {
            return computer;
        }

        @Override
        public Level getLevel() {
            return where;
        }

        @Override
        public boolean isCoreBlock() {
            return true;
        }

        @Override
        public void setCoreBlock(boolean core) {
            // The fixture's computer has the one block.
        }

        @Override
        public void updateStatus(AdvCraftingCPUCluster cluster) {
            // No block in a world to redraw.
        }

        @Override
        public void saveChanges() {
            // Nothing is saved to a chunk.
        }

        @Override
        public long getStorageBytes() {
            return 1L << 40;
        }

        @Override
        public int getStorageMultiplier() {
            return 0;
        }

        @Override
        public int getAcceleratorThreads() {
            return 7;
        }

        @Override
        public int getAccelerationMultiplier() {
            return 0;
        }
    }
}
