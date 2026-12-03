package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.server.ServerLifecycleHooks;

/** The native GT validator only asks whether the payload's key type IDs are item or fluid. */
public final class GtInputAdmission {
    private static final String BUFFER = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine";
    private static final String STACKS = "appeng.api.stacks.";
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";

    private GtInputAdmission() {}

    public static boolean enabled(Class<?> buffer) {
        if (!OrderedExecutionFeatures.crafting() || !BUFFER.equals(buffer.getName())
                || buffer.getClassLoader() != GtInputAdmission.class.getClassLoader()) return false;
        var server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread() && BufferOwner.VERIFIED;
    }

    public static boolean confirms(KeyCounter[] inputs) {
        if (inputs == null) return false;
        for (var slot : inputs) {
            if (slot == null || slot.getClass() != KeyCounter.class
                    || !((Object) slot instanceof FilteredStockMerge.Counter stock)) return false;
            var groups = stock.aco$storageGroups();
            if (groups == null || groups.getClass() != Reference2ObjectOpenHashMap.class
                    || groups.isEmpty()) return false;
            for (var group : groups.values()) {
                var rows = UnorderedCraftingCandidates.unorderedRecords(group);
                if (!OrderedItemExtraction.stockClass(rows)
                        || !CraftingMaterialFlowOwnership.directCandidateReadConfirmed()) return false;
                for (var key : ((Object2LongOpenHashMap<?>) rows).keySet()) {
                    if (!confirmsKey(key)) return false;
                }
            }
        }
        return true;
    }

    static boolean confirmsKey(Object key) {
        if (key == null) return false;
        var type = key.getClass();
        if (type == AEItemKey.class) return Items.VERIFIED;
        return type == AEFluidKey.class && Fluids.VERIFIED && !((AEFluidKey) key).hasTag();
    }

    /** A compiled GT program already checked the physical item/fluid rows and untagged fluids. */
    public static boolean confirmsProgramTypes(Class<?> buffer, GtReceiverProgram program) {
        if (!enabled(buffer)) return false;
        for (int slot = 0; slot < program.size(); slot++) {
            if (!confirmsKey(program.key(slot))) return false;
        }
        return true;
    }

    private static final class BufferOwner {
        private static final Set<String> MIXINS = Set.of(ACO + "GTBufferCountedTargetMixin");
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("gtceu",
                BUFFER.replace('.', '/') + ".class", "05c38b7cbb7eb8bbf3e6cae3a7a16dfe7fca17584c384669dea438c19c10649d")
                && ScopedTransformOwners.matchesPhysical(BUFFER, MIXINS, MIXINS);
    }

    private static final class TypeIds {
        private static final boolean VERIFIED = nativeClass("AEKeyType",
                "a142a8700cd73e92dcbdd73d967a152366c5573d095b974bc6013721ba1e284b", Set.of())
                && ScopedTransformOwners.matchesPhysical(ResourceLocation.class.getName(), Set.of(), Set.of());
    }

    private static final class Items {
        private static final boolean VERIFIED = TypeIds.VERIFIED && nativeClass("AEItemKey",
                "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1",
                Set.of(ACO + "ThunderboltReturnItemKeyInvoker"))
                && AEKeyType.items().getId().getClass() == ResourceLocation.class;
    }

    private static final class Fluids {
        private static final boolean VERIFIED = TypeIds.VERIFIED && nativeClass("AEFluidKey",
                "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b", Set.of())
                && AEKeyType.items().getId().getClass() == ResourceLocation.class
                && AEKeyType.fluids().getId().getClass() == ResourceLocation.class;
    }

    private static boolean nativeClass(String name, String hash, Set<String> allowed) {
        var type = STACKS + name;
        return OptionalAddonMixinContracts.matchesClass("ae2", type.replace('.', '/') + ".class", hash)
                && ScopedTransformOwners.matchesPhysical(type, Set.of(), allowed);
    }
}
