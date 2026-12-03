package com.syaru.ae2craftingoptimizer.integration;

import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.IModuleLayerManager;
import cpw.mods.modlauncher.util.ServiceLoaderUtils;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.tree.ClassNode;

public final class VerifiedNoOpCounter {
    private static final String TARGET = "appeng.api.stacks.AEKey2LongMap$OpenHashMap";
    private static final String TARGET_INTERNAL = TARGET.replace('.', '/');
    private static final String STOCK_SUPER_INTERNAL = Object2LongOpenHashMap.class.getName().replace('.', '/');
    private static final String ADD_TO_DESC = "(Lappeng/api/stacks/AEKey;J)J";
    private static final String OWN_MIXIN = PhysicalMethodBindings.COUNTER_MIXIN.replace('/', '.');
    private static final String FEATURE_PROP = "crf.compactCounters";
    private static final String LABEL = "crf1201";
    private static final String DEFAULT_LABEL = "default";
    private static final String TRANSFORMATION_SERVICE_TYPE = "TRANSFORMATIONSERVICE";

    private static final String EXPECTED_MODULE = "crf.runtime";
    private static final String EXPECTED_SERVICE = "local.crf1201.runtime.CrfTransformationService";
    private static final String EXPECTED_TRANSFORMER = "local.crf1201.runtime.CounterMapTransformer";
    private static final byte[] SERVICE_SHA256 = decodeSha256OrNull("33c23f6403409ca148a3ecd9dee02b68196798f87510ac277a4afc11bb6bd4e4");
    private static final byte[] TRANSFORMER_SHA256 = decodeSha256OrNull("a9f1492c4ee5f003ca55ce4e72467f060ffb95ea755ecf2da0562aa6a8b97b26");

    private static final StockTransformCompatibility.AbiPin ABI_PIN = new StockTransformCompatibility.AbiPin(
            TARGET_INTERNAL,
            STOCK_SUPER_INTERNAL,
            ADD_TO_DESC,
            OWN_MIXIN,
            Set.of("appeng/api/stacks/AEKey2LongMap",
                    "com/syaru/ae2craftingoptimizer/optimization/CraftingExecutionTemplates$PhysicalRows",
                    "com/syaru/ae2craftingoptimizer/integration/storage/FilteredStockMerge$Records",
                    "com/syaru/ae2craftingoptimizer/optimization/UnorderedCraftingCandidates$Access",
                    "com/syaru/ae2craftingoptimizer/optimization/ProviderPayloadProgram$Singleton",
                    "com/syaru/ae2craftingoptimizer/access/NativeStockCounterAccess$Records",
                    "com/syaru/ae2craftingoptimizer/optimization/SparseProviderInputCopy$Records",
                    "com/syaru/ae2craftingoptimizer/optimization/KeyCounterEntryIterator$AdmissionRows"),
            Set.of("aco$solePhysicalTemplate(J)Lappeng/crafting/execution/InputTemplate;",
                    "aco$isOnlyPayloadEntry(Lappeng/api/stacks/AEKey;J)Z",
                    "aco$addSoleListedKey(Ljava/lang/Object;Lcom/syaru/ae2craftingoptimizer/integration/storage/FilteredStockMerge$Records;I)I",
                    "aco$addIntoExistingPrimary(Lappeng/api/stacks/AEKey;J)Z",
                    "aco$planExistingPrimaryAdd(Lappeng/api/stacks/AEKey;)I",
                    "aco$commitExistingPrimaryAdd(ILappeng/api/stacks/AEKey;J)V",
                    "aco$copySingletonInputTo(Lit/unimi/dsi/fastutil/objects/Object2LongMap;)Z",
                    "aco$singleAdmissionEntry()Ljava/util/Iterator;",
                    "aco$findSoleSlot()I",
                    "aco$unorderedCraftingKeys()Ljava/util/List;",
                    "aco$findStoredProcessingKey(Lappeng/api/stacks/AEKey;)Lcom/syaru/ae2craftingoptimizer/optimization/UnorderedCraftingCandidates$ExactMatch;",
                    "aco$projectResidentRow(Lappeng/api/stacks/AEKey;IJZ)Z",
                    "aco$mergePositiveStoredAmount(Lappeng/api/stacks/AEKey;JZ)Z"),
            Set.of("aco$craftingCandidates:Lcom/syaru/ae2craftingoptimizer/optimization/UnorderedCraftingCandidates;",
                    "aco$solePhysicalSlot:I",
                    "aco$solePhysicalTemplate:Lappeng/crafting/execution/InputTemplate;",
                    "aco$exactDeclaration:Lappeng/api/stacks/AEKey;",
                    "aco$exactPosition:I",
                    "aco$exactHit:Lcom/syaru/ae2craftingoptimizer/optimization/UnorderedCraftingCandidates$ExactMatch;")
    );

    private static final StockTransformCompatibility.ServicePin SERVICE_PIN = new StockTransformCompatibility.ServicePin(
            EXPECTED_MODULE,
            EXPECTED_SERVICE,
            EXPECTED_TRANSFORMER,
            SERVICE_SHA256,
            TRANSFORMER_SHA256,
            TARGET
    );

    private static final int STATE_VETO = -1;
    private static final int STATE_NONE = 0;
    private static final int STATE_OK = 1;

    private static final AtomicInteger OBSERVED_SHAPE = new AtomicInteger(STATE_NONE);
    private static final AtomicInteger RUNTIME_VERIFIED = new AtomicInteger(STATE_NONE);
    private static final Object RUNTIME_LOCK = new Object();

