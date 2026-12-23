package com.syaru.ae2craftingoptimizer.runtime;

import com.mojang.logging.LogUtils;
import cpw.mods.modlauncher.Launcher;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;
import org.spongepowered.asm.service.ServiceNotAvailableError;

/**
 * Fail-closed guard against unknown mixins of other mods on the classes whose semantics a fast path
 * reproduces. A gate that knows the methods its fast path stands for asks only whether a mixin changes one of them
 * ({@link MixinTouch}), whatever mod and version it is of; of the mixins that do, those whose source was read and found
 * compatible are listed by name. Accessor-only (interface) mixins never change behaviour. A class with any other
 * foreign mixin keeps vanilla.
 *
 * <p>Each set of allowed mixins is a {@link Gate} with its own answers, so a class asked about under two sets is
 * scanned once for each and neither answer stands for the other. The answers are a concurrent map read by any thread
 * (the server thread, the planning threads, mixin plugins at class load); a lookup allocates nothing.
 */
public final class ForeignMixins {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String OWN = "com.syaru.ae2craftingoptimizer.";
    private static final String TB = "com.moakiee.thunderbolt.ae2.mixin.";
    private static final String LT = "com.moakiee.ae2lt.mixin.";
    /**
     * Compatible with the insertIntoCpus gate (overloads are probed, extra CPUs are listed by getCpus)
     * and with the executeCrafting gate: their push wrappers keep the vanilla call, their batch
     * dispatch serves only their own batch providers, and replays require no pending overload.
     */
    private static final Gate WAITING = new Gate(Set.of(
            "net.pedroksl.advanced_ae.mixins.cpu.MixinCraftingService",
            "com.syaru.advancedquantumengineering.mixin.CraftingServiceAqeClustersMixin",
            TB + "ExtendedCraftingCpuServiceMixin", TB + "CraftingCpuLogicMixin", TB + "CraftingCpuLogicBatchMixin",
            TB + "AdvCraftingCpuLogicMixin", TB + "AdvCraftingCpuLogicBatchMixin",
            LT + "thunderbolt.CraftingCpuLogicMixin", LT + "thunderbolt.AdvCraftingCpuLogicMixin"),
            Set.of("insertIntoCpus", "insert", "postChange"));
    /**
     * Compatible with the network ledger: pattern migration refunds touch insert and mounting only, and Thunderbolt's
     * listing adds each mount's amounts saturated, as the ledger's own totals show them.
     */
    private static final Gate LEDGER = new Gate(Set.of(
            LT + "PatternMigrationRefundMixin", LT + "PatternMigrationStorageMountMixin",
            "com.moakiee.thunderbolt.mixin.ae2.storage.NetworkBigStorageMixin"), null);
    /** Compatible with batch replay of a pattern provider: pattern decoding and returned stacks only. */
    private static final Gate PROVIDER = new Gate(Set.of(
            LT + "PatternProviderLogicMixin", LT + "PatternMigrationProviderBatchMixin"), PlainProviders.REPLACED);
    /** A pattern's inputs, outputs, identity and external push. */
    private static final Gate PATTERN = new Gate(Set.of(), Set.of("<init>", "getDefinition", "getInputs", "getOutputs",
            "getPrimaryOutput", "getSparseInputs", "getSparseOutputs", "supportsPushInputsToExternalInventory",
            "pushInputsToExternalInventory", "equals", "hashCode"));
    /** No foreign mixin allowed but accessors. */
    private static final Gate NONE = new Gate(Set.of(), null);
    /** Without a mixin service (plain JVM fixtures) no class can carry any mixin at all. */
    private static final boolean SERVICE = serviceAvailable();

    private ForeignMixins() {
    }

    /** Whether the CPU or crafting service class carries a mixin the waiting gate cannot account for. */
    public static boolean waitingVetoed(Class<?> type) {
        return vetoed(type.getName(), WAITING);
    }

    /** Whether storage classes carry a mixin that could change listings or mounts. */
    public static boolean ledgerVetoed(Class<?> type) {
        return vetoed(type.getName(), LEDGER);
    }

