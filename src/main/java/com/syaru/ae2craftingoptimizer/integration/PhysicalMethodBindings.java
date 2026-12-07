package com.syaru.ae2craftingoptimizer.integration;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;

public final class PhysicalMethodBindings {
    private PhysicalMethodBindings() {}

    static final String COUNTER_MIXIN = "com/syaru/ae2craftingoptimizer/mixin/UnorderedCraftingCandidatesMixin";

    private static final Map<String,String> MARKERS = Map.ofEntries(
            Map.entry("appeng/crafting/execution/CraftingCpuHelper", "com/syaru/ae2craftingoptimizer/mixin/NativeCraftingSlotExtractionMixin"),
            Map.entry("appeng/crafting/inv/ListCraftingInventory", "com/syaru/ae2craftingoptimizer/mixin/ListCraftingInventoryExactCountsMixin"),
            Map.entry("appeng/crafting/pattern/AEProcessingPattern", "com/syaru/ae2craftingoptimizer/mixin/SparseProviderInputCopyMixin"),
            Map.entry("appeng/api/stacks/KeyCounter", "com/syaru/ae2craftingoptimizer/mixin/KeyCounterExecutionIndexMixin"),
            Map.entry("appeng/api/stacks/VariantCounter", "com/syaru/ae2craftingoptimizer/mixin/NativeVariantCounterStockMixin"),
            Map.entry("appeng/api/stacks/VariantCounter$UnorderedVariantMap", "com/syaru/ae2craftingoptimizer/mixin/SparseProviderRecordCopyMixin"),
            Map.entry("appeng/api/stacks/AEKey2LongMap$OpenHashMap", COUNTER_MIXIN),
            Map.entry("com/extendedae_plus/api/storage/InfinityBigIntegerCellInventory", "com/syaru/ae2craftingoptimizer/mixin/ExtendedAePlusBigIntegerCellListingMixin"),
            Map.entry("appeng/api/stacks/AEItemKey", "com/syaru/ae2craftingoptimizer/mixin/ThunderboltReturnItemKeyInvoker"));

    private static final Map<String,Map<String,List<String>>> SELECTORS = Map.ofEntries(
            Map.entry("appeng/crafting/execution/CraftingCpuHelper", Map.of(
                    "extractTemplates(Lappeng/crafting/inv/ICraftingInventory;Lappeng/crafting/execution/InputTemplate;J)J", List.of())),
            Map.entry("appeng/crafting/inv/ListCraftingInventory", Map.of(
                    "extract(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J",
                    List.of("com/syaru/ae2craftingoptimizer/mixin/ListCraftingInventoryExactCountsMixin#aco$extractExact(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V"))),
            Map.entry("appeng/crafting/pattern/AEProcessingPattern", Map.ofEntries(
                    Map.entry("pushInputsToExternalInventory([Lappeng/api/stacks/KeyCounter;Lappeng/api/crafting/IPatternDetails$PatternInputSink;)V", List.of("com/syaru/ae2craftingoptimizer/mixin/SparseProviderInputCopyMixin#aco$emitNativeDensePayload([Lappeng/api/stacks/KeyCounter;Lappeng/api/crafting/IPatternDetails$PatternInputSink;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", "com/syaru/ae2craftingoptimizer/mixin/SparseProviderInputCopyMixin#aco$emitCheckedProcessingPayload([Lappeng/api/stacks/KeyCounter;Lappeng/api/crafting/IPatternDetails$PatternInputSink;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V", "com/syaru/ae2craftingoptimizer/mixin/SparseProviderInputCopyMixin#aco$copySparseProviderInput(Lappeng/api/stacks/KeyCounter;Lappeng/api/stacks/KeyCounter;)V"))
            )),
            Map.entry("appeng/api/stacks/KeyCounter", Map.ofEntries(
                    Map.entry("getSubIndex(Lappeng/api/stacks/AEKey;)Lappeng/api/stacks/VariantCounter;", List.of("com/syaru/ae2craftingoptimizer/mixin/KeyCounterExecutionIndexMixin#aco$reuseNativeExecutionIndex(Lappeng/api/stacks/AEKey;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V")),
                    Map.entry("getSubIndexOrNull(Lappeng/api/stacks/AEKey;)Lappeng/api/stacks/VariantCounter;", List.of()),
                    Map.entry("set(Lappeng/api/stacks/AEKey;J)V", List.of()),
                    Map.entry("addAll(Lappeng/api/stacks/KeyCounter;)V", List.of()),
                    Map.entry("get(Lappeng/api/stacks/AEKey;)J", List.of()),
                    Map.entry("remove(Lappeng/api/stacks/AEKey;)J", List.of()),
                    Map.entry("remove(Lappeng/api/stacks/AEKey;J)V", List.of()),
                    Map.entry("add(Lappeng/api/stacks/AEKey;J)V", List.of())
            )),
            Map.entry("appeng/api/stacks/VariantCounter", Map.ofEntries(
                    Map.entry("isDropZeros()Z", List.of()),
                    Map.entry("get(Lappeng/api/stacks/AEKey;)J", List.of()),
                    Map.entry("remove(Lappeng/api/stacks/AEKey;)J", List.of()),
                    Map.entry("isEmpty()Z", List.of()),
                    Map.entry("add(Lappeng/api/stacks/AEKey;J)V", List.of()),
                    Map.entry("set(Lappeng/api/stacks/AEKey;J)V", List.of())
            )),
            Map.entry("appeng/api/stacks/VariantCounter$UnorderedVariantMap", Map.ofEntries(
                    Map.entry("<init>()V", List.of()),
                    Map.entry("copy()Lappeng/api/stacks/VariantCounter;", List.of("com/syaru/ae2craftingoptimizer/mixin/SparseProviderRecordCopyMixin#aco$fillNewGroup(Ljava/lang/Object;Ljava/util/Map;)V")),
                    Map.entry("getRecords()Lappeng/api/stacks/AEKey2LongMap;", List.of())
            )),
            Map.entry("com/extendedae_plus/api/storage/InfinityBigIntegerCellInventory", Map.of(
                    "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V", List.of(
                            "com/syaru/ae2craftingoptimizer/mixin/ExtendedAePlusBigIntegerCellListingMixin#aco$readStoredAmounts(Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;)Lit/unimi/dsi/fastutil/objects/ObjectSet;",
                            "com/syaru/ae2craftingoptimizer/mixin/ExtendedAePlusBigIntegerCellListingMixin#aco$iterateStoredAmounts(Lit/unimi/dsi/fastutil/objects/ObjectSet;Lappeng/api/stacks/KeyCounter;)Lit/unimi/dsi/fastutil/objects/ObjectIterator;"))),
            Map.entry("appeng/api/stacks/AEKey2LongMap$OpenHashMap", Map.ofEntries(
                    Map.entry("addTo(Lappeng/api/stacks/AEKey;J)J", List.of()),
                    Map.entry("<init>()V", List.of())
            )),
            Map.entry("appeng/api/stacks/AEItemKey", Map.ofEntries(
                    Map.entry("equals(Ljava/lang/Object;)Z", List.of()),
                    Map.entry("hashCode()I", List.of()),
                    Map.entry("getPrimaryKey()Ljava/lang/Object;", List.of())
            )));

