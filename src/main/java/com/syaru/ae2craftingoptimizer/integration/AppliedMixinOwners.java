package com.syaru.ae2craftingoptimizer.integration;

import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformerActivity;
import java.util.HashSet;
import java.util.Set;
import org.spongepowered.asm.mixin.MixinEnvironment;

/** Per-target Forge audit used on the pinned Mixin 0.8.5 runtime. */
public final class AppliedMixinOwners {
    private AppliedMixinOwners() {}

    public static boolean matches(String target, Set<String> required, Set<String> allowed) {
        try {
            if (Launcher.INSTANCE == null
                    || !"0.8.5".equals(MixinEnvironment.getCurrentEnvironment().getVersion())) return false;
            var trail = Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (trail == null) return false;
            // Complete any in-flight class definition before inspecting its records. Do not initialize it.
            Class.forName(target, false, AppliedMixinOwners.class.getClassLoader());
            boolean loaded = false;
            boolean transformed = false;
            Set<String> owners = new HashSet<>();
            for (var activity : trail.getActivityFor(target)) {
                String[] context = activity.getContext();
                if (activity.getType() == ITransformerActivity.Type.REASON && context.length == 1
                        && ITransformerActivity.CLASSLOADING_REASON.equals(context[0])) loaded = true;
                if (activity.getType() != ITransformerActivity.Type.PLUGIN || context.length == 0
                        || !"mixin".equals(context[0])) continue;
                if (context.length == 3 && "APP".equals(context[1])) {
                    owners.add(context[2]);
                } else if (context.length == 2 && "A".equals(context[1])) {
                    transformed = true;
                } else {
                    return false;
                }
            }
            // A mixin-transformed class with a missing APP record cannot prove an empty owner set.
            boolean result = loaded && transformed == !owners.isEmpty()
                    && allowed.containsAll(owners) && owners.containsAll(required);
            if (!result && Boolean.getBoolean("aco.measure.receiptGateTrace")) {
                System.getLogger("ACO.MixinOwners").log(System.Logger.Level.INFO,
                        "ACO mixin proof target=" + target + " loaded=" + loaded
                                + " transformed=" + transformed + " owners=" + owners);
            }
            return result;
        } catch (ClassNotFoundException | LinkageError | RuntimeException unavailable) {
            return false;
        }
    }
}
