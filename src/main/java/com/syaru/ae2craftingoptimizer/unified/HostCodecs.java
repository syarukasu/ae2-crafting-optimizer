package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/**
 * AE2's codecs for the jobs of {@code host}, which know the patterns another mod made while planning ({@link
 * MadePatterns}): a reloaded standard craft goes on with the made pattern the shown job read back, where the mod saves it
 * with AE2's job ({@link ShownJob}).
 */
record HostCodecs(UnifiedHost host) implements JobCodecs {
    @Override
    public CompoundTag keyTag(AEKey key) {
        return AE2.keyTag(key);
    }

    @Override
    public AEKey key(CompoundTag tag) {
        return AE2.key(tag);
    }

    @Override
    public CompoundTag patternTag(IPatternDetails details) {
        return AE2.patternTag(details);
    }

    @Override
    public IPatternDetails pattern(CompoundTag tag, Level level) {
        return AE2.pattern(tag, level);
    }

    @Override
    public long crafts(IPatternDetails details) {
        return AE2.crafts(details);
    }

    @Override
    public IPatternDetails made(UUID jobId, IPatternDetails encoded, long crafts) {
        StandardFront front = host.aco$frontOf(jobId);
        return front == null ? null : front.madePattern(encoded, crafts);
    }
}
