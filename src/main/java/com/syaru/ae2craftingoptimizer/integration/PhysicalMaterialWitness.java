package com.syaru.ae2craftingoptimizer.integration;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/** The observed Mixin method owners of a pinned material-flow class. */
final class PhysicalMaterialWitness {
    private static final String ACO_PACKAGE = "com.syaru.ae2craftingoptimizer.mixin.";
    private static final String ACO_CONFIG = "ae2_crafting_optimizer.mixins.json:";
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final Set<String> REJECTED = Set.of();
    private static final ConcurrentHashMap<String, Set<String>> DEFINITIONS = new ConcurrentHashMap<>();

    private PhysicalMaterialWitness() {}

    static void observe(ClassNode node, boolean pinned) {
        observe(node, pinned, Set.of());
    }

    static void observe(ClassNode node, boolean pinned, Set<String> knownMarkers) {
        var woven = pinned ? owners(node) : REJECTED;
        var applied = ScopedTransformOwners.materialOwnersDuringApply(node.name);
        var owners = REJECTED;
        if (!woven.isEmpty()) {
            var structural = new HashSet<>(applied);
            structural.removeAll(knownMarkers);
            if (woven.equals(structural)) owners = applied;
        }
        var actual = owners;
        DEFINITIONS.merge(node.name.replace('/', '.'), actual,
                (previous, current) -> previous.equals(current) ? previous : REJECTED);
    }

    static boolean confirms(String name, Set<String> applied, Set<String> required, Set<String> allowed) {
        var owners = DEFINITIONS.get(name);
        return owners != null && !owners.isEmpty() && owners.equals(applied)
                && owners.containsAll(required) && allowed.containsAll(owners);
    }

    static Set<String> owners(ClassNode node) {
        var owners = new HashSet<String>();
        for (var method : node.methods) {
            var owner = owner(method);
            if (owner == null) continue;
            if (owner.startsWith(ACO_PACKAGE)) {
                owners.add(ACO_CONFIG + owner.substring(ACO_PACKAGE.length()));
            } else if (owner.equals(CraftingMaterialFlowOwnership.CRAZY_TRACKER)) {
                owners.add("mixins.crazyae2addons.json:resourcetracking.MixinCraftingCpuHelper");
            } else if (owner.equals("com.extendedae_plus.mixin.ae2.AEProcessingPatternMixin")) {
                owners.add("extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin");
            } else if (owner.equals("com.moakiee.thunderbolt.mixin.compat.advancedae.AdvCraftingCpuLogicBatchMixin")) {
                owners.add("thunderbolt.mixins.json:compat.advancedae.AdvCraftingCpuLogicBatchMixin");
            } else {
                return REJECTED;
            }
        }
        return Set.copyOf(owners);
    }

    private static String owner(MethodNode method) {
        if (method.visibleAnnotations == null) return null;
        String owner = null;
        for (var annotation : method.visibleAnnotations) {
            if (!MERGED.equals(annotation.desc)) continue;
            if (owner != null || annotation.values == null || (annotation.values.size() & 1) != 0) return "";
            for (int i = 0; i + 1 < annotation.values.size(); i += 2) {
                if (!"mixin".equals(annotation.values.get(i))) continue;
                if (owner != null || !(annotation.values.get(i + 1) instanceof String type)) return "";
                owner = type.replace('/', '.');
            }
            if (owner == null) return "";
        }
        return owner;
    }
}