    /** Whether a pattern provider class carries a mixin that could change a push. */
    public static boolean providerVetoed(Class<?> type) {
        return vetoed(type.getName(), PROVIDER);
    }

    /** Whether a CPU logic class carries a mixin that could change its executeCrafting pass. */
    public static boolean cpuVetoed(Class<?> type) {
        return vetoed(type.getName(), WAITING);
    }

    /** Whether {@code mixinClass} is a mixin of another mod read and found compatible with the CPU gates. */
    static boolean knownCpuMixin(String mixinClass) {
        return mixinClass.startsWith(OWN) || WAITING.allowed.contains(mixinClass);
    }

    /** Whether a mixin service is running (never in plain JVM fixtures). */
    static boolean serviceRunning() {
        return SERVICE;
    }

    /** Whether a pattern class carries a mixin that could change its inputs or outputs. */
    public static boolean patternVetoed(Class<?> type) {
        return vetoed(type.getName(), PATTERN);
    }

    /**
     * Whether the class named {@code className} (loaded or not) carries a mixin of another mod that changes one of the
     * methods {@code guarded} (any mixin does where none is named). Scanned at every call: callers keep the answer.
     */
    public static boolean methodsVetoed(String className, Set<String> guarded) {
        return SERVICE && scan(className, Set.of(), guarded.isEmpty() ? null : guarded);
    }

    /** Whether the class named {@code className} (loaded or not) carries a mixin of another mod. */
    public static boolean classVetoed(String className) {
        return vetoed(className, NONE);
    }

    /** Cold path for add-ons. A foreign injection may make an otherwise constant predicate dynamic. */
    public static boolean untouched(Class<?> type) {
        if (SERVICE) {
            for (IMixinInfo info : Mixins.getMixinsForClass(type.getName())) {
                if (!info.getClassName().startsWith(OWN) && !accessorOnly(info)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether the extraction helper or the CPU inventory carry a foreign mixin. */
    static boolean gateVetoed() {
        return vetoed("appeng.crafting.execution.CraftingCpuHelper", NONE)
                | vetoed("appeng.crafting.inv.ListCraftingInventory", NONE);
    }

    private static boolean serviceAvailable() {
        try {
            return Launcher.INSTANCE != null && MixinService.getService() != null;
        } catch (ServiceNotAvailableError absent) {
            return false;
        }
    }

    private static boolean vetoed(String className, Gate gate) {
        return SERVICE && gate.vetoed(className);
    }

    /** {@code guarded} null: any mixin but the allowed ones vetoes. */
    private static boolean scan(String className, Set<String> allowed, Set<String> guarded) {
        boolean veto = false;
        for (IMixinInfo info : Mixins.getMixinsForClass(className)) {
            if (!info.getClassName().startsWith(OWN) && !allowed.contains(info.getClassName())
                    && !accessorOnly(info) && (guarded == null || MixinTouch.touches(info.getClassNode(0), guarded))) {
                LOG.info("ACO v2 keeps vanilla on {} because of foreign mixin {}", className, info.getClassName());
                veto = true;
            }
        }
        return veto;
    }

    static boolean accessorOnly(IMixinInfo info) {
        return (info.getClassNode(0).access & Opcodes.ACC_INTERFACE) != 0;
    }

    /**
     * One set of allowed foreign mixins and what it answered for each class name. A class not answered yet is scanned
     * outside the map's locks (a scan may load classes whose own checks ask again), and the first answer stored wins;
     * two threads that scan the same class at once reach the same answer.
     */
    private static final class Gate {
        private final Set<String> allowed;
        private final Set<String> guarded;
        private final ConcurrentHashMap<String, Boolean> answers = new ConcurrentHashMap<>();

        /** {@code guarded}: the methods the gate's fast path stands for, or null where any change counts. */
        Gate(Set<String> allowed, Set<String> guarded) {
            this.allowed = allowed;
            this.guarded = guarded;
        }

        boolean vetoed(String className) {
            Boolean known = answers.get(className);
            if (known != null) {
                return known;
            }
            Boolean found = scan(className, allowed, guarded);
            Boolean first = answers.putIfAbsent(className, found);
            return first != null ? first : found;
        }
    }
}