    public static void observe(ClassNode node, String mixinClassName, java.util.function.BooleanSupplier pinned) {
        if (node == null || node.name == null || mixinClassName == null) {
            return;
        }
        String target = node.name.replace('.', '/');
        String expectedMixin = MARKERS.get(target);
        if (expectedMixin == null) {
            return;
        }
        if (!expectedMixin.replace('/', '.').equals(mixinClassName.replace('/', '.'))) {
            return;
        }
        Map<String, List<String>> selectors = SELECTORS.get(target);
        if (selectors != null && !selectors.isEmpty()) {
            boolean resourcesMatch = pinned.getAsBoolean();
            if ("appeng/api/stacks/AEKey2LongMap$OpenHashMap".equals(node.name)) {
                VerifiedNoOpCounter.observe(node, mixinClassName, resourcesMatch);
            }
            if (!node.name.equals("com/extendedae_plus/api/storage/InfinityBigIntegerCellInventory")) {
                PhysicalMaterialWitness.observe(node, resourcesMatch);
            }
            OrderedMethodWitness.observe(node, mixinClassName, resourcesMatch, selectors);
        }
    }

    public static void observeComposite(ClassNode node, boolean pinned) {
        if ("appeng/me/storage/CompositeStorage".equals(node.name)) {
            PhysicalMaterialWitness.observe(node, pinned);
        }
    }

    public static void observeCompiledCraftingInputs(ClassNode node, boolean pinned) {
        PhysicalMaterialWitness.observe(node, pinned);
    }

    public static void observeAdvancedCpu(ClassNode node, boolean pinned) {
        if ("net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic".equals(node.name)) {
            PhysicalMaterialWitness.observe(node, pinned, Set.of("ae2_crafting_optimizer.mixins.json:ThunderboltGtOriginMixin"));
        }
    }

    public static void observeMekanismRegistrations(ClassNode node, boolean pinned) {
        if ("mekanism/common/capabilities/CapabilityCache".equals(node.name)) {
            PhysicalMaterialWitness.observe(node, pinned);
        }
    }
}
