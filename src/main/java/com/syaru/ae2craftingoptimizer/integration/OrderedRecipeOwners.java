package com.syaru.ae2craftingoptimizer.integration;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Tracks ASM-level structural verification of the three target classes without
 * loading any game classes. Positive verification bits are thread-safe and
 * monotonic; any on-target mismatch permanently trips a sticky veto.
 */
public final class OrderedRecipeOwners {

    /** Neutral internal ASM class ID for the hash-owning type. */
    public static final String OWNER_HASH = "mekanism/common/lib/inventory/HashedItem";

    /** Neutral internal ASM class ID for the query type. */
    public static final String OWNER_QUERY = "mekanism/common/recipe/lookup/cache/type/ItemInputCache";

    /** Neutral internal ASM class ID for the table type. */
    public static final String OWNER_TABLE = "mekanism/common/recipe/lookup/cache/type/NBTSensitiveInputCache";

    private static final int BIT_HASH = 1 << 0;
    private static final int BIT_QUERY = 1 << 1;
    private static final int BIT_TABLE = 1 << 2;
    private static final int ALL_BITS = BIT_HASH | BIT_QUERY | BIT_TABLE;
    private static final int VETO_BIT = 1 << 31;

    private static final int DISALLOWED_HASHCODE_ACCESS =
            Opcodes.ACC_STATIC
                    | Opcodes.ACC_ABSTRACT
                    | Opcodes.ACC_NATIVE
                    | Opcodes.ACC_SYNCHRONIZED
                    | Opcodes.ACC_BRIDGE
                    | Opcodes.ACC_SYNTHETIC;

    private static final AtomicInteger STATE = new AtomicInteger(0);

    private OrderedRecipeOwners() {
    }

    /**
     * Observes a target {@link ClassNode} from a Mixin {@code postApply} hook.
     * Unknown target names are ignored and never set positive bits. Any mismatch
     * on a known target permanently sets the sticky veto.
     *
     * @param target the ASM {@link ClassNode} being applied
     * @param exactOwnersAndPinned caller-verified result of exact owner and pinned resource checks
     */
    public static void observe(ClassNode target, boolean exactOwnersAndPinned) {
        if (target == null || target.name == null) {
            return;
        }
        int bit = ownerBit(target.name);
        if (bit == 0) {
            return;
        }
        if (!exactOwnersAndPinned || !hasUniqueFieldsAndMethods(target)) {
            veto();
            return;
        }
        if (bit == BIT_HASH && !isExactHashCode(target)) {
            veto();
            return;
        }
        STATE.getAndUpdate(current -> (current & VETO_BIT) != 0 ? current : (current | bit));
    }

    /**
     * Returns {@code true} only if {@link #OWNER_HASH} has been positively
     * verified and no sticky veto has been triggered.
     *
     * @return whether the hash field shape is verified readable
     */
    public static boolean hashReadable() {
        int s = STATE.get();
        return (s & VETO_BIT) == 0 && (s & BIT_HASH) != 0 && HashTransform.confirmed;
    }

    /**
     * Returns {@code true} only if all three target types have been positively
     * verified and no sticky veto has been triggered.
     *
     * @return whether the full optimization set is verified ready
     */
    public static boolean ready() {
        int s = STATE.get();
        return (s & VETO_BIT) == 0 && (s & ALL_BITS) == ALL_BITS
                && HashTransform.confirmed && CacheTransforms.confirmed;
    }

    private static boolean matchesFinishedTransform(String internalName, String marker) {
        Set<String> expected = Set.of("ae2_crafting_optimizer.mixins.json:" + marker);
        return ScopedTransformOwners.matchesPhysical(internalName.replace('/', '.'), expected, expected);
    }

    private static final class HashTransform {
        static final boolean confirmed = matchesFinishedTransform(OWNER_HASH, "HashedItemInvoker");
    }

    private static final class CacheTransforms {
        static final boolean confirmed = matchesFinishedTransform(OWNER_QUERY, "OrderedRecipeIndexOwnerMarker")
                && matchesFinishedTransform(OWNER_TABLE, "OrderedRecipeCacheMixin");
    }

    private static int ownerBit(String internalName) {
        if (OWNER_HASH.equals(internalName)) {
            return BIT_HASH;
        }
        if (OWNER_QUERY.equals(internalName)) {
            return BIT_QUERY;
        }
        if (OWNER_TABLE.equals(internalName)) {
            return BIT_TABLE;
        }
        return 0;
    }

    private static void veto() {
        STATE.getAndUpdate(current -> current | VETO_BIT);
    }

    private static boolean hasUniqueFieldsAndMethods(ClassNode target) {
        List<FieldNode> fields = target.fields;
        if (fields != null) {
            Set<String> seenFields = new HashSet<>(fields.size() * 2);
            for (FieldNode f : fields) {
                if (f == null || f.name == null || f.desc == null) {
                    return false;
                }
                if (!seenFields.add(f.name + '\0' + f.desc)) {
                    return false;
                }
            }
        }
        List<MethodNode> methods = target.methods;
        if (methods != null) {
            Set<String> seenMethods = new HashSet<>(methods.size() * 2);
            for (MethodNode m : methods) {
                if (m == null || m.name == null || m.desc == null) {
                    return false;
                }
                if (!seenMethods.add(m.name + '\0' + m.desc)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isExactHashCode(ClassNode target) {
        if (target.methods == null || target.fields == null) {
            return false;
        }
        MethodNode hashMethod = null;
        for (MethodNode m : target.methods) {
            if ("hashCode".equals(m.name) && "()I".equals(m.desc)) {
                hashMethod = m;
                break;
            }
        }
        if (hashMethod == null) {
            return false;
        }
        if ((hashMethod.access & DISALLOWED_HASHCODE_ACCESS) != 0) {
            return false;
        }
        if (hashMethod.tryCatchBlocks != null && !hashMethod.tryCatchBlocks.isEmpty()) {
            return false;
        }
        if (hashMethod.instructions == null) {
            return false;
        }

        AbstractInsnNode[] exec = new AbstractInsnNode[3];
        int count = 0;
        for (AbstractInsnNode insn = hashMethod.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof LabelNode || insn instanceof LineNumberNode || insn instanceof FrameNode) {
                continue;
            }
            if (count >= 3) {
                return false;
            }
            exec[count++] = insn;
        }
        if (count != 3) {
            return false;
        }

        if (!(exec[0] instanceof VarInsnNode load) || load.getOpcode() != Opcodes.ALOAD || load.var != 0) {
            return false;
        }
        if (!(exec[1] instanceof FieldInsnNode getField)
                || getField.getOpcode() != Opcodes.GETFIELD
                || !OWNER_HASH.equals(getField.owner)
                || !"I".equals(getField.desc)) {
            return false;
        }
        if (!(exec[2] instanceof InsnNode ret) || ret.getOpcode() != Opcodes.IRETURN) {
            return false;
        }

        for (FieldNode f : target.fields) {
            if (getField.name.equals(f.name) && "I".equals(f.desc)) {
                return (f.access & Opcodes.ACC_FINAL) != 0 && (f.access & Opcodes.ACC_STATIC) == 0;
            }
        }
        return false;
    }
}
