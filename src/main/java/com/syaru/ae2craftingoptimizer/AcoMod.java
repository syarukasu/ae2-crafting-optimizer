package com.syaru.ae2craftingoptimizer;

import com.syaru.ae2craftingoptimizer.compat.TileContext;
import com.syaru.ae2craftingoptimizer.order.OrderNetwork;
import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.TickOrderProbe;
import com.syaru.ae2craftingoptimizer.unified.ReturnCommand;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.UnifiedCommand;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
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
    public static final String MOD_ID = "ae2_crafting_optimizer";

    public AcoMod() {
        OrderNetwork.register();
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
            TickOrderProbe.reset();
        });
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        UnifiedCommand.register(event.getDispatcher(), event.getBuildContext());
        ReturnCommand.register(event.getDispatcher());
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            TickOrderProbe.serverTickStart();
            return;
        }
        UnifiedTicker.tick(appeng.hooks.ticking.TickHandler.instance().getCurrentTick());
        if (AcoFlags.ENABLE_DIAG) {
            Diag.onServerTick();
        }
    }
}
