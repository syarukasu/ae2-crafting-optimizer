package com.syaru.ae2craftingoptimizer.integration;

import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformerActivity;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Per-target Forge audit used on the pinned Mixin 0.8.5 runtime. */
public final class AppliedMixinOwners {
    private AppliedMixinOwners() {}

    public static boolean matches(String target, Set<String> required, Set<String> allowed) {
        try {
            if (Launcher.INSTANCE == null
                    || !"0.8.5".equals(MixinEnvironment.getCurrentEnvironment().getVersion())) return false;
            var trail = Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (trail == null) return false;
            // Do not trigger loading of a previously unobserved mod class to establish absence.
            if (trail.getActivityFor(target).stream().noneMatch(AppliedMixinOwners::classLoading)) return false;
            // Wait for an in-flight definition; this does not initialize the class.
            Class.forName(target, false, AppliedMixinOwners.class.getClassLoader());
            boolean loaded = false;
            boolean transformed = false;
            Set<String> owners = new HashSet<>();
            for (var activity : trail.getActivityFor(target)) {
                String[] context = activity.getContext();
                if (classLoading(activity)) loaded = true;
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
            var registrations = RegisteredOwners.READER == null ? null : RegisteredOwners.READER.forTarget(target);
            boolean result = loaded && transformed == !owners.isEmpty() && owners.equals(registrations)
                    && allowed.containsAll(owners) && owners.containsAll(required);
            if (!result && Boolean.getBoolean("aco.measure.receiptGateTrace")) {
                System.getLogger("ACO.MixinOwners").log(System.Logger.Level.INFO,
                        "ACO mixin proof target=" + target + " loaded=" + loaded
                                + " transformed=" + transformed + " applied=" + owners + " registered=" + registrations);
            }
            return result;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean classLoading(ITransformerActivity activity) {
        var context = activity.getContext();
        return activity.getType() == ITransformerActivity.Type.REASON && context.length == 1
                && ITransformerActivity.CLASSLOADING_REASON.equals(context[0]);
    }

    // A nested transformation can interrupt Forge's per-class APP audit consumer. Compare its records
    // with the registered mixins on the target itself. The pinned Mixin API's getAppliedMixins instead
    // records a mixin on the mixin's own ClassInfo. Missing cache or module access declines the path.
    private record RegisteredOwners(Method fromCache, Method getMixins) {
        private static final RegisteredOwners READER = open();

        private static RegisteredOwners open() {
            try {
                var type = Class.forName("org.spongepowered.asm.mixin.transformer.ClassInfo", false,
                        MixinEnvironment.class.getClassLoader());
                Method lookup = type.getMethod("fromCache", String.class);
                Method registrations = type.getDeclaredMethod("getMixins");
                return lookup.trySetAccessible() && registrations.trySetAccessible()
                        ? new RegisteredOwners(lookup, registrations) : null;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                return null;
            }
        }

        private Set<String> forTarget(String target) throws ReflectiveOperationException {
            Object info = fromCache.invoke(null, target);
            if (info == null || !(getMixins.invoke(info) instanceof Set<?> entries)) return null;
            var owners = new HashSet<String>();
            for (var entry : entries) {
                if (!(entry instanceof IMixinInfo mixin) || !mixin.getTargetClasses().contains(target)) return null;
                if (!owners.add(mixin.getConfig().getName() + ":" + mixin.getName())) return null;
            }
            return owners;
        }
    }
}
