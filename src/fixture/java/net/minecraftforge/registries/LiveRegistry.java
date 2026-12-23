package net.minecraftforge.registries;

import com.google.gson.internal.UnsafeAllocator;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import net.minecraft.resources.ResourceLocation;

/** A registry that lists the given values and does nothing else (a fixture has no registry events). */
public final class LiveRegistry<T> extends ForgeRegistry<T> {
    private List<T> values;
    private Function<T, ResourceLocation> names;

    private LiveRegistry() {
        super(null, null, null);
    }

    public static <T> LiveRegistry<T> of(List<T> values, Function<T, ResourceLocation> names) throws Exception {
        @SuppressWarnings("unchecked")
        LiveRegistry<T> registry = UnsafeAllocator.INSTANCE.newInstance(LiveRegistry.class);
        registry.values = values;
        registry.names = names;
        return registry;
    }

    @Override
    public T getValue(ResourceLocation id) {
        for (T value : values) {
            if (names.apply(value).equals(id)) {
                return value;
            }
        }
        return null;
    }

    @Override
    public Iterator<T> iterator() {
        return values.iterator();
    }
}
