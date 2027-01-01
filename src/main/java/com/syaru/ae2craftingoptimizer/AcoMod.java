package com.syaru.ae2craftingoptimizer;

import com.syaru.ae2craftingoptimizer.api.KeyVariants;
import com.syaru.ae2craftingoptimizer.compat.ModTargets;
import com.syaru.ae2craftingoptimizer.compat.biggerstacks.LongStackSlots;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.compat.machines.TileContext;
import com.syaru.ae2craftingoptimizer.compat.mekanism.ChemicalTargets;
import com.syaru.ae2craftingoptimizer.order.OrderNetwork;
import com.syaru.ae2craftingoptimizer.runtime.ledger.StoreOwners;
import com.syaru.ae2craftingoptimizer.runtime.target.SideState;
import com.syaru.ae2craftingoptimizer.runtime.target.SinkTargets;
import com.syaru.ae2craftingoptimizer.unified.UnifiedCommand;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.unified.plan.BigOrders;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnCommand;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.config.AcoIds;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.common.Mod;

/** ACO entry point. Behaviour lives in mixins; this class wires diagnostics, v3 jobs,
 * the order channel and commands. */
@Mod(AcoMod.MOD_ID)
public final class AcoMod {
    public static final String MOD_ID = AcoIds.MOD_ID;

    public AcoMod() {
        OrderNetwork.register(BigOrders::confirm);
        ChemicalTargets.install();
        LongStackSlots.install();
        KeyVariants.install(new TearCards.Rules());
        SinkTargets.install(ModTargets::kind);
        SinkTargets.install((SideState.Reader) ModTargets::state);
        MinecraftForge.EVENT_BUS.addListener(this::onRegisterCommands);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        MinecraftForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            TileContext.attach();
            ReturnStores.attach(event.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            TileContext.detach();
            UnifiedTicker.clear();
            ReturnStores.detach();
            StoreOwners.clear();
            PatternIds.Server.release();
        });
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        UnifiedCommand.register(event.getDispatcher(), event.getBuildContext());
        ReturnCommand.register(event.getDispatcher());
    }

    /**
     * The end of the server tick. The v3 jobs already ran inside AE2's crafting tick (each CPU logic's
     * {@code tickCraftingLogic} and the crafting service's end-of-tick catch-up); here only the automatic
     * returns are retried, CPUs on no grid are parked or dropped (they run nothing), and the diagnostic
     * counters are rolled.
     */
    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        ReturnStores.retry(appeng.hooks.ticking.TickHandler.instance().getCurrentTick());
        UnifiedTicker.sweep();
        if (AcoFlags.ENABLE_DIAG) {
            Diag.onServerTick();
        }
    }
}
