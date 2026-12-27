package com.syaru.ae2craftingoptimizer.unified.returns;

import com.syaru.ae2craftingoptimizer.unified.codec.JobCodec;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodecs;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import java.lang.ref.WeakReference;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * Items an ended job could not store: exact amounts, the dimension and a few block positions of the
 * grid they came from (never the CPU itself, which may be gone), and the storage version at the last
 * failed return.
 */
final class ReturnEntry {
    private final int id;
    private final BigCountTable items = new BigCountTable();
    private ResourceKey<Level> dimension;
    private long[] positions;
    private long lastVersion = Long.MIN_VALUE;
    /** The {@link HeldStock} whose items these still are, or null; one nothing refers to any more holds nothing. */
    private WeakReference<HeldStock> holder;

    ReturnEntry(int id, ResourceKey<Level> dimension, long[] positions) {
        this.id = id;
        this.dimension = dimension;
        this.positions = positions.clone();
    }

    int id() {
        return id;
    }

    BigCountTable items() {
        return items;
    }

    ResourceKey<Level> dimension() {
        return dimension;
    }

    long[] positions() {
        return positions.clone();
    }

    /** Whether the items are held for an order that is starting: they are not to be returned yet. */
    boolean held() {
        return holder != null && holder.get() != null;
    }

    /** The items are {@code stock}'s from now on (null: to be returned). */
    void holder(HeldStock stock) {
        holder = stock == null ? null : new WeakReference<>(stock);
    }

    /** Whether a return into a grid of {@code version} was already tried with nothing changed since. */
    boolean triedAt(long version) {
        return version == lastVersion;
    }

    void tried(long version) {
        lastVersion = version;
    }

    /** A grid the player named: tried first from now on. */
    void retarget(ResourceKey<Level> level, BlockPos pos) {
        long[] next = new long[Math.min(ReturnStore.MAX_POSITIONS, positions.length + 1)];
        next[0] = pos.asLong();
        System.arraycopy(positions, 0, next, 1, next.length - 1);
        dimension = level;
        positions = next;
        lastVersion = Long.MIN_VALUE;
    }

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("id", id);
        tag.putString("dim", dimension.location().toString());
        tag.putLongArray("pos", positions);
        tag.put("items", JobCodec.writeTable(items, JobCodecs.AE2));
        return tag;
    }

    static ReturnEntry read(CompoundTag tag) {
        ResourceLocation location = ResourceLocation.tryParse(tag.getString("dim"));
        ResourceKey<Level> dim = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                location == null ? Level.OVERWORLD.location() : location);
        ReturnEntry entry = new ReturnEntry(tag.getInt("id"), dim, tag.getLongArray("pos"));
        JobCodec.readTable(tag.getList("items", Tag.TAG_COMPOUND), entry.items, JobCodecs.AE2);
        return entry;
    }
}
