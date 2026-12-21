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
 * reproduces. Only mixins whose source was read and found compatible are listed; accessor-only
 * (interface) mixins never change behaviour. A class with any other foreign mixin keeps vanilla.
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
            LT + "thunderbolt.CraftingCpuLogicMixin", LT + "thunderbolt.AdvCraftingCpuLogicMixin"));
    /** Compatible with the network ledger: pattern migration refunds touch insert and mounting only. */
    private static final Gate LEDGER = new Gate(Set.of(
            LT + "PatternMigrationRefundMixin", LT + "PatternMigrationStorageMountMixin"));
    /** Compatible with batch replay of a pattern provider: pattern decoding and returned stacks only. */
    private static final Gate PROVIDER = new Gate(Set.of(
            LT + "PatternProviderLogicMixin", LT + "PatternMigrationProviderBatchMixin"));
    /**
     * Compatible with the directional batch of an AdvancedAE provider: AppFlux's upgrades and energy hook its
     * constructor, NBT, drops and clearing only, and add their own methods; none touches a push.
     */
    private static final Gate ADV_PROVIDER = new Gate(Set.of(
            "net.pedroksl.advanced_ae.mixins.appflux.MixinAdvPatternProviderLogic"));
    /** No foreign mixin allowed but accessors. */
    private static final Gate NONE = new Gate(Set.of());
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
        return vetoed(type.getName(), NONE);
    }

    /** Whether the AdvancedAE provider class named {@code className} carries a mixin that could change a push. */
    public static boolean advProviderVetoed(String className) {
        return vetoed(className, ADV_PROVIDER);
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

    private static boolean scan(String className, Set<String> allowed) {
        boolean veto = false;
        for (IMixinInfo info : Mixins.getMixinsForClass(className)) {
            if (!info.getClassName().startsWith(OWN) && !allowed.contains(info.getClassName())
                    && !accessorOnly(info)) {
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
        private final ConcurrentHashMap<String, Boolean> answers = new ConcurrentHashMap<>();

        Gate(Set<String> allowed) {
            this.allowed = allowed;
        }

        boolean vetoed(String className) {
            Boolean known = answers.get(className);
            if (known != null) {
                return known;
            }
            Boolean found = scan(className, allowed);
            Boolean first = answers.putIfAbsent(className, found);
            return first != null ? first : found;
        }
    }
}
