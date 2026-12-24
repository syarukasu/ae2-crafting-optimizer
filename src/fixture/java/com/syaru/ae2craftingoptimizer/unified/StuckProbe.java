package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoStallDiagnostic;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;

/** Fixture access to what {@code /aco stuck} writes. */
public final class StuckProbe {
    private StuckProbe() {
    }

    public static int grid(List<AcoStallDiagnostic<AEKey>> found, Consumer<Component> chat) {
        return StuckReport.grid(found, chat);
    }

    public static int job(List<AcoStallDiagnostic<AEKey>> found, Consumer<Component> chat) {
        return StuckReport.job(found, chat);
    }
}
