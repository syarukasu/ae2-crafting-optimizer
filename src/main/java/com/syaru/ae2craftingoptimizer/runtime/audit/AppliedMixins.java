package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;
import org.spongepowered.asm.service.MixinService;

/**
 * The mixins applied to each class, noted as Mixin applies them. {@code Mixins.getMixinsForClass} does not say it: Mixin
 * 0.8.5 files an applied mixin under the mixin's own class, never under its target, and answers none for every target.
 * Mixin marks each method it merges with the mixin it came from ({@code @MixinMerged}); an extension, called once a
 * class has all its mixins, reads the marks. Registered while Mixin selects its configs, before any class is
 * transformed; read by any thread.
 */
public final class AppliedMixins implements IExtension {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String MERGED = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final ConcurrentHashMap<String, Set<String>> APPLIED = new ConcurrentHashMap<>();
    private static volatile boolean installed;

    private AppliedMixins() {
    }

    /** A mixin applied to a class, and its class file. */
    record Applied(String name, ClassNode node) {
        /** An accessor or invoker mixin, or one that only adds default methods: it changes no method of its target. */
        boolean accessorOnly() {
            return (node.access & Opcodes.ACC_INTERFACE) != 0;
        }
    }

    /** From a mixin config plugin's {@code onLoad}: notes the mixins of every class transformed from then on. */
    public static void install() {
        if (!installed && MixinEnvironment.getCurrentEnvironment().getActiveTransformer() instanceof IMixinTransformer mixin
                && mixin.getExtensions() instanceof Extensions extensions) {
            extensions.add(new AppliedMixins());
            installed = true;
        }
        if (!installed) {
            LOG.warn("ACO cannot see the mixins other mods apply: it takes every class for untouched");
        }
    }

    /** Whether the mixins of classes are noted; without it no class can be called free of them. */
    static boolean installed() {
        return installed;
    }

    /** The mixins on the class named {@code className}, loaded now if it was not; none for a class there is not. */
    static List<Applied> of(String className) {
        load(className);
        ObjectArrayList<Applied> applied = new ObjectArrayList<>();
        for (String mixin : APPLIED.getOrDefault(className, Set.of())) {
            applied.add(new Applied(mixin, node(mixin)));
        }
        return applied;
    }

    private static void load(String className) {
        if (!APPLIED.containsKey(className)) {
            try {
                Class.forName(className, false, AppliedMixins.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError absent) {
                LOG.debug("ACO found no class {} to read the mixins of", className);
            }
        }
    }

    private static ClassNode node(String mixin) {
        for (IMixinInfo info : Mixins.getMixinsForClass(mixin)) {
            if (info.getClassName().equals(mixin)) {
                return info.getClassNode(0);
            }
        }
        try {
            return MixinService.getService().getBytecodeProvider().getClassNode(mixin);
        } catch (ClassNotFoundException | IOException unreadable) {
            throw new IllegalStateException("no class file of the applied mixin " + mixin, unreadable);
        }
    }

    @Override
    public boolean checkActive(MixinEnvironment environment) {
        return true;
    }

    @Override
    public void preApply(ITargetClassContext context) {
        // The class has none of its mixins yet.
    }

    @Override
    public void postApply(ITargetClassContext context) {
        ClassNode node = context.getClassNode();
        Set<String> mixins = ConcurrentHashMap.newKeySet();
        for (MethodNode method : node.methods) {
            note(method.visibleAnnotations, mixins);
        }
        APPLIED.put(node.name.replace('/', '.'), mixins);
    }

    private static void note(List<AnnotationNode> annotations, Set<String> mixins) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            AnnotationNode annotation = annotations.get(i);
            if (MERGED.equals(annotation.desc)) {
                mixins.add(String.valueOf(annotation.values.get(annotation.values.indexOf("mixin") + 1)));
            }
        }
    }

    @Override
    public void export(MixinEnvironment environment, String name, boolean force, ClassNode node) {
        // Only the mixins are read.
    }
}
