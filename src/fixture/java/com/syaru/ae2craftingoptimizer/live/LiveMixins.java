package com.syaru.ae2craftingoptimizer.live;

import com.google.gson.internal.UnsafeAllocator;
import cpw.mods.modlauncher.Launcher;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.service.IGlobalPropertyService;
import org.spongepowered.asm.service.IPropertyKey;
import org.spongepowered.asm.service.MixinService;

/**
 * Starts Mixin over a {@link LiveLoader} with the mixin configs of a case, and runs a class in it. One JVM serves one
 * case: Mixin's state is the JVM's.
 */
public final class LiveMixins {
    private final LiveLoader loader = new LiveLoader(LiveMixins.class.getClassLoader());
    private final LiveService service = new LiveService(loader);

    /** Starts Mixin with this service; {@code configs} are the names of config files the loader finds. */
    public ClassLoader start(List<String> configs) throws Exception {
        Constructor<MixinService> make = MixinService.class.getDeclaredConstructor();
        make.setAccessible(true);
        Field instance = field(MixinService.class, "instance");
        instance.set(null, make.newInstance());
        field(MixinService.class, "service").set(instance.get(null), service);
        field(MixinService.class, "propertyService").set(instance.get(null), new Properties());
        MixinBootstrap.init();
        Launcher.INSTANCE = UnsafeAllocator.INSTANCE.newInstance(Launcher.class);
        for (String config : configs) {
            Mixins.addConfiguration(config);
        }
        Method phase = MixinEnvironment.class.getDeclaredMethod("gotoPhase", MixinEnvironment.Phase.class);
        phase.setAccessible(true);
        phase.invoke(null, MixinEnvironment.Phase.INIT);
        phase.invoke(null, MixinEnvironment.Phase.DEFAULT);
        MixinEnvironment.getDefaultEnvironment().setSide(MixinEnvironment.Side.SERVER);
        loader.transformer(service.transformer());
        return loader;
    }

    /** A config made for the case: the mixins {@code names} of {@code mixinPackage}, all required. */
    public LiveMixins config(String file, String mixinPackage, List<String> names) {
        return config(file, mixinPackage, names, null);
    }

    /** The same with a config plugin (null: none). */
    LiveMixins config(String file, String mixinPackage, List<String> names, Class<?> plugin) {
        String loads = plugin == null ? "" : "\"plugin\":\"" + plugin.getName() + "\",";
        String json = "{" + loads + "\"required\":true,\"minVersion\":\"0.8\",\"package\":\"" + mixinPackage
                + "\",\"compatibilityLevel\":\"JAVA_17\",\"injectors\":{\"defaultRequire\":1},\"mixins\":[\""
                + String.join("\",\"", names) + "\"]}";
        loader.resource(file, json.getBytes(StandardCharsets.UTF_8));
        return this;
    }

    /** The class file {@code name} is {@code bytes} instead of the class path's. */
    void replaced(String name, byte[] bytes) {
        loader.resource(name, bytes);
    }

    /** Another source of classes and resources, by file name (null where it has none). */
    public LiveMixins source(Function<String, byte[]> files) {
        loader.source(files);
        return this;
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private record Key(String name) implements IPropertyKey {
    }

    /** Mixin's blackboard. */
    private static final class Properties implements IGlobalPropertyService {
        private final Map<IPropertyKey, Object> values = new HashMap<>();

        @Override
        public IPropertyKey resolveKey(String name) {
            return new Key(name);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getProperty(IPropertyKey key) {
            return (T) values.get(key);
        }

        @Override
        public void setProperty(IPropertyKey key, Object value) {
            values.put(key, value);
        }

        @Override
        public <T> T getProperty(IPropertyKey key, T fallback) {
            T value = getProperty(key);
            return value == null ? fallback : value;
        }

        @Override
        public String getPropertyString(IPropertyKey key, String fallback) {
            Object value = values.get(key);
            return value == null ? fallback : value.toString();
        }
    }
}
