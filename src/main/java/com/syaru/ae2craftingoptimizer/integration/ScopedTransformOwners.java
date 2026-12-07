package com.syaru.ae2craftingoptimizer.integration;

import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.ITransformerActivity;
import cpw.mods.modlauncher.api.ITransformerAuditTrail;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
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

    private static final String EXTRAS_SLOT =
            "com.jerry.mekanism_extras.common.inventory.slot.AdvancedFactoryInputInventorySlot";
    private static final String ASTRAL_EXTRAS_MIXIN =
            "astral_mekanism.mixins.json:mekanism_extras.ExtrasFactorySlotMixin";
    private record AuditState(boolean loaded, boolean modified, Set<String> applied, boolean stockNoop,
            boolean biggerStacks) {}

    private ScopedTransformOwners() {}

    public static boolean matches(String target, Set<String> required, Set<String> allowed) {
        return target != null && matchesAll(List.of(target), required, allowed);
    }

    public static boolean matchesAll(List<String> targets, Set<String> required, Set<String> allowed) {
        return checkAll(targets, required, allowed, false);
    }

    public static boolean matchesPhysical(String target, Set<String> required, Set<String> allowed) {
        return target != null && checkAll(List.of(target), required, allowed, true);
    }

    /** A caller must already have pinned the complete post-Mixin class shape. */
    static boolean matchesWovenDefinition(String target, Set<String> allowed) {
        return matchesWovenDefinition(target, Set.of(), allowed);
    }

    /** Requires the already pinned native class and exactly the named Mixin. */
    public static boolean matchesSingleWovenMixin(String target, String mixin) {
        return matchesExactWovenMixins(target, Set.of(mixin));
    }

    public static boolean matchesExactWovenMixins(String target, Set<String> expected) {
        return matchesWovenDefinition(target, expected, expected);
    }

    public static boolean matchesAstralExtrasWithBiggerStacks() {
        // Pin the Forge transformer, its embedded library and inheritance rules as one artifact.
        if (!OptionalAddonMixinContracts.matchesModJar("biggerstacks",
                "7dfcbdad66b91362b5bfc9b18fe839458a199d11502551619709b75d94a97859")) return false;
        var expected = Set.of(ASTRAL_EXTRAS_MIXIN);
        return matchesWovenDefinition(EXTRAS_SLOT, expected, expected, true);
    }

    public static String describePhysicalAudit(String target) {
        try {
            var trail = Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (trail == null) return "no audit trail";
            var result = new StringJoiner(" | ");
            for (String name : List.of(target, target.replace('.', '/'))) {
                for (var activity : trail.getActivityFor(name)) {
                    result.add(name + " " + activity.getType() + " " + Arrays.toString(activity.getContext()));
                }
            }
            return "phase=" + MixinEnvironment.getCurrentEnvironment().getPhase() + " " + result;
        } catch (RuntimeException | LinkageError unavailable) {
            return unavailable.getClass().getSimpleName();
        }
    }

    /** Mixin 0.8.5 records every selected owner before running any postApply callback. */
    public static boolean matchesSingleApplyingMixin(String target, String mixin) {
        try {
            if (!"0.8.5".equals(MixinEnvironment.getCurrentEnvironment().getVersion())) return false;
            var trail = Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (trail == null) return false;
            String name = target.replace('/', '.');
            var dotted = trail.getActivityFor(name);
            var internal = trail.getActivityFor(name.replace('.', '/'));
            var expected = Set.of(mixin);
            boolean hasDotted = dotted != null && !dotted.isEmpty();
            boolean hasInternal = internal != null && !internal.isEmpty();
            return (hasDotted || hasInternal)
                    && (!hasDotted || onlyApplying(dotted, name, expected))
                    && (!hasInternal || onlyApplying(internal, name, expected));
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean onlyApplying(List<ITransformerActivity> activities, String target, Set<String> expected) {
        var state = parseActivities(activities, true, target);
        return state != null && !state.stockNoop() && state.applied().equals(expected);
    }

    static Set<String> materialOwnersDuringApply(String target) {
        var state = materialActivity(target);
        return state == null ? Set.of() : state.applied();
    }

    private static AuditState materialActivity(String target) {
        try {
            var env = MixinEnvironment.getCurrentEnvironment();
            if (!"0.8.5".equals(env.getVersion()) || env.getPhase() != MixinEnvironment.Phase.DEFAULT) return null;
            var trail = Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (trail == null) return null;
            var dot = target.replace('/', '.');
            var dotted = trail.getActivityFor(dot);
            var internal = trail.getActivityFor(dot.replace('.', '/'));
            var a = dotted == null || dotted.isEmpty() ? null : parseActivities(dotted, true, dot);
            var b = internal == null || internal.isEmpty() ? null : parseActivities(internal, true, dot);
            if (dotted != null && !dotted.isEmpty() && a == null || internal != null && !internal.isEmpty() && b == null
                    || a != null && b != null && !a.equals(b)) return null;
            return a == null ? b : a;
        } catch (RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static boolean matchesWovenDefinition(String target, Set<String> required, Set<String> allowed) {
        return matchesWovenDefinition(target, required, allowed, false);
    }

    private static boolean matchesWovenDefinition(String target, Set<String> required, Set<String> allowed,
            boolean expectBiggerStacks) {
        try {
            var trail = Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            var env = MixinEnvironment.getCurrentEnvironment();
            if (trail == null || env == null || !"0.8.5".equals(env.getVersion())
                    || env.getPhase() != MixinEnvironment.Phase.DEFAULT) return false;
            String internal = target.replace('.', '/');
            if (!hasClassLoadReason(trail.getActivityFor(target)) && !hasClassLoadReason(trail.getActivityFor(internal))) return false;
            Class.forName(target, false, ScopedTransformOwners.class.getClassLoader());
            var dotted = trail.getActivityFor(target);
            var slash = trail.getActivityFor(internal);
            boolean hasDotted = dotted != null && !dotted.isEmpty();
            boolean hasSlash = slash != null && !slash.isEmpty();
            var a = hasDotted ? parseActivities(dotted, true, target, expectBiggerStacks) : null;
            var b = hasSlash ? parseActivities(slash, true, target, expectBiggerStacks) : null;
            if (hasDotted && a == null || hasSlash && b == null || a != null && b != null && !a.equals(b)) return false;
            var result = a == null ? b : a;
            return result != null && result.loaded() && result.modified() && !result.stockNoop()
                    && result.biggerStacks() == expectBiggerStacks
                    && allowed.containsAll(result.applied()) && result.applied().containsAll(required);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean checkAll(List<String> targets, Set<String> required, Set<String> allowed, boolean physical) {
        if (targets == null || targets.isEmpty() || required == null || allowed == null || !allowed.containsAll(required)) {
            return false;
        }
        try {
            ITransformerAuditTrail trail = Launcher.INSTANCE.environment()
                    .getProperty(IEnvironment.Keys.AUDITTRAIL.get()).orElse(null);
            if (trail == null) return false;
            if (physical && allowed.isEmpty()) {
                // On the named Forge module path the Mixin configuration internals are closed.
                // A pure class can be proven from its completed native definition instead.
                // Any applied mixin, non-Mixin transformer or inconsistent audit still declines.
                return unchangedTargets(targets, trail);
            }
            List<Map<?, ?>> maps;
            try {
                maps = snapshotTargetMaps();
            } catch (InaccessibleObjectException inaccessible) {
                if (!physical) return false;
                maps = null;
            }
            if (maps == null) {
                if (!physical) return false;
                for (var target : targets) {
                    var dot = target.replace('/', '.');
                    var pending = materialActivity(dot);
                    if (pending == null || !pending.loaded()
                            || !PhysicalMaterialWitness.confirms(dot, pending.applied(), required, allowed)) return false;
                    Class.forName(dot, false, ScopedTransformOwners.class.getClassLoader());
                    // Match the completed Forge trace to the owners observed in the woven class.
                    // An unfamiliar transformer, method owner or incomplete owner list declines.
                    var completed = materialActivity(dot);
                    if (completed == null || !completed.loaded() || !completed.modified()
                            || !PhysicalMaterialWitness.confirms(dot, completed.applied(), required, allowed)) {
                        return false;
                    }
                }
                return true;
            }
            for (String target : targets) {
                if (!verifyTarget(target, maps, trail, required, allowed, physical)) return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    static boolean unchangedTargets(List<String> targets, ITransformerAuditTrail trail) throws ClassNotFoundException {
        MixinEnvironment env = MixinEnvironment.getCurrentEnvironment();
        if (!"0.8.5".equals(env.getVersion()) || env.getPhase() != MixinEnvironment.Phase.DEFAULT) return false;
        for (String target : targets) {
            if (target == null || target.isEmpty()) return false;
            String dot = target.replace('/', '.');
            String slash = dot.replace('.', '/');
            if (!hasClassLoadReason(trail.getActivityFor(dot)) && !hasClassLoadReason(trail.getActivityFor(slash))) {
                return false;
            }
            // Synchronize with the definition already observed in the audit. This does not initialize it.
            Class.forName(dot, false, ScopedTransformOwners.class.getClassLoader());
            List<ITransformerActivity> dotted = trail.getActivityFor(dot);
            List<ITransformerActivity> internal = dot.equals(slash) ? List.of() : trail.getActivityFor(slash);
            boolean hasDotted = dotted != null && !dotted.isEmpty();
            boolean hasInternal = internal != null && !internal.isEmpty();
            if (!(hasDotted || hasInternal)
                    || hasDotted && !unchangedActivities(dotted, dot)
                    || hasInternal && !unchangedActivities(internal, dot)) return false;
        }
        return true;
    }

    private static boolean unchangedActivities(List<ITransformerActivity> activities, String dot) {
        var state = parseActivities(activities, true, dot);
        return state != null && state.loaded() && !state.modified() && state.applied().isEmpty() && !state.stockNoop();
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
                                        Set<String> required, Set<String> allowed, boolean physical) throws ClassNotFoundException {
        if (target == null || target.isEmpty()) return false;
        String dot = target.replace('/', '.');
        String slash = dot.replace('.', '/');
        if (physical) {
            if (!hasClassLoadReason(trail.getActivityFor(dot)) && !hasClassLoadReason(trail.getActivityFor(slash))) {
                return false;
            }
            Class.forName(dot, false, ScopedTransformOwners.class.getClassLoader());
        }
        Set<String> reg = new HashSet<>();
        for (Map<?, ?> map : maps) {
            if (!collect(map.get(dot), dot, reg)) return false;
            if (!dot.equals(slash) && !collect(map.get(slash), dot, reg)) return false;
        }
        List<ITransformerActivity> dActs = trail.getActivityFor(dot);
        List<ITransformerActivity> sActs = dot.equals(slash) ? List.of() : trail.getActivityFor(slash);
        boolean hasD = dActs != null && !dActs.isEmpty(), hasS = sActs != null && !sActs.isEmpty();
        if (!hasD && !hasS) return false;
        AuditState dState = hasD ? parseActivities(dActs, physical, dot) : null;
        AuditState sState = hasS ? parseActivities(sActs, physical, dot) : null;
        if ((hasD && dState == null) || (hasS && sState == null)) return false;
        if (dState != null && sState != null && !dState.equals(sState)) return false;
        AuditState state = dState != null ? dState : sState;
        if (state.stockNoop() && (!state.modified() || !Set.of("ae2_crafting_optimizer.mixins.json:UnorderedCraftingCandidatesMixin").equals(reg))) {
            return false;
        }
        if (!state.loaded) return false;
        if (!physical) Class.forName(dot, false, ScopedTransformOwners.class.getClassLoader());
        if (!state.modified) return reg.isEmpty() && state.applied.isEmpty() && required.isEmpty();
        if (reg.isEmpty() || !allowed.containsAll(reg) || !reg.containsAll(required) || !reg.containsAll(state.applied)) return false;
        if (state.applied.equals(reg)) return true;
        return physical && OrderedMethodWitness.permits(target, reg, state.applied, required, allowed);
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

    private static AuditState parseActivities(List<ITransformerActivity> acts, boolean physical, String dot) {
        return parseActivities(acts, physical, dot, false);
    }

    private static AuditState parseActivities(List<ITransformerActivity> acts, boolean physical, String dot,
            boolean expectBiggerStacks) {
        boolean loaded = false, modified = false;
        boolean stockNoop = false;
        boolean biggerStacks = false;
        Set<String> applied = new HashSet<>();
        for (ITransformerActivity a : acts) {
            if (a == null) return null;
            String[] ctx = a.getContext();
            if (ctx == null || ctx.length == 0) return null;
            if (a.getType() == ITransformerActivity.Type.REASON) {
                if (ctx.length != 1) return null;
                if (ITransformerActivity.CLASSLOADING_REASON.equals(ctx[0])) loaded = true;
                else if (!physical || (!"mixin".equals(ctx[0]) && !ITransformerActivity.COMPUTING_FRAMES_REASON.equals(ctx[0]))) return null;
            } else if (a.getType() == ITransformerActivity.Type.PLUGIN && "mixin".equals(ctx[0])) {
                if (ctx.length == 3 && "APP".equals(ctx[1]) && ctx[2] != null && !ctx[2].isEmpty()) {
                    if (!applied.add(ctx[2])) return null;
                } else if (ctx.length == 2 && "A".equals(ctx[1])) {
                    modified = true;
                } else return null;
            } else if (expectBiggerStacks && !biggerStacks && loaded && applied.isEmpty() && !modified
                    && EXTRAS_SLOT.equals(dot) && a.getType() == ITransformerActivity.Type.PLUGIN
                    && ctx.length == 2 && "biggerstacks_transformer".equals(ctx[0]) && "B".equals(ctx[1])) {
                biggerStacks = true;
            } else if (a.getType() == ITransformerActivity.Type.TRANSFORMER
                    && physical && !stockNoop && VerifiedNoOpCounter.permits(dot, ctx)) {
                stockNoop = true;
            } else {
                return null;
            }
        }
        return new AuditState(loaded, modified, Set.copyOf(applied), stockNoop, biggerStacks);
    }

    private static boolean hasClassLoadReason(List<ITransformerActivity> acts) {
        if (acts == null || acts.isEmpty()) {
            return false;
        }
        for (ITransformerActivity act : acts) {
            if (act != null && act.getType() == ITransformerActivity.Type.REASON) {
                String[] ctx = act.getContext();
                if (ctx != null && ctx.length == 1 && ITransformerActivity.CLASSLOADING_REASON.equals(ctx[0])) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Object field(Object obj, String name) throws ReflectiveOperationException {
        Field f = obj.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(obj);
    }
}
