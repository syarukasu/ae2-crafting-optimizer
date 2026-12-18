package com.syaru.ae2craftingoptimizer.runtime;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Fail-closed guard for planning AE2's own orders with ACO's planner. ACO's plan stands in for AE2's whole
 * calculation, so a mixin of another mod on AE2's planner classes (its tree, its simulation states, its
 * calculation) or into {@code beginCraftingCalculation} would be passed over. Only mixins read and found
 * compatible are listed; accessors never change behaviour; the settings may list more, by mixin class name
 * ({@code normalPlanner.compatibleMixins}, comma separated). Any other one keeps AE2's calculation, logged once.
 */
public final class PlannerMixins {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String SERVICE = "appeng.me.service.CraftingService";
    private static final String BEGIN = "beginCraftingCalculation";
    private static final List<String> PLANNER = List.of("appeng.crafting.CraftingCalculation",
            "appeng.crafting.CraftingTreeNode", "appeng.crafting.CraftingTreeProcess",
            "appeng.crafting.inv.CraftingSimulationState", "appeng.crafting.inv.ChildCraftingSimulationState",
            "appeng.crafting.inv.NetworkCraftingSimulationState", "appeng.crafting.CraftingPlan");
    private static final String EAEP = "com.extendedae_plus.mixin.ae2.";
    private static final String TB = "com.moakiee.thunderbolt.";
    /**
     * Read and compatible: ExtendedAE Plus 1.5.5 tunes AE2's pause between calculation slices (AE2's own
     * calculation only), remembers the grid at construction (which runs before ACO plans) and rescales the
     * crafts of a plan in {@code buildCraftingPlan} (which builds ACO's plan as well); Thunderbolt 2.0.x routes
     * {@code computePlan} to the planning engine it selected (ACO plans only when that is AE2's own, see
     * {@link ThunderboltPlanning}) and selects it just before AE2 submits the calculation, ahead of ACO.
     */
    private static final Set<String> COMPATIBLE = Set.of(EAEP + "CraftingCalculationMixin",
            EAEP + "autopattern.CraftingCalculationMixin", EAEP + "autopattern.CraftingSimulationStateMixin",
            TB + "mixin.ae2.crafting.CraftingCalculationMixin", TB + "mixin.ae2.crafting.ExtendedCraftingCpuServiceMixin",
            TB + "ae2.mixin.ExtendedCraftingCpuServiceMixin");
    private static final String OWN = "com.syaru.ae2craftingoptimizer.";
    private static volatile Boolean clear;

    private PlannerMixins() {
    }

    /** Whether ACO may plan AE2's own orders (scanned once). */
    public static boolean clear() {
        Boolean known = clear;
        if (known == null) {
            known = !ForeignMixins.serviceRunning() || scan(compatible());
            clear = known;
        }
        return known;
    }

    private static Set<String> compatible() {
        Set<String> all = new ObjectOpenHashSet<>(COMPATIBLE);
        Properties settings = new Properties();
        Path file = Path.of("config", "ae2_crafting_optimizer-compat.properties");
        try (InputStream input = Files.newInputStream(file)) {
            settings.load(input);
        } catch (IOException | IllegalArgumentException absent) {
            return all;
        }
        for (String name : settings.getProperty("normalPlanner.compatibleMixins", "").split(",")) {
            all.add(name.trim());
        }
        return all;
    }

    static boolean scan(Set<String> compatible) {
        boolean clean = true;
        for (String type : PLANNER) {
            clean &= untouched(type, compatible, false);
        }
        return untouched(SERVICE, compatible, true) && clean;
    }

    /** No foreign mixin on {@code type} (with {@code beginOnly}: none hooking {@code beginCraftingCalculation}). */
    private static boolean untouched(String type, Set<String> compatible, boolean beginOnly) {
        boolean clean = true;
        for (IMixinInfo info : Mixins.getMixinsForClass(type)) {
            if (!passes(info, compatible, beginOnly)) {
                LOG.info("ACO leaves AE2's orders to AE2's calculation because of mixin {} on {}", info.getClassName(),
                        type);
                clean = false;
            }
        }
        return clean;
    }

    private static boolean passes(IMixinInfo info, Set<String> compatible, boolean beginOnly) {
        String name = info.getClassName();
        boolean known = name.startsWith(OWN) || compatible.contains(name) || ForeignMixins.accessorOnly(info);
        return known || beginOnly && !hooksBegin(info.getClassNode(0).methods);
    }

    /** Whether a method of the mixin injects into, or overwrites, {@code beginCraftingCalculation}. */
    static boolean hooksBegin(List<MethodNode> methods) {
        for (MethodNode method : methods) {
            if (hooks(method, method.visibleAnnotations) || hooks(method, method.invisibleAnnotations)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hooks(MethodNode method, List<AnnotationNode> annotations) {
        for (AnnotationNode annotation : annotations == null ? List.<AnnotationNode>of() : annotations) {
            boolean overwrite = annotation.desc.endsWith("/Overwrite;") && BEGIN.equals(method.name);
            if (overwrite || namesBegin(annotation.values)) {
                return true;
            }
        }
        return false;
    }

    private static boolean namesBegin(List<Object> values) {
        for (int i = 0; values != null && i + 1 < values.size(); i += 2) {
            if ("method".equals(values.get(i)) && String.valueOf(values.get(i + 1)).contains(BEGIN)) {
                return true;
            }
        }
        return false;
    }
}
