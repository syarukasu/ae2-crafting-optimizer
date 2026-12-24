package com.syaru.ae2craftingoptimizer.unified.codec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/** How a saved v3 job writes and reads keys and patterns: AE2's generic key tags and pattern items. */
public interface JobCodecs {
    /** AE2's own codecs. */
    JobCodecs AE2 = new JobCodecs() {
        @Override
        public CompoundTag keyTag(AEKey key) {
            return key.toTagGeneric();
        }

        @Override
        public AEKey key(CompoundTag tag) {
            return AEKey.fromTagGeneric(tag);
        }

        @Override
        public CompoundTag patternTag(IPatternDetails details) {
            return details.getDefinition().toTagGeneric();
        }

        @Override
        public IPatternDetails pattern(CompoundTag tag, Level level) {
            return AEKey.fromTagGeneric(tag) instanceof AEItemKey definition
                    ? PatternDetailsHelper.decodePattern(definition, level) : null;
        }

        @Override
        public long crafts(IPatternDetails details) {
            return MadePatterns.crafts(details);
        }
    };

    CompoundTag keyTag(AEKey key);

    /** The key of {@code tag}, or null if it no longer exists. */
    AEKey key(CompoundTag tag);

    CompoundTag patternTag(IPatternDetails details);

    /** The pattern of {@code tag}, or null if it no longer decodes. */
    IPatternDetails pattern(CompoundTag tag, Level level);

    /** How many crafts of the pattern {@link #patternTag} saves are one of {@code details}; 0 if it is that pattern. */
    default long crafts(IPatternDetails details) {
        return MadePatterns.ENCODED;
    }

    /** The pattern the job {@code jobId} had for {@code crafts} crafts of {@code encoded} in one, if known, else null. */
    default IPatternDetails made(UUID jobId, IPatternDetails encoded, long crafts) {
        return null;
    }
}
