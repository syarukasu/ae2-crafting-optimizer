package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.mojang.logging.LogUtils;
import cpw.mods.modlauncher.Launcher;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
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
    private static final String LOGIC = "appeng.crafting.execution.CraftingCpuLogic";
    private static final String UTILITY = "com.lhy.ae2utility.mixin.";
    /** AE2 Utility's hooks that do nothing but for a provider holding its NBT tear card ({@code compat.extendedae.TearCards}). */
    static final String TEAR_LOGIC = UTILITY + "MixinCraftingCpuLogicGroup";
    private static final Set<String> TEAR_ONLY = Set.of(UTILITY + "MixinCraftingCpuHelper",
            UTILITY + "MixinProcessingStylePatternPushInputs", UTILITY + "MixinNetworkCraftingProviders");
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
    /** A pattern's inputs, outputs, identity and external push. */
    private static final Gate PATTERN = new Gate(TEAR_ONLY, Set.of("<init>", "getDefinition", "getInputs", "getOutputs",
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

    /** Whether {@code mixinClass} is ACO's own. */
    static boolean own(String mixinClass) {
        return mixinClass.startsWith(OWN);
    }

    /** Whether {@code mixinClass} is a mixin of another mod read and found compatible with the CPU gates. */
    public static boolean knownCpuMixin(String mixinClass) {
        return mixinClass.startsWith(OWN) || WAITING.allowed.contains(mixinClass);
    }

    /** Whether a mixin service is running (never in plain JVM fixtures). */
    public static boolean serviceRunning() {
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
        return SERVICE && scan(className, TEAR_ONLY, guarded.isEmpty() ? null : guarded);
    }

    /** Whether the class named {@code className} (loaded or not) carries a mixin of another mod. */
    public static boolean classVetoed(String className) {
        return vetoed(className, NONE);
    }

    /** Cold path for add-ons. A foreign injection may make an otherwise constant predicate dynamic. */
    public static boolean untouched(Class<?> type) {
        if (SERVICE) {
            for (AppliedMixins.Applied mixin : AppliedMixins.of(type.getName())) {
                if (!own(mixin.name()) && !mixin.accessorOnly()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether AE2 Utility's NBT tear card hooks AE2's CPU logic. */
    public static boolean tearCards() {
        return applied(LOGIC, TEAR_LOGIC);
    }

    /** Whether NeoECOAE hooks the CPU's push loop, to hand its own providers batches. */
    public static boolean ecoLoop() {
        return applied(LOGIC, "cn.dancingsnow.neoecoae.mixins.ae2.crafting.Ae2CraftingCpuFastPathMixin");
    }

    /** Whether ExtendedAE Plus takes the power of one craft for a push of its scaled matrix patterns. */
    public static boolean singleCraftPower() {
        return applied(LOGIC, "com.extendedae_plus.mixin.ae2.autopattern.CraftingCpuLogicPatternPowerMixin");
    }

    private static boolean applied(String className, String name) {
        if (SERVICE) {
            for (AppliedMixins.Applied mixin : AppliedMixins.of(className)) {
                if (name.equals(mixin.name())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean serviceAvailable() {
        try {
            return Launcher.INSTANCE != null && MixinService.getService() != null && AppliedMixins.installed();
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
        for (AppliedMixins.Applied mixin : AppliedMixins.of(className)) {
            if (!own(mixin.name()) && !allowed.contains(mixin.name()) && !mixin.accessorOnly()
                    && (guarded == null || MixinTouch.touches(mixin.node(), guarded))) {
                LOG.info("ACO v2 keeps vanilla on {} because of foreign mixin {}", className, mixin.name());
                veto = true;
            }
        }
        return veto;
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

    /**
     * Fail-closed gate of {@code CraftingSortOnceMixin}: a mixin of another mod on AE2's crafting provider index (its
     * pattern set, its provider states or the index itself) may change how the set changes or is sorted, so the sorted
     * patterns are then sorted on every lookup again, as AE2 does. Read once, after every mod's mixins were applied.
     */
    public static final class SortOnce {
        private static final String ROOT = "appeng.me.service.helpers.NetworkCraftingProviders";
        /** The index's methods that change the pattern sets or read them sorted; the sets' own classes stay whole. */
        private static final Set<String> INDEX = Set.of("addProvider", "removeProvider", "getCraftingFor");

        private SortOnce() {
        }

        /** Whether the sorted patterns may be kept until the pattern set changes. */
        public static boolean open() {
            return Holder.OPEN;
        }

        private static final class Holder {
            static final boolean OPEN = !ForeignMixins.methodsVetoed(ROOT, INDEX) && !ForeignMixins.classVetoed(ROOT + "$PatternsForKey")
                    && !ForeignMixins.classVetoed(ROOT + "$ProviderState");

            private Holder() {
            }
        }
    }
}
