package com.syaru.ae2craftingoptimizer.integration;

import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

public final class OrderedMethodWitness {
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final Set<String> VETO = Set.of("\0");
    private static final Method GET_MIXINS = resolveGetMixins();
    private static final ConcurrentHashMap<String, Set<String>> WITNESSED = new ConcurrentHashMap<>();

    private OrderedMethodWitness() {}

    private static Method resolveGetMixins() {
        try {
            Method m = ClassInfo.class.getDeclaredMethod("getMixins");
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return null;
        }
    }

    public static void observe(ClassNode node, String ownMixinClass, boolean artifactsPinned,
                               Map<String, List<String>> expectedNativeCallers) {
        if (node == null || blank(node.name)) return;
        String target = norm(node.name);
        if (!artifactsPinned || blank(ownMixinClass) || expectedNativeCallers == null || expectedNativeCallers.isEmpty() || GET_MIXINS == null) {
            WITNESSED.put(target, VETO);
            return;
        }
        try {
            String own = norm(ownMixinClass);
            Set<String> ids = new HashSet<>(), registered = new HashSet<>();
            if (!collectRegistered(node.name, own, ids, registered)) throw new IllegalStateException("registered");
            Map<String, MethodNode> bySig = new HashMap<>();
            Map<String, String> mergedBySig = new HashMap<>();
            Set<String> mergedOwners = new HashSet<>();
            if (node.methods == null) throw new IllegalStateException("methods");
            for (MethodNode mn : node.methods) {
                if (mn == null || blank(mn.name) || blank(mn.desc)) throw new IllegalStateException("method");
                String sig = mn.name + mn.desc;
                if (bySig.put(sig, mn) != null) throw new IllegalStateException("dupSig");
                String owner = extractMergedOwner(mn);
                if (owner != null) {
                    if (!registered.contains(owner)) throw new IllegalStateException("unknownOwner");
                    mergedOwners.add(owner);
                    mergedBySig.put(sig, owner);
                }
            }
            if (!mergedOwners.equals(registered)) throw new IllegalStateException("regMismatch");
            verifyCallers(node.name, bySig, mergedBySig, expectedNativeCallers);
            Set<String> frozen = Set.copyOf(ids);
            WITNESSED.compute(target, (k, prev) -> (prev == null) ? frozen : (prev == VETO || !prev.equals(frozen)) ? VETO : prev);
        } catch (RuntimeException | LinkageError e) {
            WITNESSED.put(target, VETO);
        }
    }

    public static boolean permits(String target, Set<String> prepared, Set<String> reported,
            Set<String> required, Set<String> allowed) {
        if (target == null || prepared == null || reported == null || required == null || allowed == null) {
            return false;
        }
        String key = norm(target);
        Set<String> witnessed = WITNESSED.get(key);
        if (witnessed == null || witnessed == VETO || witnessed.isEmpty()) return false;
        return witnessed.equals(prepared)
                && prepared.containsAll(reported)
                && prepared.containsAll(required)
                && allowed.containsAll(prepared);
    }

    private static boolean collectRegistered(String slashTarget, String ownMixin,
            Set<String> ids, Set<String> owners) {
        if (GET_MIXINS == null) return false;
        ClassInfo info = ClassInfo.fromCache(slashTarget);
        if (info == null) return false;
        try {
            Object raw = GET_MIXINS.invoke(info);
            if (!(raw instanceof Set<?> set) || set.isEmpty()) return false;
            for (Object entry : set) {
                if (!(entry instanceof IMixinInfo m) || m.getConfig() == null) return false;
                if (!hasTarget(m.getTargetClasses(), slashTarget)) return false;
                if (blank(m.getConfig().getName()) || blank(m.getName()) || blank(m.getClassName())) return false;
                String id = m.getConfig().getName() + ":" + m.getName();
                String owner = norm(m.getClassName());
                if (owner.isEmpty() || !ids.add(id) || !owners.add(owner)) return false;
            }
            return owners.contains(ownMixin);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static boolean hasTarget(List<String> targets, String slashTarget) {
        if (targets == null) return false;
        for (String t : targets) {
            if (slashTarget.equals(t == null ? null : t.replace('.', '/'))) return true;
        }
        return false;
    }

    private static String extractMergedOwner(MethodNode mn) {
        String found = null;
        if (mn.visibleAnnotations != null) {
            for (AnnotationNode an : mn.visibleAnnotations) {
                if (MERGED.equals(an.desc)) found = readMixinAttr(an, found);
            }
        }
        if (mn.invisibleAnnotations != null) {
            for (AnnotationNode an : mn.invisibleAnnotations) {
                if (MERGED.equals(an.desc)) found = readMixinAttr(an, found);
            }
        }
        return found;
    }

    private static String readMixinAttr(AnnotationNode an, String existing) {
        if (existing != null || an.values == null || (an.values.size() & 1) != 0) throw new IllegalStateException("badAnno");
        String owner = null;
        for (int i = 0; i < an.values.size(); i += 2) {
            if ("mixin".equals(an.values.get(i))) {
                if (owner != null || !(an.values.get(i + 1) instanceof String s) || blank(s)) throw new IllegalStateException("badMixin");
                owner = norm(s);
            }
        }
        if (owner == null) throw new IllegalStateException("missingMixin");
        return owner;
    }

    private static void verifyCallers(String internalTarget, Map<String, MethodNode> bySig,
                                      Map<String, String> mergedBySig, Map<String, List<String>> expected) {
        for (Map.Entry<String, List<String>> e : expected.entrySet()) {
            String sig = e.getKey();
            List<String> seq = e.getValue();
            if (blank(sig) || seq == null || mergedBySig.containsKey(sig)) throw new IllegalStateException("badCaller");
            MethodNode caller = bySig.get(sig);
            if (caller == null || (caller.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0 || caller.instructions == null)
                throw new IllegalStateException("missingCaller");
            int idx = 0;
            for (AbstractInsnNode insn : caller.instructions) {
                if (insn instanceof MethodInsnNode mi && internalTarget.equals(mi.owner)) {
                    String owner = mergedBySig.get(mi.name + mi.desc);
                    if (owner != null) {
                        if (idx >= seq.size() || !matches(owner, mi.name, mi.desc, seq.get(idx++))) throw new IllegalStateException("order");
                    }
                }
            }
            if (idx != seq.size()) throw new IllegalStateException("count");
        }
    }

    private static boolean matches(String owner, String name, String desc, String spec) {
        if (blank(spec)) return false;
        int h = spec.indexOf('#'), p = spec.indexOf('(', h + 1);
        if (h <= 0 || p <= h + 1) return false;
        String expOwner = norm(spec.substring(0, h)), expName = spec.substring(h + 1, p), expDesc = spec.substring(p);
        return owner.equals(expOwner) && desc.equals(expDesc) && (name.equals(expName) || name.endsWith("$" + expName));
    }

    private static String norm(String s) { return s.replace('/', '.'); }
    private static boolean blank(String s) { return s == null || s.isBlank(); }
}
