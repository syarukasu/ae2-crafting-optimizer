package com.lhy.ae2utility.card;

import appeng.api.stacks.AEKey;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/** The items a tear card is for: here all. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
public record NbtTearFilter(List<ResourceLocation> itemIds) {
    public static boolean matchesUnlockExpected(AEKey expected, AEKey returned, NbtTearFilter filter) {
        return expected.getPrimaryKey() == returned.getPrimaryKey();
    }
}
