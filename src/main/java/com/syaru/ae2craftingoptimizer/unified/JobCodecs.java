package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/** How a saved v3 job writes and reads keys and patterns: AE2's generic key tags and pattern items. */
public interface JobCodecs {
    /** AE2's own codecs. */
    static JobCodecs ae2(HolderLookup.Provider registries) {
        return new JobCodecs() {
            @Override
            public CompoundTag keyTag(AEKey key) {
                return key.toTagGeneric(registries);
            }

            @Override
            public AEKey key(CompoundTag tag) {
                return AEKey.fromTagGeneric(registries, tag);
            }

            @Override
            public CompoundTag patternTag(IPatternDetails details) {
                return details.getDefinition().toTagGeneric(registries);
            }

            @Override
            public IPatternDetails pattern(CompoundTag tag, Level level) {
                return AEKey.fromTagGeneric(registries, tag) instanceof AEItemKey definition
                        ? PatternDetailsHelper.decodePattern(definition, level) : null;
            }
        };
    }

    CompoundTag keyTag(AEKey key);

    /** The key of {@code tag}, or null if it no longer exists. */
    AEKey key(CompoundTag tag);

    CompoundTag patternTag(IPatternDetails details);

    /** The pattern of {@code tag}, or null if it no longer decodes. */
    IPatternDetails pattern(CompoundTag tag, Level level);
}
