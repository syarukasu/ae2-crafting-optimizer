package net.minecraftforge.registries;

import com.google.gson.internal.UnsafeAllocator;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;

/** A registry that lists the given values and does nothing else (a fixture has no registry events). */
public final class LiveRegistry<T> extends ForgeRegistry<T> {
    private List<T> values;
    private Function<T, ResourceLocation> names;
    private Function<T, Holder.Reference<T>> holders;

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

    /** The same with the holder each value has in the game's own registry. */
    public static <T> LiveRegistry<T> of(List<T> values, Function<T, ResourceLocation> names,
            Function<T, Holder.Reference<T>> holders) throws Exception {
        LiveRegistry<T> registry = of(values, names);
        registry.holders = holders;
        return registry;
    }

    @Override
    public ResourceLocation getKey(T value) {
        return names.apply(value);
    }

    @Override
    public Holder.Reference<T> getDelegateOrThrow(T value) {
        return holders.apply(value);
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
