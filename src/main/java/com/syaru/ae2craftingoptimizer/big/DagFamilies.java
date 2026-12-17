package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.level.Level;

/**
 * The keys a DAG's crafts put into the simulated stock, by family (primary key): AE2's stock step finds
 * every variant of a possible input's family, so none of them may be a valid substitute of a slot whose
 * node is another key.
 */
final class DagFamilies {
    private final Object2ObjectOpenHashMap<Object, ObjectArrayList<AEKey>> byFamily;

    private DagFamilies(Object2ObjectOpenHashMap<Object, ObjectArrayList<AEKey>> byFamily) {
        this.byFamily = byFamily;
    }

    static DagFamilies of(DagOutputs outputs) {
        Object2ObjectOpenHashMap<Object, ObjectArrayList<AEKey>> byFamily = new Object2ObjectOpenHashMap<>();
        for (AEKey key : outputs.keys()) {
            ObjectArrayList<AEKey> family = family(byFamily, key.getPrimaryKey());
            if (!family.contains(key)) {
                family.add(key);
            }
        }
        return new DagFamilies(byFamily);
    }

    private static ObjectArrayList<AEKey> family(Object2ObjectOpenHashMap<Object, ObjectArrayList<AEKey>> byFamily,
            Object primary) {
        ObjectArrayList<AEKey> family = byFamily.get(primary);
        if (family == null) {
            family = new ObjectArrayList<>();
            byFamily.put(primary, family);
        }
        return family;
    }

    /** Whether every family holds one produced key at most. */
    boolean distinct() {
        for (ObjectArrayList<AEKey> family : byFamily.values()) {
            if (family.size() > 1) {
                return false;
            }
        }
        return true;
    }

    /** Whether no produced key other than a slot's own node is a valid substitute for that slot. */
    boolean noValidAlternate(DagNodes nodes, DagEdges edges, Level level) {
        for (int edge = 0; edge < edges.size(); edge++) {
            if (!slotClean(edges.input()[edge], nodes.keys()[edges.target()[edge]], level)) {
                return false;
            }
        }
        return true;
    }

    private boolean slotClean(IPatternDetails.IInput input, AEKey node, Level level) {
        for (GenericStack stack : input.getPossibleInputs()) {
            ObjectArrayList<AEKey> family = byFamily.get(stack.what().getPrimaryKey());
            if (family != null && validOther(family, input, node, level)) {
                return false;
            }
        }
        return true;
    }

    private static boolean validOther(ObjectArrayList<AEKey> family, IPatternDetails.IInput input, AEKey node,
            Level level) {
        for (AEKey key : family) {
            if (!key.equals(node) && input.isValid(key, level)) {
                return true;
            }
        }
        return false;
    }
}