    private VerifiedNoOpCounter() {
    }

    public static void observe(ClassNode classNode, String ownMixin, boolean originalFilesPinned) {
        if (classNode == null || !TARGET_INTERNAL.equals(classNode.name)) {
            return;
        }
        if (OBSERVED_SHAPE.get() == STATE_VETO) {
            return;
        }
        if (!originalFilesPinned || ownMixin == null || !OWN_MIXIN.equals(ownMixin.replace('/', '.'))) {
            OBSERVED_SHAPE.set(STATE_VETO);
            return;
        }
        boolean verified;
        try {
            verified = StockTransformCompatibility.verifyPostApply(classNode, ABI_PIN);
        } catch (RuntimeException | LinkageError e) {
            verified = false;
        }
        if (verified) {
            OBSERVED_SHAPE.compareAndSet(STATE_NONE, STATE_OK);
        } else {
            OBSERVED_SHAPE.set(STATE_VETO);
        }
    }

    public static boolean permits(String normalizedDottedTarget, String[] activityLabels) {
        if (Boolean.getBoolean(FEATURE_PROP)) {
            return false;
        }
        if (!TARGET.equals(normalizedDottedTarget)) {
            return false;
        }
        if (activityLabels == null || activityLabels.length != 2) {
            return false;
        }
        if (!LABEL.equals(activityLabels[0]) || !DEFAULT_LABEL.equals(activityLabels[1])) {
            return false;
        }
        if (OBSERVED_SHAPE.get() != STATE_OK) {
            return false;
        }

        int runtimeState = RUNTIME_VERIFIED.get();
        if (runtimeState == STATE_OK) {
            return OBSERVED_SHAPE.get() == STATE_OK;
        }
        if (runtimeState == STATE_VETO) {
            return false;
        }

        synchronized (RUNTIME_LOCK) {
            runtimeState = RUNTIME_VERIFIED.get();
            if (runtimeState == STATE_OK) {
                return OBSERVED_SHAPE.get() == STATE_OK;
            }
            if (runtimeState == STATE_VETO) {
                return false;
            }
            if (OBSERVED_SHAPE.get() != STATE_OK) {
                return false;
            }
            boolean ok = verifyRuntimeCold();
            RUNTIME_VERIFIED.set(ok ? STATE_OK : STATE_VETO);
            return ok && OBSERVED_SHAPE.get() == STATE_OK;
        }
    }

    private static boolean verifyRuntimeCold() {
        try {
            if (SERVICE_SHA256 == null || TRANSFORMER_SHA256 == null) {
                return false;
            }
            if (Launcher.INSTANCE == null) {
                return false;
            }

            Class<?> targetClass = Class.forName(TARGET, false, VerifiedNoOpCounter.class.getClassLoader());
            Class<?> stockParent = Object2LongOpenHashMap.class;
            if (targetClass.getSuperclass() != stockParent) {
                return false;
            }

            Optional<ModuleLayer> serviceLayerOpt = Launcher.INSTANCE
                    .findLayerManager()
                    .flatMap(manager -> manager.getLayer(IModuleLayerManager.Layer.SERVICE));
            if (serviceLayerOpt.isEmpty()) {
                return false;
            }
            ModuleLayer serviceLayer = serviceLayerOpt.get();

            Optional<Module> moduleOpt = serviceLayer.findModule(EXPECTED_MODULE);
            if (moduleOpt.isEmpty()) {
                return false;
            }
            Module serviceModule = moduleOpt.get();
            if (serviceModule.getLayer() != serviceLayer) {
                return false;
            }

            ClassLoader moduleClassLoader = serviceModule.getClassLoader();
            if (moduleClassLoader == null) {
                return false;
            }
            Class<?> serviceClass = Class.forName(EXPECTED_SERVICE, false, moduleClassLoader);
            if (serviceClass.getModule() != serviceModule) {
                return false;
            }

            String actualFile = ServiceLoaderUtils.fileNameFor(serviceClass);
            if (!isValidFileName(actualFile) || !"crf-runtime-0.3.0-m0.7-dev2.jar".equals(actualFile)) {
                return false;
            }

            Optional<List<Map<String, String>>> modListOpt = Launcher.INSTANCE
                    .environment()
                    .getProperty(IEnvironment.Keys.MODLIST.get());
            if (modListOpt.isEmpty()) {
                return false;
            }

            int matchCount = 0;
            for (Map<String, String> row : modListOpt.get()) {
                if (row == null) {
                    return false;
                }
                String name = row.get("name");
                if (!LABEL.equals(name)) {
                    continue;
                }
                String type = row.get("type");
                if (!TRANSFORMATION_SERVICE_TYPE.equals(type)) {
                    return false;
                }
                String file = row.get("file");
                if (!isValidFileName(file) || !actualFile.equals(file)) {
                    return false;
                }
                matchCount++;
            }
            if (matchCount != 1) {
                return false;
            }

            return StockTransformCompatibility.verifyClasses(serviceLayer, SERVICE_PIN, targetClass, stockParent);
        } catch (ClassNotFoundException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static boolean isValidFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        String trimmed = fileName.trim();
        if (trimmed.isEmpty()) {
            return false;
        }
        if ("unknown".equals(trimmed.toLowerCase(Locale.ROOT))) {
            return false;
        }
        if (trimmed.startsWith("__") && trimmed.endsWith("__")) {
            return false;
        }
        return true;
    }

    private static byte[] decodeSha256OrNull(String hex) {
        if (hex == null || hex.length() != 64) {
            return null;
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                return null;
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
