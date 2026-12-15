package com.syaru.ae2craftingoptimizer.compat;

import com.gregtechceu.gtceu.api.capability.recipe.EURecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.FluidRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.ItemRecipeCapability;
import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.gregtechceu.gtceu.api.machine.trait.RecipeHandlerList;
import com.syaru.ae2craftingoptimizer.runtime.ForeignMixins;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

/**
 * Only GT's verified constant predicates qualify. Validate membership by identity on every query,
 * including replacements of equal size. Never cache recipe choices, machine contents or available EU.
 * Pattern buffers that inherit the original map and key set are eligible too.
 */
public final class GtCapabilities {
    private static final GtCapabilities VANILLA = new GtCapabilities(null, false, false);
    private static final Set<String> READS = Set.of("getCapabilities", "getHandlerMap", "doesCapabilityBypassDistinct");
    private static final ClassValue<Boolean> HANDLERS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            if (!ForeignMixins.untouched(type)) {
                return false;
            }
            if (type == RecipeHandlerList.class) {
                return true;
            }
            Class<?> parent = type.getSuperclass();
            return parent != null && HANDLERS.get(parent) && inherited(type);
        }
    };
    private static final ClassValue<Boolean> CONSTANT = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return builtIn(type) && ForeignMixins.untouched(type) && ForeignMixins.untouched(RecipeCapability.class);
        }
    };
    private final RecipeCapability<?>[] keys;
    private final boolean supported;
    private final boolean bypass;

    private GtCapabilities(RecipeCapability<?>[] keys, boolean supported, boolean bypass) {
        this.keys = keys;
        this.supported = supported;
        this.bypass = bypass;
    }

    public static GtCapabilities refresh(Class<?> owner, Map<RecipeCapability<?>, ?> live, GtCapabilities previous) {
        if (previous == VANILLA || previous != null && matches(live, previous.keys)) {
            return previous;
        }
        if (!HANDLERS.get(owner)) {
            return VANILLA;
        }
        RecipeCapability<?>[] snapshot = live.keySet().toArray(RecipeCapability<?>[]::new);
        return inspect(snapshot);
    }

    private static GtCapabilities inspect(RecipeCapability<?>[] snapshot) {
        for (RecipeCapability<?> key : snapshot) {
            if (key == null || !CONSTANT.get(key.getClass())) {
                return new GtCapabilities(snapshot, false, false);
            }
        }
        for (RecipeCapability<?> key : snapshot) {
            if (key.shouldBypassDistinct()) {
                return new GtCapabilities(snapshot, true, true);
            }
        }
        return new GtCapabilities(snapshot, true, false);
    }

    private static boolean builtIn(Class<?> type) {
        return type == ItemRecipeCapability.class || type == FluidRecipeCapability.class || type == EURecipeCapability.class;
    }

    private static boolean inherited(Class<?> type) {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getResourceAsStream(resource)) {
            return in != null && inheritsReads(new ClassReader(in));
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }

    static boolean inheritsReads(ClassReader reader) {
        ClassNode node = new ClassNode();
        reader.accept(node, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        for (var method : node.methods) {
            if (READS.contains(method.name)) {
                return false;
            }
        }
        return true;
    }

    static boolean matches(Map<?, ?> live, Object[] keys) {
        if (keys == null || live.size() != keys.length) {
            return false;
        }
        for (Object key : keys) {
            if (!live.containsKey(key)) {
                return false;
            }
        }
        return true;
    }

    public boolean supported() {
        return supported;
    }

    public boolean bypass() {
        return bypass;
    }
}
