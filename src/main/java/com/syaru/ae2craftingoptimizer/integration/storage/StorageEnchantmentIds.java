package com.syaru.ae2craftingoptimizer.integration.storage;

import net.minecraft.resources.ResourceLocation;

/** Parsed text only. No stack, tag, enchantment level or registry entry is retained. */
public final class StorageEnchantmentIds {
    public static final boolean ENABLED = Boolean.getBoolean("aco.measure.infinityKeyIngress");
    private static final ThreadLocal<Entry[]> PARSED = ThreadLocal.withInitial(() -> new Entry[128]);

    private record Entry(String text, ResourceLocation id) {}

    private StorageEnchantmentIds() {}

    public static ResourceLocation parse(String text) {
        // Avoid retaining unusually large or invalid input in a thread that outlives the world.
        if (text == null || text.length() > 256) return ResourceLocation.tryParse(text);
        var entries = PARSED.get();
        int hash = text.hashCode();
        int slot = (hash ^ (hash >>> 16)) & (entries.length - 1);
        var old = entries[slot];
        if (old != null && text.equals(old.text())) return old.id();
        var id = ResourceLocation.tryParse(text);
        if (id != null) entries[slot] = new Entry(text, id);
        return id;
    }
}
