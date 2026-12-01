package com.syaru.ae2craftingoptimizer.integration;

import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformerActivity;
import cpw.mods.modlauncher.api.ITransformerAuditTrail;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.lang.reflect.Field;
import java.util.*;

public final class ScopedTransformOwners {
    private static final String T_ENGINE = "org.spongepowered.asm.mixin.transformer.MixinTransformer";
    private static final String T_PROCESSOR = "org.spongepowered.asm.mixin.transformer.MixinProcessor";
    private static final String T_CONFIG = "org.spongepowered.asm.mixin.transformer.MixinConfig";
    private static final String F_PROCESSOR = "processor";
    private static final String F_ACTIVE = "configs";
    private static final String F_PENDING = "pendingConfigs";
    private static final String F_PREPARED = "prepared";
    private static final String F_TARGET_MAP = "mixinMapping";

    private record AuditState(boolean loaded, boolean modified, Set<String> applied) {}

    private ScopedTransformOwners() {}

    public static boolean matches(String target, Set<String> required, Set<String> allowed) {
        return target != null && matchesAll(List.of(target), required, allowed);
    }

    public static boolean matchesAll(List<String> targets, Set<String> required, Set<String> allowed) {
        if (targets == null || targets.isEmpty() || required == null || allowed == null || !allowed.containsAll(required)) {
            return false;
        }
        try {
            List<Map<?, ?>> maps = snapshotTargetMaps();
            ITransformerAuditTrail trail = Launcher.INSTANCE.environment()
                    .getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (maps == null || trail == null) return false;
            for (String target : targets) {
                if (!verifyTarget(target, maps, trail, required, allowed)) return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static List<Map<?, ?>> snapshotTargetMaps() throws ReflectiveOperationException {
        MixinEnvironment env = MixinEnvironment.getCurrentEnvironment();
        if (env == null || !"0.8.5".equals(env.getVersion()) || env.getPhase() != MixinEnvironment.Phase.DEFAULT) {
            return null;
        }
        Object engine = env.getActiveTransformer();
        if (engine == null || !T_ENGINE.equals(engine.getClass().getName())) return null;
        Object proc = field(engine, F_PROCESSOR);
        if (proc == null || !T_PROCESSOR.equals(proc.getClass().getName())) return null;
        if (!(field(proc, F_ACTIVE) instanceof List<?> active) || active.isEmpty()) return null;
        if (!(field(proc, F_PENDING) instanceof List<?> pending) || !pending.isEmpty()) return null;
        List<Map<?, ?>> maps = new ArrayList<>(active.size());
        for (Object cfg : active) {
            if (cfg == null || !T_CONFIG.equals(cfg.getClass().getName())) return null;
            if (!Boolean.TRUE.equals(field(cfg, F_PREPARED))) return null;
            if (!(field(cfg, F_TARGET_MAP) instanceof Map<?, ?> map)) return null;
            maps.add(map);
        }
        return maps;
    }

    private static boolean verifyTarget(String target, List<Map<?, ?>> maps, ITransformerAuditTrail trail,
                                        Set<String> required, Set<String> allowed) throws ClassNotFoundException {
        if (target == null || target.isEmpty()) return false;
        String dot = target.replace('/', '.');
        String slash = dot.replace('.', '/');
        Set<String> reg = new HashSet<>();
        for (Map<?, ?> map : maps) {
            if (!collect(map.get(dot), dot, reg)) return false;
            if (!dot.equals(slash) && !collect(map.get(slash), dot, reg)) return false;
        }
        List<ITransformerActivity> dActs = trail.getActivityFor(dot);
        List<ITransformerActivity> sActs = dot.equals(slash) ? List.of() : trail.getActivityFor(slash);
        boolean hasD = dActs != null && !dActs.isEmpty(), hasS = sActs != null && !sActs.isEmpty();
        if (!hasD && !hasS) return false;
        AuditState dState = hasD ? parseActivities(dActs) : null;
        AuditState sState = hasS ? parseActivities(sActs) : null;
        if ((hasD && dState == null) || (hasS && sState == null)) return false;
        if (dState != null && sState != null && !dState.equals(sState)) return false;
        AuditState state = dState != null ? dState : sState;
        if (!state.loaded || state.modified == state.applied.isEmpty()) return false;
        Class.forName(dot, false, ScopedTransformOwners.class.getClassLoader());
        return reg.equals(state.applied) && state.applied.containsAll(required) && allowed.containsAll(state.applied);
    }

    private static boolean collect(Object val, String dot, Set<String> out) {
        if (val == null) return true;
        if (!(val instanceof List<?> list)) return false;
        for (Object item : list) {
            if (!(item instanceof IMixinInfo info)) return false;
            if (info.getConfig() == null || info.getConfig().getName() == null || info.getName() == null) return false;
            List<String> targets = info.getTargetClasses();
            if (targets == null || targets.stream().noneMatch(t -> t != null && dot.equals(t.replace('/', '.')))) return false;
            if (!out.add(info.getConfig().getName() + ":" + info.getName())) return false;
        }
        return true;
    }

    private static AuditState parseActivities(List<ITransformerActivity> acts) {
        boolean loaded = false, modified = false;
        Set<String> applied = new HashSet<>();
        for (ITransformerActivity a : acts) {
            if (a == null) return null;
            String[] ctx = a.getContext();
            if (ctx == null || ctx.length == 0) return null;
            if (a.getType() == ITransformerActivity.Type.REASON) {
                if (ctx.length == 1 && ITransformerActivity.CLASSLOADING_REASON.equals(ctx[0])) loaded = true;
                else return null;
            } else if (a.getType() == ITransformerActivity.Type.PLUGIN && "mixin".equals(ctx[0])) {
                if (ctx.length == 3 && "APP".equals(ctx[1]) && ctx[2] != null && !ctx[2].isEmpty()) {
                    if (!applied.add(ctx[2])) return null;
                } else if (ctx.length == 2 && "A".equals(ctx[1])) {
                    modified = true;
                } else return null;
            } else {
                return null;
            }
        }
        return new AuditState(loaded, modified, applied);
    }

    private static Object field(Object obj, String name) throws ReflectiveOperationException {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }
}
