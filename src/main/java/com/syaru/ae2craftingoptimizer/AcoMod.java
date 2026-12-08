package com.syaru.ae2craftingoptimizer;

import com.syaru.ae2craftingoptimizer.runtime.AcoFlags;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.common.Mod;

/** ACO v2 entry point. All behaviour lives in mixins; this class only wires diagnostics. */
@Mod(AcoMod.MOD_ID)
public final class AcoMod {
    public static final String MOD_ID = "ae2_crafting_optimizer";

    public AcoMod() {
        if (AcoFlags.ENABLE_DIAG) {
            MinecraftForge.EVENT_BUS.addListener(this::onServerTick);
        }
    }

    private void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            Diag.onServerTick();
        }
    }
}
