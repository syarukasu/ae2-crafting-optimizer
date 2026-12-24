package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.syaru.ae2craftingoptimizer.unified.front.FrontLogic;
import java.util.Map;
import net.example.addon.WideProvider;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;

/**
 * Beside an add-on that hooks AE2's push loop: a craft whose pattern lies in one of its providers stays with AE2's logic only
 * where the provider takes crafts by a way of its own; in one that is AE2's with more slots, ACO's engine runs it.
 */
public final class LiveClaims {
    private LiveClaims() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        runs(PatternProviderLogic.class, true);
        runs(WideProvider.class, true);
        runs(WideProvider.Own.class, false);
        System.out.println("LIVE claims told apart");
    }

    private static void runs(Class<? extends PatternProviderLogic> type, boolean onAco) throws Exception {
        AEKey used = LivePatterns.key(Items.STONE);
        IPatternDetails pattern = LivePatterns.encoded(Items.STICK, Items.STONE, 1);
        LiveWorld world = new LiveWorld();
        LiveProviders.Machine machine = new LiveProviders.Machine(100L);
        new LiveProviders(world).ae2(new BlockPos(0, 0, 0), pattern, machine, 0, type);
        world.stock.put(used, 20L);
        world.service.onServerEndTick();
        CraftingCPUCluster cpu = world.cpu(3);
        boolean submitted = world.submit(LiveWorld.plan(LivePatterns.key(Items.STICK), 20, Map.of(used, 20L),
                Map.of(pattern, 20L)), null, cpu).successful();
        boolean moved = ((FrontLogic) (Object) cpu.craftingLogic).aco$front() != null;
        for (int tick = 0; tick < 60; tick++) {
            world.tick();
        }
        if (!submitted || moved != onAco || machine.got != 20L) {
            throw new AssertionError(type + ": submitted " + submitted + ", on ACO's engine " + moved + ", pushed " + machine.got);
        }
    }
}
