package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AEProcessingPattern;
import com.google.common.collect.HashBiMap;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.server.ServerLifecycleHooks;

/** The native GT validator only asks whether the payload's key type IDs are item or fluid. */
public final class GtInputAdmission {
    private static final String BUFFER = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine";
    private static final String STACKS = "appeng.api.stacks.";
    private static final String ACO = "ae2_crafting_optimizer.mixins.json:";

    private GtInputAdmission() {}

    public interface SingletonRow {
        Object aco$soleAdmissionKey();
    }

    public static boolean enabled(Class<?> buffer) {
        return OrderedExecutionFeatures.crafting() && ownsBuffer(buffer);
    }

    public static boolean enabledForWaves(Class<?> buffer) {
        return OrderedExecutionFeatures.advancedCpuCountedWaves() && ownsBuffer(buffer);
    }

    private static boolean ownsBuffer(Class<?> buffer) {
        if (!BUFFER.equals(buffer.getName())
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
                var records = (Object2LongOpenHashMap<?>) rows;
                if (records.size() == 1 && rows instanceof SingletonRow singleton
                        && NativeStockCounterAccess.hasPinnedOpenHashTable()) {
                    if (!confirmsKey(singleton.aco$soleAdmissionKey())) return false;
                    continue;
                }
                for (var key : records.keySet()) {
                    if (!confirmsKey(key)) return false;
                }
            }
        }
        return true;
    }

    public static boolean canBypassDuplicateLookup(IPatternDetails pattern) {
        return pattern != null && pattern.getClass() == AEProcessingPattern.class
                && Items.VERIFIED && OrdinaryRoute.VERIFIED;
    }

    private static final class OrdinaryRoute {
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            var pattern = AEProcessingPattern.class.getName();
            if (!OptionalAddonMixinContracts.matchesClass("ae2", pattern.replace('.', '/') + ".class",
                    "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")) return false;
            var allowed = new HashSet<>(Set.of(ACO + "SparseProviderInputCopyMixin",
                    ACO + "NativeProcessingPatternCountedMemoMixin"));
            if (OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                    "com/extendedae_plus/mixin/ae2/AEProcessingPatternMixin.class",
                    "56a24b0836436dad809037d549a41b90bfee9f73d384b394d5b8042249dc8d11")) {
                allowed.add("extendedae_plus.mixins.json:ae2.AEProcessingPatternMixin");
            }
            if (!ScopedTransformOwners.matchesPhysical(pattern, Set.of(), allowed)
                    || !ScopedTransformOwners.matchesPhysical(HashBiMap.class.getName(), Set.of(), Set.of())) return false;
            // Both HashBiMap methods hash the requested key and use the same collision lookup.
            // The installed AEProcessingPattern hashes and compares its immutable definition.
            try (var input = HashBiMap.class.getResourceAsStream("HashBiMap.class")) {
                return input != null && "b8e93392cd5024966bfe6b1366d09342cb71c3158544d96ce89d0e859ce001cc"
                        .equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.readAllBytes())));
            } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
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
