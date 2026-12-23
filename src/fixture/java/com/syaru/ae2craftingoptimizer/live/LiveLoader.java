package com.syaru.ae2craftingoptimizer.live;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

/**
 * Loads every class anew, through Mixin's transformer, but the platform's, Mixin's, ASM's and the harness' own: AE2,
 * the add-ons and ACO as the game would load them, their mixins applied.
 */
public final class LiveLoader extends ClassLoader {
    private static final String[] SHARED = {"java.", "javax.", "jdk.", "sun.", "com.sun.", "org.w3c.", "org.xml.",
        "org.spongepowered.", "org.objectweb.asm.", "com.llamalad7.mixinextras.", "com.bawnorton.", "org.apache.logging.",
        "org.slf4j.", "cpw.mods.modlauncher.", "com.syaru.ae2craftingoptimizer.live.LiveLoader",
        "com.syaru.ae2craftingoptimizer.live.LiveService", "com.syaru.ae2craftingoptimizer.live.LiveMixins"};
    private final Map<String, byte[]> resources = new HashMap<>();
    private final List<Function<String, byte[]>> sources = new ArrayList<>();
    private IMixinTransformer transformer;

    static {
        registerAsParallelCapable();
    }

    LiveLoader(ClassLoader parent) {
        super(parent);
    }

    void transformer(IMixinTransformer mixin) {
        this.transformer = mixin;
    }

    /** A resource of its own, before the class path's (a mixin config made for a case). */
    void resource(String name, byte[] bytes) {
        resources.put(name, bytes);
    }

    /** Another place to read files from (an add-on's jar), after the class path. */
    void source(Function<String, byte[]> source) {
        sources.add(source);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> known = findLoadedClass(name);
            if (known == null) {
                known = shared(name) ? getParent().loadClass(name) : define(name);
            }
            if (resolve) {
                resolveClass(known);
            }
            return known;
        }
    }

    private static boolean shared(String name) {
        for (String prefix : SHARED) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private Class<?> define(String name) throws ClassNotFoundException {
        byte[] bytes = bytes(name);
        if (transformer != null) {
            bytes = transformer.transformClassBytes(name, name, bytes);
        }
        if (bytes == null) {
            throw new ClassNotFoundException(name);
        }
        return defineClass(name, bytes, 0, bytes.length, getClass().getProtectionDomain());
    }

    /** The class file of {@code name} as compiled, or null. */
    byte[] bytes(String name) {
        try (InputStream input = getResourceAsStream(name.replace('.', '/') + ".class")) {
            return input == null ? null : input.readAllBytes();
        } catch (IOException unreadable) {
            throw new IllegalStateException(name, unreadable);
        }
    }

    @Override
    public InputStream getResourceAsStream(String name) {
        byte[] own = resources.get(name);
        InputStream found = own != null ? new ByteArrayInputStream(own) : getParent().getResourceAsStream(name);
        for (int i = 0; found == null && i < sources.size(); i++) {
            byte[] bytes = sources.get(i).apply(name);
            found = bytes == null ? null : new ByteArrayInputStream(bytes);
        }
        return found;
    }
}
