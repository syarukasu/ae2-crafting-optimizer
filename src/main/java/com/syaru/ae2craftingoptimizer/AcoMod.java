package com.syaru.ae2craftingoptimizer;

import com.syaru.ae2craftingoptimizer.order.OrderNetwork;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.unified.ReturnCommand;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.UnifiedCommand;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.fml.common.Mod;

/** ACO entry point. Behaviour lives in mixins; this class wires diagnostics, v3 jobs,
 * the order channel and commands. */
@Mod(AcoMod.MOD_ID)
public final class AcoMod {
    public static final String MOD_ID = "ae2_crafting_optimizer";

    public AcoMod(IEventBus modBus) {
        modBus.addListener(OrderNetwork::register);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> ReturnStores.attach(event.getServer()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            UnifiedTicker.clear();
            ReturnStores.detach();
        });
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        UnifiedCommand.register(event.getDispatcher(), event.getBuildContext());
        ReturnCommand.register(event.getDispatcher());
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (!event.getServer().isRunning()) {
            return;
        }
        UnifiedTicker.tick(appeng.hooks.ticking.TickHandler.instance().getCurrentTick());
        if (AcoFlags.ENABLE_DIAG) {
            Diag.onServerTick();
        }
    }
}
