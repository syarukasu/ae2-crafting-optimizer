package com.syaru.ae2craftingoptimizer.compat;

import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.compat.shape.ClassShape;
import com.syaru.ae2craftingoptimizer.compat.shape.CompatOptions;
import com.syaru.ae2craftingoptimizer.compat.shape.ShapeChecks;
import com.syaru.ae2craftingoptimizer.compat.shape.SortOnceShape;
import com.syaru.ae2craftingoptimizer.runtime.audit.AppliedMixins;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/** Only optional mixins use this plugin. No optional mod classes are loaded during discovery. */
public final class AcoCompatMixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOG = LogUtils.getLogger();
    private final Map<ClassShape, String> shaped = new HashMap<>();
    private CompatOptions options = CompatOptions.unavailable();

    @Override
    public void onLoad(String mixinPackage) {
        AppliedMixins.install();
        options = CompatOptions.discover(Path.of("config", "ae2_crafting_optimizer-compat.properties"));
        shaped.clear();
    }

    public static boolean configured(Path path, String key) {
        return CompatOptions.read(path, Map.of()).enabled(key);
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simple = simpleName(mixinClassName);
        String reason = options.disabled(simple);
        if (reason.isEmpty()) {
            reason = mismatch(simple);
        }
        LOG.info("ACO compat {} {} {} {}", options.label(simple), simple, reason.isEmpty() ? "ON" : "OFF", reason);
        return reason.isEmpty();
    }

    private String mismatch(String simple) {
        if (SortOnceShape.MIXIN.equals(simple)) {
            return SortOnceShape.problem(AcoCompatMixinPlugin::resource);
        }
        List<ClassShape> shapes = ShapeChecks.of(simple);
        String problem = shapes.isEmpty() ? "unknown feature" : shapeProblem(shapes);
        List<ClassShape> earlier = ShapeChecks.earlier(simple);
        return problem.isEmpty() || earlier.isEmpty() || !shapeProblem(earlier).isEmpty() ? problem : "";
    }

    /** The first problem of {@code shapes}, each class checked once per load whichever mixin asks. */
    private String shapeProblem(List<ClassShape> shapes) {
        for (ClassShape shape : shapes) {
            String problem = shaped.computeIfAbsent(shape, key -> key.problem(AcoCompatMixinPlugin::resource));
            if (!problem.isEmpty()) {
                return problem;
            }
        }
        return "";
    }

    private static InputStream resource(String name) {
        return MixinService.getService().getResourceAsStream(name);
    }

    private static String simpleName(String mixin) {
        return mixin.substring(mixin.lastIndexOf('.') + 1);
    }

    /** The same checks on fixture or distribution resources, without a running Mixin service. */
    public static boolean compatible(String mixin, Function<String, InputStream> lookup) {
        if (SortOnceShape.MIXIN.equals(simpleName(mixin))) {
            return SortOnceShape.problem(lookup).isEmpty();
        }
        return matches(ShapeChecks.of(simpleName(mixin)), lookup) || matches(ShapeChecks.earlier(simpleName(mixin)), lookup);
    }

    private static boolean matches(List<ClassShape> shapes, Function<String, InputStream> lookup) {
        return !shapes.isEmpty() && ClassShape.problem(shapes, lookup).isEmpty();
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> own, Set<String> other) {
        // The config declares the full target set.
    }

    @Override
    public List<String> getMixins() {
        return List.of();
    }

    @Override
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        // No class rewriting in the plugin.
    }

    @Override
    public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        // No class rewriting in the plugin.
    }
}
